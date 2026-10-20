/**
 * OTA 8 步状态机（NS-IUS DFU）。
 *
 * 边界：BLE 模组 OTA 设备域；只依赖 [OtaGattTransport] 与 [OtaPackage]，**不依赖 Android**，
 * 可在 JVM 单测里用 Fake 传输跑通全流程。
 *
 * 与旧工具的关系：
 * - 步骤、字节、等待窗口逐项对齐（见分析文档 §6/§7）；
 * - 但控制流从"setInterval 轮询共享变量"改成"挂起等待 + 超时"，
 *   并且**保证只启动一次**（旧工具靠 ReferenceError 才没有双启动）。
 *
 * 失败处理：任一步失败立即返回 [OtaResult.Failed]；不自动重试（重试必须由用户确认，
 * 避免把设备刷成半块）。用户取消返回 [OtaResult.Cancelled]。
 */
package com.gtapp.gtmap.device.bikelock.ota.engine

import com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaPackage
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaCrc32
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaNotification
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaProtocol
import com.gtapp.gtmap.device.bikelock.ota.transport.OtaGattTransport
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

sealed interface OtaError {
    /** 已有任务在跑（防止双启动）。 */
    data object Busy : OtaError

    data class MtuTooSmall(val actual: Int) : OtaError

    data object ChannelsMissing : OtaError

    data object SubscribeFailed : OtaError

    data object WriteFailed : OtaError

    data class StepTimeout(val step: OtaStep, val command: Int) : OtaError

    data class DeviceRejected(val step: OtaStep, val status: Int) : OtaError

    data class InvalidSelection(val selection: Int) : OtaError

    data class MissingImage(val selection: Int) : OtaError
}

sealed interface OtaResult {
    data class Success(val selection: Int, val elapsedMillis: Long) : OtaResult

    data class Failed(val step: OtaStep, val error: OtaError) : OtaResult

    data class Cancelled(val step: OtaStep) : OtaResult

    /** 设备回报 selection=4：包不比当前新，不需要升级（合法结果）。 */
    data object NoUpdateNeeded : OtaResult

    /** 设备回报 selection=3：需要走 ImageUpdate 小固件路径；v1 不支持。 */
    data class ImageUpdateRequired(val selection: Int) : OtaResult
}

