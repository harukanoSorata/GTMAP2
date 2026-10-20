package com.gtapp.gtmap.device.bikelock.ota

import com.gtapp.gtmap.device.bikelock.ota.engine.OtaTimingConfig
import com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaPackage
import com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaPackageParser
import com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaParseResult
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaCrc32
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaNotification
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaProtocol
import com.gtapp.gtmap.device.bikelock.ota.transport.OtaGattTransport
import kotlinx.coroutines.CompletableDeferred
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 测试用的"即时"时序：所有设备准备窗为 0，ack 超时 200ms（Fake 立即返回）。 */
val instantTiming = OtaTimingConfig(
    afterSubscribeMillis = 0,
    afterSetMtuMillis = 0,
    afterSignatureSizeMillis = 0,
    afterBlockHeaderMillis = 0,
    afterValidateMillis = 0,
    afterActivateMillis = 0,
    ackTimeoutMillis = 200,
)

/** 构造一个自洽的合成固件包（与解析器测试同一套规则，但走真实解析路径）。 */
fun syntheticPackage(
    app1: ByteArray = ByteArray(300) { ((it * 3 + 11) and 0xFF).toByte() },
    app2: ByteArray = ByteArray(400) { ((it * 5 + 17) and 0xFF).toByte() },
    imageUpdate: ByteArray = ByteArray(500) { ((it * 7 + 19) and 0xFF).toByte() },
): OtaPackage {
    val config = """
        APP1_START_ADDRESS : 0x01004000
        APP1_VERSION : 0x00000002
        APP1_SIZE : 0x${app1.size.toString(16).padStart(8, '0')}
        APP2_START_ADDRESS : 0x01020000
        APP2_VERSION : 0x00000002
        APP2_SIZE : 0x${app2.size.toString(16).padStart(8, '0')}
        IMAGE_UPDATE_START_ADDRESS : 0x0103C000
        IMAGE_UPDATE_VERSION : 0x00000001
        IMAGE_UPDATE_SIZE : 0x${imageUpdate.size.toString(16).padStart(8, '0')}
    """.trimIndent()

    val dfuSetting = ByteArray(116)
    var offset = 4
    listOf(
        longArrayOf(0x01004000L, app1.size.toLong(), OtaCrc32.of(app1), 2),
        longArrayOf(0x01020000L, app2.size.toLong(), OtaCrc32.of(app2), 2),
        longArrayOf(0x0103C000L, imageUpdate.size.toLong(), OtaCrc32.of(imageUpdate), 1),
    ).forEach { bank ->
        putIntLe(dfuSetting, offset, bank[0].toInt())
        putIntLe(dfuSetting, offset + 4, bank[1].toInt())
        putIntLe(dfuSetting, offset + 8, bank[2].toInt())
        putIntLe(dfuSetting, offset + 12, bank[3].toInt())
        offset += 16
    }
    putIntLe(dfuSetting, 0, OtaCrc32.of(dfuSetting, 4, 112).toInt())

    val zip = ByteArrayOutputStream()
    ZipOutputStream(zip).use { stream ->
        listOf(
            "config.txt" to config.toByteArray(Charsets.UTF_8),
            "dfu_setting.dat" to dfuSetting,
            "APP1.bin" to app1,
            "APP2.bin" to app2,
            "ImageUpdate.bin" to imageUpdate,
        ).forEach { (name, bytes) ->
            stream.putNextEntry(ZipEntry(name))
            stream.write(bytes)
            stream.closeEntry()
        }
    }
    val result = OtaPackageParser().parse(zip.toByteArray(), "synthetic.zip")
    check(result is OtaParseResult.Success) { "合成包应能被解析: $result" }
    return result.pkg
}

private fun putIntLe(bytes: ByteArray, offset: Int, value: Int) {
    bytes[offset] = (value and 0xFF).toByte()
    bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
    bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
}

/**
 * 可脚本化的假传输：自动按"设备端行为"回通知。
 *
 * - `0x04` 在收满签名文件字节后才回；
 * - `0x05` 在收满块长度后才回；
 * - `0x01/0x02/0x03/0x06/0x07` 写完即回（0x03 按 [selection] 构造 14 字节回包）；
 * - [suppressedCommands] 里的命令永不回（模拟超时）；
 * - [rcFailAtWriteIndex] 让第 N 次 RC 写失败。
 */
