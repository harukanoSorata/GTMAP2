/**
 * 车锁 BLE 模组 OTA 编排器（单例）。
 *
 * 边界：车锁设备域。职责：
 * 1. 选包 → 解析/校验（[OtaPackageParser]）；
 * 2. 向 [BikeLockCoordinator] 申请 OTA 独占租约（停轮询/拒普通命令），复用同一条已认证 GATT；
 * 3. 创建 [BikeLockOtaTransport] + [OtaSession] 跑 8 步状态机；
 * 4. 进度/日志/结果 → [state]（Compose 直接订阅）；
 * 5. `0x07` 前标记"预期复位"，结束后交给 Coordinator 决定重连/恢复轮询。
 *
 * 注意：与 `com.gtapp.gtmap.ota`（App/仪表 HTTP OTA）没有任何关系。
 */
package com.gtapp.gtmap.device.bikelock.ota

import android.content.Context
import android.net.Uri
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockCoordinator
import com.gtapp.gtmap.device.bikelock.ota.engine.OtaError
import com.gtapp.gtmap.device.bikelock.ota.engine.OtaProgress
import com.gtapp.gtmap.device.bikelock.ota.engine.OtaResult
import com.gtapp.gtmap.device.bikelock.ota.engine.OtaSession
import com.gtapp.gtmap.device.bikelock.ota.engine.OtaStep
import com.gtapp.gtmap.device.bikelock.ota.engine.OtaTimingConfig
import com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaPackage
import com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaPackageParser
import com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaParseResult
import com.gtapp.gtmap.device.bikelock.ota.transport.BikeLockOtaTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object OtaCoordinator {

    private const val TAG = "BikeLockOta"
    private const val MAX_LOG_LINES = 240

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(OtaUiState())
    val state: StateFlow<OtaUiState> = _state.asStateFlow()

    private val logBuffer = ArrayDeque<String>()
    private var selectedPackage: OtaPackage? = null
    private var activeSession: OtaSession? = null
    private var activeTransport: BikeLockOtaTransport? = null
    private var job: Job? = null

    private var lastLoggedStep: OtaStep? = null
    private var lastLoggedBlock: Int = -1

    // ------------------------------------------------------------------ 选包

    /** 选择一个 zip 固件包：读取 → 解析 → 包内一致性校验。 */
    fun selectPackage(context: Context, uri: Uri) {
        if (_state.value.isBusy) return
        scope.launch {
            val displayName = OtaPackageStore.displayName(context, uri) ?: "firmware.zip"
            appendLog("读取固件包：$displayName")
            val bytes = withContext(Dispatchers.IO) { OtaPackageStore.readBytes(context, uri) }
            if (bytes == null) {
                selectedPackage = null
                update {
                    copy(
                        stage = OtaStage.FAILED,
                        packageName = null,
                        packageSha256 = null,
                        packageSummary = null,
                        error = "读取固件包失败（文件不可读或超过大小上限）",
                    )
                }
                return@launch
            }
            val parsed = withContext(Dispatchers.Default) {
                OtaPackageParser().parse(bytes, displayName)
            }
            when (parsed) {
                is OtaParseResult.Success -> {
                    val pkg = parsed.pkg
                    selectedPackage = pkg
                    lastLoggedStep = null
                    lastLoggedBlock = -1
                    appendLog("固件包校验通过：${pkg.displayName}（${bytes.size} 字节）")
                    appendLog("SHA-256 ${pkg.sha256}")
                    appendLog(packageSummaryOf(pkg))
                    update {
                        copy(
                            stage = OtaStage.PACKAGE_READY,
                            progressPercent = 0,
                            stepText = "固件包已就绪",
                            packageName = pkg.displayName,
                            packageSha256 = pkg.sha256,
                            packageSummary = packageSummaryOf(pkg),
                            error = null,
                        )
                    }
                }
                is OtaParseResult.Failure -> {
                    selectedPackage = null
                    appendLog("固件包解析失败：${parsed.error} ${parsed.detail}")
                    update {
                        copy(
                            stage = OtaStage.FAILED,
                            packageName = null,
                            packageSha256 = null,
                            packageSummary = null,
                            error = "固件包不可用：${parsed.error.name}（${parsed.detail}）",
                        )
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ 自检

    /** 只做连接/MTU/特征/订阅自检，不写任何固件数据。 */
    fun selfTest(address: String) {
        if (_state.value.isBusy) return
        val session = BikeLockCoordinator.beginOtaLease(address)
        if (session == null) {
            failBeforeStart("车锁未连接或不可用：请先在车控页连接车锁")
            return
        }
        _state.value = _state.value.copy(stage = OtaStage.SELF_TESTING, stepText = "自检中…", error = null)
        appendLog("开始自检（不写固件）")
        job = scope.launch {
            val transport = BikeLockOtaTransport(session)
            var mtu = -1
            var channels = false
            var subscribed = false
            try {
                appendLog("自检：requestMtu(131)…")
                mtu = transport.ensureMtu(131)
                appendLog("自检：实际 MTU = $mtu")
                channels = transport.discoverChannels()
                appendLog("自检：DFU 服务/特征 = ${if (channels) "OK" else "缺失"}")
                if (channels) {
                    subscribed = transport.subscribeCc()
                    appendLog("自检：CC 通知订阅 = ${if (subscribed) "OK" else "失败"}")
                }
            } catch (t: Throwable) {
                appendLog("自检异常：${t.message}")
            } finally {
                transport.close()
                BikeLockCoordinator.endOtaLease(reconnect = true)
            }
            val passed = mtu >= 131 && channels && subscribed
            appendLog(if (passed) "自检通过（MTU=$mtu）" else "自检未通过（MTU=$mtu，channels=$channels）")
            update {
                copy(
                    stage = if (hasPackage) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                    stepText = if (passed) "自检通过：MTU=$mtu，DFU 特征可用" else "自检未通过：MTU=$mtu，channels=$channels",
                    error = if (passed) null else "自检未通过（MTU=$mtu，DFU=${if (channels) "有" else "无"}）",
                )
            }
        }
    }

    // ------------------------------------------------------------------ 升级

    fun start(address: String) {
        val pkg = selectedPackage
        if (pkg == null) {
            failBeforeStart("请先选择固件包")
            return
        }
        if (_state.value.isBusy) return
        val session = BikeLockCoordinator.beginOtaLease(address)
        if (session == null) {
            failBeforeStart("车锁未连接或不可用：请先在车控页连接车锁")
            return
        }
        lastLoggedStep = null
        lastLoggedBlock = -1
        _state.value = _state.value.copy(
            stage = OtaStage.RUNNING,
            progressPercent = 0,
            stepText = "准备中…",
            error = null,
        )
        appendLog("申请 OTA 租约成功，开始升级：${pkg.displayName}")
        val transport = BikeLockOtaTransport(session)
        val engine = OtaSession(
            transport = transport,
            timing = OtaTimingConfig.legacySafe,
            onProgress = ::onEngineProgress,
        )
        activeTransport = transport
        activeSession = engine
        job = scope.launch {
            val result = try {
                engine.run(pkg)
            } catch (t: Throwable) {
                appendLog("升级异常：${t.javaClass.simpleName} ${t.message}")
                null
            }
            activeSession = null
            activeTransport = null
            transport.close()
            handleResult(result, pkg)
        }
    }

    fun cancel() {
        val engine = activeSession
        if (engine == null) {
            appendLog("当前没有进行中的升级")
            return
        }
        appendLog("请求取消升级…")
        engine.cancel()
    }

    fun clearLogs() {
        synchronized(logBuffer) { logBuffer.clear() }
        _state.value = _state.value.copy(logs = emptyList())
    }

    /** 退出页面/其它入口可以调用：只会取消进行中的任务，不清包。 */
    fun onScreenClosed() {
        if (_state.value.isBusy) return
        _state.value = _state.value.copy(stepText = "")
    }

    // ------------------------------------------------------------------ 内部

    private fun onEngineProgress(progress: OtaProgress) {
        if (progress.step == OtaStep.ACTIVATE) {
            // 设备即将复位：让 Coordinator 把随后的断线当作预期事件。
            BikeLockCoordinator.markOtaExpectDeviceReboot()
        }
        if (progress.step != lastLoggedStep) {
            lastLoggedStep = progress.step
            appendLog("阶段：${stepLabel(progress.step)}")
        }
        if (progress.step == OtaStep.SEND_BLOCKS && progress.blockIndex != lastLoggedBlock) {
            lastLoggedBlock = progress.blockIndex
            appendLog(
                "块 ${progress.blockIndex}/${progress.blockCount} 完成" +
                    "（${progress.sentBytes}/${progress.totalBytes} 字节）",
            )
        }
        update {
            copy(
                stage = OtaStage.RUNNING,
                progressPercent = progress.percent,
                stepText = stepLabel(progress.step),
            )
        }
    }

    private fun handleResult(result: OtaResult?, pkg: OtaPackage) {
        when (result) {
            is OtaResult.Success -> {
                appendLog("升级成功：selection=${result.selection}，耗时 ${result.elapsedMillis / 1000}s")
                appendLog("设备正在重启；请等待约 10 秒后重新连接查看版本")
                update {
                    copy(
                        stage = OtaStage.SUCCESS,
                        progressPercent = 100,
                        stepText = "升级完成，设备重启中",
                        error = null,
                    )
                }
                // 设备约 1s 后复位：延迟重连由 Coordinator 负责。
                BikeLockCoordinator.endOtaLease(reconnect = true, expectDeviceReboot = true)
            }

            OtaResult.NoUpdateNeeded -> {
                appendLog("设备返回 selection=4：当前固件不旧于该包，无需升级")
                update {
                    copy(stage = OtaStage.SUCCESS, progressPercent = 100, stepText = "无需升级", error = null)
                }
                BikeLockCoordinator.endOtaLease(reconnect = true)
            }

            is OtaResult.ImageUpdateRequired -> {
                appendLog("设备返回 selection=3：需要先走 ImageUpdate 小固件路径（v1 不支持）")
                update {
                    copy(
                        stage = OtaStage.FAILED,
                        error = "该包要求 ImageUpdate 路径（v1 不支持），请使用普通 APP1/APP2 包",
                    )
                }
                BikeLockCoordinator.endOtaLease(reconnect = true)
            }

            is OtaResult.Cancelled -> {
                appendLog("升级已取消（设备仍停留在旧固件）")
                update { copy(stage = OtaStage.CANCELLED, stepText = "已取消") }
                BikeLockCoordinator.endOtaLease(reconnect = true)
            }

            is OtaResult.Failed -> {
                val message = "${stepLabel(result.step)}：${errorLabel(result.error)}"
                appendLog("升级失败：$message")
                update { copy(stage = OtaStage.FAILED, error = message) }
                BikeLockCoordinator.endOtaLease(reconnect = true)
            }

            null -> {
                appendLog("升级中断：引擎异常结束")
                update { copy(stage = OtaStage.FAILED, error = "升级中断（引擎异常，详见日志）") }
                BikeLockCoordinator.endOtaLease(reconnect = true)
            }
        }
        GtLog.i(TAG, "OTA finished result=$result package=${pkg.displayName}")
    }

    private fun failBeforeStart(message: String) {
        appendLog(message)
        update { copy(stage = OtaStage.FAILED, error = message) }
    }

    private fun update(transform: OtaUiState.() -> OtaUiState) {
        _state.value = _state.value.transform()
    }

    private fun appendLog(message: String) {
        val line = "[${timeFormat.format(Date())}] $message"
        synchronized(logBuffer) {
            logBuffer.addLast(line)
            while (logBuffer.size > MAX_LOG_LINES) logBuffer.removeFirst()
            _state.value = _state.value.copy(logs = logBuffer.toList())
        }
        GtLog.d(TAG, message)
    }

    private fun packageSummaryOf(pkg: OtaPackage): String =
        "APP1 ${pkg.config.app1Size}B v${pkg.config.app1Version} · " +
            "APP2 ${pkg.config.app2Size}B v${pkg.config.app2Version} · " +
            "IU ${pkg.config.imageUpdateSize}B v${pkg.config.imageUpdateVersion}"

    private fun stepLabel(step: OtaStep): String = when (step) {
        OtaStep.PREPARE -> "准备（租约 / MTU / DFU 服务）"
        OtaStep.SET_GAP -> "调整连接参数（0x01）"
        OtaStep.SET_MTU -> "同步 MTU（0x02）"
        OtaStep.SYNC_INFO -> "同步固件信息（0x03）"
        OtaStep.SEND_SIGNATURE -> "传输签名文件（0x04）"
        OtaStep.SEND_BLOCKS -> "传输固件数据（0x05）"
        OtaStep.VALIDATE -> "验证固件（0x06）"
        OtaStep.ACTIVATE -> "激活并重启（0x07）"
        OtaStep.DONE -> "完成"
        OtaStep.FAILED -> "失败"
    }

    private fun errorLabel(error: OtaError): String = when (error) {
        OtaError.Busy -> "已有升级任务在运行"
        is OtaError.MtuTooSmall -> "MTU 协商失败（实际 ${error.actual}，需要 131）"
        OtaError.ChannelsMissing -> "未找到 DFU 服务（11110001）"
        OtaError.SubscribeFailed -> "订阅 DFU 通知失败"
        OtaError.WriteFailed -> "蓝牙写入失败"
        is OtaError.StepTimeout -> "等待设备响应超时（命令 0x%02X）".format(error.command)
        is OtaError.DeviceRejected -> "设备拒绝（状态 ${error.status}）"
        is OtaError.InvalidSelection -> "设备返回非法 selection=${error.selection}"
        is OtaError.MissingImage -> "固件包缺少 selection=${error.selection} 对应镜像"
    }

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
}