class OtaSession(
    private val transport: OtaGattTransport,
    private val timing: OtaTimingConfig = OtaTimingConfig.legacySafe,
    /** 便于测试注入假时钟；默认挂起真实时间。 */
    private val sleeper: suspend (Long) -> Unit = { millis -> if (millis > 0) delay(millis) },
    private val onProgress: (OtaProgress) -> Unit = {},
) {

    private val running = AtomicBoolean(false)
    private val cancelled = AtomicBoolean(false)

    val isRunning: Boolean get() = running.get()

    /** 请求取消：在下一个检查点返回 [OtaResult.Cancelled]，不会发 0x06/0x07。 */
    fun cancel() {
        cancelled.set(true)
    }

    suspend fun run(pkg: OtaPackage): OtaResult {
        if (!running.compareAndSet(false, true)) {
            return OtaResult.Failed(OtaStep.PREPARE, OtaError.Busy)
        }
        cancelled.set(false)
        val startedAt = System.currentTimeMillis()
        var step = OtaStep.PREPARE
        try {
            // ---------- PREPARE ----------
            progress(step, percent = 0, sentBytes = 0, totalBytes = 0, blockIndex = 0, blockCount = 0)
            val mtu = transport.ensureMtu(OtaProtocol.GATT_MTU)
            if (mtu < OtaProtocol.MIN_MTU) {
                return failed(step, OtaError.MtuTooSmall(mtu))
            }
            if (!transport.discoverChannels()) {
                return failed(step, OtaError.ChannelsMissing)
            }
            if (!transport.subscribeCc()) {
                return failed(step, OtaError.SubscribeFailed)
            }
            sleeper(timing.afterSubscribeMillis)
            checkCancelled()
            progress(step, percent = 5, sentBytes = 0, totalBytes = 0, blockIndex = 0, blockCount = 0)

            // ---------- SET_GAP ----------
            step = OtaStep.SET_GAP
            if (!transport.writeCc(OtaProtocol.gapFrame())) {
                return failed(step, OtaError.WriteFailed)
            }
            if (!awaitOk(step, OtaProtocol.CMD_SET_GAP)) {
                return failed(step, lastError ?: OtaError.StepTimeout(step, OtaProtocol.CMD_SET_GAP))
            }
            checkCancelled()
            progress(step, percent = 8, sentBytes = 0, totalBytes = 0, blockIndex = 0, blockCount = 0)

            // ---------- SET_MTU ----------
            step = OtaStep.SET_MTU
            sleeper(timing.afterSetMtuMillis)
            checkCancelled()
            if (!transport.writeCc(OtaProtocol.mtuFrame())) {
                return failed(step, OtaError.WriteFailed)
            }
            if (!awaitOk(step, OtaProtocol.CMD_SET_MTU)) {
                return failed(step, lastError ?: OtaError.StepTimeout(step, OtaProtocol.CMD_SET_MTU))
            }
            progress(step, percent = 12, sentBytes = 0, totalBytes = 0, blockIndex = 0, blockCount = 0)

            // ---------- SYNC_INFO ----------
            step = OtaStep.SYNC_INFO
            val syncFrame = OtaProtocol.syncInfoFrame(
                app1Size = pkg.config.app1Size,
                app2Size = pkg.config.app2Size,
                imageUpdateSize = pkg.config.imageUpdateSize,
                imageUpdateVersion = pkg.config.imageUpdateVersion,
            )
            if (!transport.writeCc(syncFrame)) {
                return failed(step, OtaError.WriteFailed)
            }
            val info = transport.awaitNotification(OtaProtocol.CMD_SYNC_INFO, timing.ackTimeoutMillis)
                ?: return failed(step, OtaError.StepTimeout(step, OtaProtocol.CMD_SYNC_INFO))
            if (!info.isOk) {
                return failed(step, OtaError.DeviceRejected(step, info.status))
            }
            val selection = info.selection
                ?: return failed(step, OtaError.InvalidSelection(0))
            if (selection == OtaNotification.SELECTION_NO_UPDATE) {
                return OtaResult.NoUpdateNeeded
            }
            if (selection == OtaNotification.SELECTION_IMAGE_UPDATE) {
                return OtaResult.ImageUpdateRequired(selection)
            }
            val image = pkg.bytesForSelection(selection)
                ?: return failed(step, OtaError.MissingImage(selection))
            checkCancelled()
            progress(step, percent = 15, sentBytes = 0, totalBytes = image.size, blockIndex = 0, blockCount = blocksOf(image.size))

            // ---------- SEND_SIGNATURE ----------
            step = OtaStep.SEND_SIGNATURE
            if (!transport.writeCc(OtaProtocol.signatureSizeFrame(pkg.dfuSettingBytes.size))) {
                return failed(step, OtaError.WriteFailed)
            }
            sleeper(timing.afterSignatureSizeMillis)
            checkCancelled()
            if (!transport.writeRc(pkg.dfuSettingBytes)) {
                return failed(step, OtaError.WriteFailed)
            }
            if (!awaitOk(step, OtaProtocol.CMD_SIGNATURE_SIZE)) {
                return failed(step, lastError ?: OtaError.StepTimeout(step, OtaProtocol.CMD_SIGNATURE_SIZE))
            }
            progress(step, percent = 20, sentBytes = 0, totalBytes = image.size, blockIndex = 0, blockCount = blocksOf(image.size))

            // ---------- SEND_BLOCKS ----------
            step = OtaStep.SEND_BLOCKS
            val blockCount = blocksOf(image.size)
            var offset = 0
            var blockIndex = 0
            while (offset < image.size) {
                checkCancelled()
                val length = min(OtaProtocol.BLOCK_SIZE, image.size - offset)
                val blockCrc = OtaCrc32.of(image, offset, length)
                if (!transport.writeCc(OtaProtocol.blockHeaderFrame(offset, length, blockCrc))) {
                    return failed(step, OtaError.WriteFailed)
                }
                sleeper(timing.afterBlockHeaderMillis)
                var sentInBlock = 0
                while (sentInBlock < length) {
                    checkCancelled()
                    val chunkLength = min(OtaProtocol.PAYLOAD_SIZE, length - sentInBlock)
                    val chunk = image.copyOfRange(offset + sentInBlock, offset + sentInBlock + chunkLength)
                    if (!transport.writeRc(chunk)) {
                        return failed(step, OtaError.WriteFailed)
                    }
                    sentInBlock += chunkLength
                    val sentBytes = offset + sentInBlock
                    progress(
                        step = step,
                        percent = 20 + (sentBytes.toLong() * 70 / image.size).toInt(),
                        sentBytes = sentBytes,
                        totalBytes = image.size,
                        blockIndex = blockIndex,
                        blockCount = blockCount,
                    )
                }
                if (!awaitOk(step, OtaProtocol.CMD_BLOCK_HEADER)) {
                    return failed(
                        step,
                        lastError ?: OtaError.StepTimeout(step, OtaProtocol.CMD_BLOCK_HEADER),
                    )
                }
                offset += length
                blockIndex++
                progress(
                    step = step,
                    percent = 20 + (offset.toLong() * 70 / image.size).toInt(),
                    sentBytes = offset,
                    totalBytes = image.size,
                    blockIndex = blockIndex,
                    blockCount = blockCount,
                )
            }

            // ---------- VALIDATE ----------
            step = OtaStep.VALIDATE
            sleeper(timing.afterValidateMillis)
            checkCancelled()
            if (!transport.writeCc(OtaProtocol.validateFrame())) {
                return failed(step, OtaError.WriteFailed)
            }
            if (!awaitOk(step, OtaProtocol.CMD_VALIDATE)) {
                return failed(step, lastError ?: OtaError.StepTimeout(step, OtaProtocol.CMD_VALIDATE))
            }
            progress(step, percent = 95, sentBytes = image.size, totalBytes = image.size, blockIndex = blockCount, blockCount = blockCount)

            // ---------- ACTIVATE ----------
            step = OtaStep.ACTIVATE
            // 提前上报 ACTIVATE，让上层（OtaCoordinator）把随后的断线标记为"预期复位"。
            progress(step, percent = 96, sentBytes = image.size, totalBytes = image.size, blockIndex = blockCount, blockCount = blockCount)
            sleeper(timing.afterActivateMillis)
            checkCancelled()
            if (!transport.writeCc(OtaProtocol.activateFrame())) {
                return failed(step, OtaError.WriteFailed)
            }
            if (!awaitOk(step, OtaProtocol.CMD_ACTIVATE)) {
                return failed(step, lastError ?: OtaError.StepTimeout(step, OtaProtocol.CMD_ACTIVATE))
            }
            progress(OtaStep.DONE, percent = 100, sentBytes = image.size, totalBytes = image.size, blockIndex = blockCount, blockCount = blockCount)
            return OtaResult.Success(selection = selection, elapsedMillis = System.currentTimeMillis() - startedAt)
        } catch (signal: OtaCancelledSignal) {
            return OtaResult.Cancelled(step)
        } finally {
            running.set(false)
        }
    }

    /** 最近一次等待失败的原因（超时/设备拒绝），避免为每种失败单独写分支。 */
    private var lastError: OtaError? = null

    private suspend fun awaitOk(step: OtaStep, command: Int): Boolean {
        lastError = null
        val notification = transport.awaitNotification(command, timing.ackTimeoutMillis)
        if (notification == null) {
            lastError = OtaError.StepTimeout(step, command)
            return false
        }
        if (!notification.isOk) {
            lastError = OtaError.DeviceRejected(step, notification.status)
            return false
        }
        return true
    }

    private fun failed(step: OtaStep, error: OtaError): OtaResult =
        OtaResult.Failed(step = step, error = error)

    private fun progress(
        step: OtaStep,
        percent: Int,
        sentBytes: Int,
        totalBytes: Int,
        blockIndex: Int,
        blockCount: Int,
    ) {
        onProgress(
            OtaProgress(
                step = step,
                percent = percent.coerceIn(0, 100),
                sentBytes = sentBytes,
                totalBytes = totalBytes,
                blockIndex = blockIndex,
                blockCount = blockCount,
            ),
        )
    }

    private fun checkCancelled() {
        if (cancelled.get()) throw OtaCancelledSignal()
    }

    private fun blocksOf(size: Int): Int =
        if (size <= 0) 0 else (size + OtaProtocol.BLOCK_SIZE - 1) / OtaProtocol.BLOCK_SIZE

    private class OtaCancelledSignal : RuntimeException("ota cancelled")
}