class FakeOtaGattTransport(
    var mtu: Int = OtaProtocol.GATT_MTU,
    var channelsAvailable: Boolean = true,
    var subscribeSucceeds: Boolean = true,
    var selection: Int = 2,
    var gapStatus: Int = 0,
    var mtuStatus: Int = 0,
    var signatureStatus: Int = 0,
    var blockStatus: Int = 0,
    var validateStatus: Int = 0,
    var activateStatus: Int = 0,
    var rcFailAtWriteIndex: Int? = null,
    /** 用于"并发 start"测试：writeCc(0x01) 阻塞到该 Deferred 完成。 */
    var gapGate: CompletableDeferred<Unit>? = null,
) : OtaGattTransport {

    val ccFrames = mutableListOf<ByteArray>()
    val rcWrites = mutableListOf<ByteArray>()
    val suppressedCommands = mutableSetOf<Int>()
    var lastMtuTarget: Int? = null
    private var open = true

    override val isConnected: Boolean get() = open

    override fun close() {
        open = false
    }

    private val pending = LinkedHashMap<Int, ArrayDeque<OtaNotification>>()
    private var signatureSize = 0
    private var signatureReceived = 0
    private var blockExpectedLength = 0
    private var blockReceived = 0
    private var rcState = RcState.NONE

    private enum class RcState { NONE, SIGNATURE, BLOCK }

    override suspend fun ensureMtu(target: Int): Int {
        lastMtuTarget = target
        return mtu
    }

    override suspend fun discoverChannels(): Boolean = channelsAvailable

    override suspend fun subscribeCc(): Boolean = subscribeSucceeds

    override suspend fun writeCc(frame: ByteArray): Boolean {
        if (frame.isEmpty()) return false
        val command = frame[0].toInt() and 0xFF
        if (command == OtaProtocol.CMD_SET_GAP) {
            gapGate?.await()
        }
        ccFrames += frame.copyOf()
        when (command) {
            OtaProtocol.CMD_SET_GAP -> enqueue(OtaNotification(command, gapStatus))
            OtaProtocol.CMD_SET_MTU -> enqueue(OtaNotification(command, mtuStatus))
            OtaProtocol.CMD_SYNC_INFO -> enqueue(versionReply())
            OtaProtocol.CMD_SIGNATURE_SIZE -> {
                signatureSize = readInt(frame, 1)
                signatureReceived = 0
                rcState = RcState.SIGNATURE
            }
            OtaProtocol.CMD_BLOCK_HEADER -> {
                blockExpectedLength = readInt(frame, 5)
                blockReceived = 0
                rcState = RcState.BLOCK
            }
            OtaProtocol.CMD_VALIDATE -> enqueue(OtaNotification(command, validateStatus))
            OtaProtocol.CMD_ACTIVATE -> enqueue(OtaNotification(command, activateStatus))
            else -> Unit
        }
        return true
    }

    override suspend fun writeRc(bytes: ByteArray): Boolean {
        if (rcFailAtWriteIndex == rcWrites.size) return false
        rcWrites += bytes.copyOf()
        when (rcState) {
            RcState.SIGNATURE -> {
                signatureReceived += bytes.size
                if (signatureReceived >= signatureSize) {
                    rcState = RcState.NONE
                    enqueue(OtaNotification(OtaProtocol.CMD_SIGNATURE_SIZE, signatureStatus))
                }
            }
            RcState.BLOCK -> {
                blockReceived += bytes.size
                if (blockReceived >= blockExpectedLength) {
                    enqueue(OtaNotification(OtaProtocol.CMD_BLOCK_HEADER, blockStatus))
                }
            }
            RcState.NONE -> Unit
        }
        return true
    }

    override suspend fun awaitNotification(command: Int, timeoutMillis: Long): OtaNotification? {
        if (command in suppressedCommands) return null
        val queue = pending[command] ?: return null
        return queue.removeFirstOrNull()
    }

    private fun enqueue(notification: OtaNotification) {
        pending.getOrPut(notification.command) { ArrayDeque() }.addLast(notification)
    }

    private fun versionReply(): OtaNotification {
        val reply = ByteArray(14)
        reply[0] = OtaProtocol.CMD_SYNC_INFO.toByte()
        ByteBuffer.wrap(reply).order(ByteOrder.BIG_ENDIAN).putInt(1, 2)
        ByteBuffer.wrap(reply).order(ByteOrder.BIG_ENDIAN).putInt(5, 2)
        ByteBuffer.wrap(reply).order(ByteOrder.BIG_ENDIAN).putInt(9, 1)
        reply[13] = selection.toByte()
        return OtaProtocol.parseNotification(reply)!!
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).int
}
