/**
 * 车锁 BLE 模组 OTA 编排器。
 *
 * 两种连接来源（按用户要求）：
 * 1. **App 已配对且已连上车锁** → 不显示扫描/选择，页面直接显示"当前已连接设备：…"，
 *    升级时通过 `BikeLockCoordinator.beginOtaLease` 独占现有 GATT 会话；
 * 2. 未连接 → 车厂工具模式：独立扫描（`DEV-` 前缀 / RSSI ≥ -70 / 4.8s TTL）→ 选中 → 独立 `connectGatt`
 *    （免配对、无系统连接、无 NUS 鉴权）。
 *
 * 注意：与 `com.gtapp.gtmap.ota`（App/仪表 HTTP OTA）没有任何关系。
 */
package com.gtapp.gtmap.device.bikelock.ota

import android.bluetooth.BluetoothManager
import android.content.Context
import android.net.Uri
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockCoordinator
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockUiState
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
import com.gtapp.gtmap.device.bikelock.ota.transport.OtaGattTransport
import com.gtapp.gtmap.device.bikelock.ota.transport.OtaStandaloneTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object OtaCoordinator {

    private const val TAG = "BikeLockOta"
    private const val MAX_LOG_LINES = 240
    private const val SCAN_TIMEOUT_MILLIS = 20_000L

    /** 旧工具：40 次 × 120ms = 4.8s 未再广播即从列表移除。 */
    private const val DEVICE_TTL_MILLIS = 4_800L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(OtaUiState())
    val state: StateFlow<OtaUiState> = _state.asStateFlow()

    private val logBuffer = ArrayDeque<String>()
    private var appContext: Context? = null
    private var scanner: OtaScanner? = null
    private var appConnectionObserver: Job? = null

    private var selectedPackage: OtaPackage? = null
    private var activeTransport: OtaGattTransport? = null
    private var activeLeaseTransport: BikeLockOtaTransport? = null
    private var activeSession: OtaSession? = null
    private var scanJob: Job? = null
    private var job: Job? = null

    private var lastLoggedStep: OtaStep? = null
    private var lastLoggedBlock: Int = -1
    private var lastAppConnectionKey: String? = null

    fun initialize(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        scanner = OtaScanner(context.applicationContext)
        // 监听 App 车控连接：已配对且已连上 → 直接显示"当前已连接设备"，不提供扫描/选择。
        appConnectionObserver = scope.launch {
            BikeLockCoordinator.state.collectLatest { bike -> onAppConnectionChanged(bike) }
        }
    }

    // ------------------------------------------------------------------ App 已连接模式

    private fun onAppConnectionChanged(bike: BikeLockUiState) {
        if (_state.value.isBusy) return
        if (_state.value.connectionMode == OtaConnectionMode.SCANNED) return
        val device = bike.activeDevice
        val connected = bike.isReady && device != null
        if (connected) {
            val address = device!!.address
            val key = "$address|${device.name}"
            val modeChanged = _state.value.connectionMode != OtaConnectionMode.APP_CONNECTED
            _state.value = _state.value.copy(
                connectionMode = OtaConnectionMode.APP_CONNECTED,
                connectedDeviceName = device.name,
                connectedDeviceAddress = address,
                stage = if (_state.value.hasPackage) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                stepText = if (_state.value.hasPackage) "固件包已就绪，可以开始升级" else "使用当前已连接车锁",
                scanning = false,
                devices = emptyList(),
            )
            if (modeChanged || key != lastAppConnectionKey) {
                lastAppConnectionKey = key
                appendLog("当前已连接设备：${device.name}（$address），无需扫描/选择")
            }
        } else if (_state.value.connectionMode == OtaConnectionMode.APP_CONNECTED) {
            lastAppConnectionKey = null
            _state.value = _state.value.copy(
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                channelsReady = false,
                mtu = null,
                stage = if (_state.value.hasPackage) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                stepText = "等待车锁连接…",
            )
            appendLog("App 车锁连接已断开，可重新扫描或回车控页连接")
        }
    }

    // ------------------------------------------------------------------ 扫描/连接（车厂模式）

    fun startScan() {
        if (_state.value.connectionMode == OtaConnectionMode.APP_CONNECTED) return
        val context = appContext ?: return
        if (_state.value.scanning || _state.value.isBusy) return
        val activeScanner = scanner ?: OtaScanner(context).also { scanner = it }
        update {
            copy(
                scanning = true,
                devices = emptyList(),
                connectionMode = OtaConnectionMode.NONE,
                stage = if (hasPackage) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                error = null,
                stepText = "扫描附近蓝牙设备…",
            )
        }
        appendLog("开始扫描（过滤：DEV- 前缀 / RSSI ≥ -70 / 4.8s 未发现即移除）")
        scanJob?.cancel()
        scanJob = scope.launch {
            val found = LinkedHashMap<String, Pair<OtaScanDevice, Long>>()
            fun publish() {
                val now = System.currentTimeMillis()
                found.entries.removeAll { now - it.value.second > DEVICE_TTL_MILLIS }
                val devices = found.values.map { it.first }.sortedByDescending { it.rssi }
                update { copy(devices = devices) }
            }
            val pruner = launch {
                while (isActive) {
                    delay(500L)
                    publish()
                }
            }
            try {
                activeScanner.scan(SCAN_TIMEOUT_MILLIS).collect { device ->
                    val isNew = found[device.address] == null
                    found[device.address] = device to System.currentTimeMillis()
                    if (isNew) appendLog("发现设备：${device.name}（${device.address}）RSSI=${device.rssi}")
                    publish()
                }
            } catch (t: Throwable) {
                appendLog("扫描失败：${t.message}")
                update { copy(error = "扫描失败：${t.message}") }
            } finally {
                pruner.cancel()
                update { copy(scanning = false) }
                appendLog("扫描结束，共发现 ${found.size} 个设备")
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (_state.value.scanning) {
            update { copy(scanning = false) }
            appendLog("已停止扫描")
        }
    }

    /** 连接扫描列表里的设备（免配对、无系统连接、无鉴权）。 */
    fun connect(address: String, name: String) {
        if (_state.value.isBusy) return
        val context = appContext ?: return
        stopScan()
        update {
            copy(
                stage = OtaStage.CONNECTING,
                stepText = "连接 $name…",
                error = null,
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                mtu = null,
                channelsReady = false,
            )
        }
        appendLog("开始连接设备：$name（$address）")
        job = scope.launch {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null || !adapter.isEnabled) {
                failConnect("蓝牙未开启")
                return@launch
            }
            val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull()
            if (device == null) {
                failConnect("无法解析设备地址：$address")
                return@launch
            }
            val transport = OtaStandaloneTransport(context, device, name)
            activeTransport = transport
            appendLog("连接中…（免配对 / 无系统连接 / 不做 NUS 鉴权）")
            if (!transport.connect(20_000L)) {
                failConnect("连接失败（设备未响应或距离过远）")
                return@launch
            }
            appendLog("GATT 已连接，先建立 App 级认证（免配对 HOTP，与旧 OTA 工具一致）…")
            if (!transport.authenticate()) {
                failConnect("认证失败（设备未响应鉴权帧）")
                return@launch
            }
            appendLog("认证成功，协商 MTU…")
            val mtu = transport.ensureMtu(131)
            appendLog("实际 MTU = $mtu")
            if (mtu < 131) {
                failConnect("MTU 协商失败（实际 $mtu，需要 131）")
                return@launch
            }
            appendLog("查找 DFU 服务（11110001）…")
            if (!transport.discoverChannels()) {
                failConnect("未找到 DFU 服务（该设备不是可升级的蓝牙模组）")
                return@launch
            }
            appendLog("订阅 DFU 通知…")
            if (!transport.subscribeCc()) {
                failConnect("订阅 DFU 通知失败")
                return@launch
            }
            appendLog("设备就绪：$name（$address），MTU=$mtu")
            update {
                copy(
                    stage = if (hasPackage) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                    stepText = "已连接 $name（MTU=$mtu）",
                    connectionMode = OtaConnectionMode.SCANNED,
                    connectedDeviceName = name,
                    connectedDeviceAddress = address,
                    mtu = mtu,
                    channelsReady = true,
                    error = null,
                )
            }
        }
    }

    fun disconnectDevice() {
        if (_state.value.connectionMode == OtaConnectionMode.APP_CONNECTED) return
        activeTransport?.close()
        activeTransport = null
        update {
            copy(
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                mtu = null,
                channelsReady = false,
                stage = if (hasPackage) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                stepText = "已断开设备",
            )
        }
        appendLog("已断开设备")
    }

    // ------------------------------------------------------------------ 选包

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
            val parsed = withContext(Dispatchers.Default) { OtaPackageParser().parse(bytes, displayName) }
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
                            stage = if (isConnected) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                            progressPercent = 0,
                            stepText = if (isConnected) "固件包已就绪，可以开始升级" else "固件包已就绪，请连接设备",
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

    // ------------------------------------------------------------------ 升级

    fun start() {
        val pkg = selectedPackage
        if (pkg == null) {
            failBeforeStart("请先选择固件包")
            return
        }
        if (_state.value.isBusy) return
        val mode = _state.value.connectionMode
        if (mode == OtaConnectionMode.NONE) {
            failBeforeStart("请先连接设备")
            return
        }
        lastLoggedStep = null
        lastLoggedBlock = -1
        update { copy(stage = OtaStage.RUNNING, progressPercent = 0, stepText = "准备中…", error = null) }
        job = scope.launch {
            var transport: OtaGattTransport? = null
            var lease = false
            if (mode == OtaConnectionMode.APP_CONNECTED) {
                lease = true
                transport = prepareLeaseTransport()
                if (transport == null) return@launch
            } else {
                transport = activeTransport
                if (transport == null || !transport.isConnected) {
                    failBeforeStart("设备连接已断开，请重新扫描连接")
                    return@launch
                }
                appendLog("开始升级：${pkg.displayName} → ${_state.value.connectedDeviceName}")
            }
            val engine = OtaSession(
                transport = transport,
                timing = OtaTimingConfig.legacySafe,
                onProgress = { progress -> onEngineProgress(progress, lease) },
            )
            activeSession = engine
            val result = try {
                engine.run(pkg)
            } catch (t: Throwable) {
                appendLog("升级异常：${t.javaClass.simpleName} ${t.message}")
                null
            }
            activeSession = null
            handleResult(result, transport, lease)
        }
    }

    /**
     * 使用 App 已连接的车锁：申请独占租约 + 预检（MTU / DFU 特征 / 订阅）。
     * 返回 null 表示预检失败（日志/状态已写入）。
     */
    private suspend fun prepareLeaseTransport(): BikeLockOtaTransport? {
        val address = _state.value.connectedDeviceAddress
        if (address.isNullOrBlank()) {
            failBeforeStart("当前没有已连接的车锁")
            return null
        }
        val session = BikeLockCoordinator.beginOtaLease(address)
        if (session == null) {
            failBeforeStart("无法独占当前车锁连接，请回车控页确认已连接")
            return null
        }
        appendLog("使用当前已连接设备：${_state.value.connectedDeviceName}（$address），已申请 OTA 独占（复用已认证车控连接）")
        val transport = BikeLockOtaTransport(session)
        activeLeaseTransport = transport
        val mtu = transport.ensureMtu(131)
        appendLog("实际 MTU = $mtu")
        if (mtu < 131) {
            releaseLease(transport, reconnect = true)
            failBeforeStart("MTU 协商失败（实际 $mtu，需要 131）")
            return null
        }
        if (!transport.discoverChannels()) {
            releaseLease(transport, reconnect = true)
            failBeforeStart("未找到 DFU 服务（该车锁不支持模组升级）")
            return null
        }
        if (!transport.subscribeCc()) {
            releaseLease(transport, reconnect = true)
            failBeforeStart("订阅 DFU 通知失败")
            return null
        }
        return transport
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

    fun onScreenClosed() {
        stopScan()
    }

    // ------------------------------------------------------------------ 内部

    private fun onEngineProgress(progress: OtaProgress, lease: Boolean) {
        if (progress.step == OtaStep.ACTIVATE && lease) {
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

    private fun handleResult(result: OtaResult?, transport: OtaGattTransport, lease: Boolean) {
        when (result) {
            is OtaResult.Success -> {
                appendLog("升级成功：selection=${result.selection}，耗时 ${result.elapsedMillis / 1000}s")
                appendLog("设备正在重启；约 10 秒后可重新连接查看版本")
                update {
                    copy(
                        stage = OtaStage.SUCCESS,
                        progressPercent = 100,
                        stepText = "升级完成，设备重启中",
                        error = null,
                    )
                }
                if (lease) {
                    releaseLease(transport, reconnect = true, expectDeviceReboot = true)
                } else {
                    activeTransport = null
                    transport.close()
                    clearScannedConnection()
                }
            }

            OtaResult.NoUpdateNeeded -> {
                appendLog("设备返回 selection=4：当前固件不旧于该包，无需升级")
                update { copy(stage = OtaStage.SUCCESS, progressPercent = 100, stepText = "无需升级", error = null) }
                finishNonFatal(transport, lease)
            }

            is OtaResult.ImageUpdateRequired -> {
                appendLog("设备返回 selection=3：需要先走 ImageUpdate 小固件路径（v1 不支持）")
                update {
                    copy(
                        stage = OtaStage.FAILED,
                        error = "该包要求 ImageUpdate 路径（v1 不支持），请使用普通 APP1/APP2 包",
                    )
                }
                finishNonFatal(transport, lease)
            }

            is OtaResult.Cancelled -> {
                appendLog("升级已取消（设备仍停留在旧固件）")
                update { copy(stage = OtaStage.CANCELLED, stepText = "已取消") }
                finishNonFatal(transport, lease)
            }

            is OtaResult.Failed -> {
                val message = "${stepLabel(result.step)}：${errorLabel(result.error)}"
                appendLog("升级失败：$message")
                update { copy(stage = OtaStage.FAILED, error = message) }
                finishNonFatal(transport, lease)
            }

            null -> {
                appendLog("升级中断：引擎异常结束")
                update { copy(stage = OtaStage.FAILED, error = "升级中断（引擎异常，详见日志）") }
                finishNonFatal(transport, lease)
            }
        }
        GtLog.i(TAG, "OTA finished result=$result lease=$lease")
    }

    /** 非成功结果：LEASE 模式释放租约恢复车控；SCAN 模式连接还在就保留、断了就清空。 */
    private fun finishNonFatal(transport: OtaGattTransport, lease: Boolean) {
        if (lease) {
            releaseLease(transport, reconnect = true)
            return
        }
        if (transport.isConnected) return
        appendLog("设备连接已断开，需要重新扫描连接")
        if (activeTransport === transport) activeTransport = null
        transport.close()
        clearScannedConnection()
    }

    private fun releaseLease(
        transport: OtaGattTransport,
        reconnect: Boolean,
        expectDeviceReboot: Boolean = false,
    ) {
        if (activeLeaseTransport === transport) activeLeaseTransport = null
        transport.close()
        BikeLockCoordinator.endOtaLease(reconnect = reconnect, expectDeviceReboot = expectDeviceReboot)
    }

    private fun clearScannedConnection() {
        update {
            copy(
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                mtu = null,
                channelsReady = false,
            )
        }
    }

    private fun failConnect(message: String) {
        activeTransport?.close()
        activeTransport = null
        appendLog("连接失败：$message")
        update {
            copy(
                stage = OtaStage.FAILED,
                error = message,
                stepText = "连接失败",
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                mtu = null,
                channelsReady = false,
            )
        }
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
        OtaStep.PREPARE -> "准备（MTU / DFU 服务）"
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
