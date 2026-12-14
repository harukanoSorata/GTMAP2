/**
 * 车锁 BLE 模组 OTA 编排器。
 *
 * **连接只有一条路径：复用 App 现成的「无配对控车」实现**（[BikeLockCoordinator]）。
 * 不再自己开 GATT，也不自己拼鉴权帧——那些都在车控连接里做过了：
 * - 页面进入时若车控链路已 Ready → 直接显示"当前已连接设备：…"，不扫描、不选择；
 * - 未连接 → 车厂工具模式扫描（`DEV-` 前缀 / RSSI ≥ -70 / 4.8s TTL），选中后走
 *   [BikeLockCoordinator.connectForOta]，即同一套 GATT + 静态 + 动态 HOTP 鉴权
 *   （免系统配对/Bond，与车控完全同源）；
 * - 升级时用 `beginOtaLease` 独占这条**已认证**的会话，不新开连接、不重复认证。
 *
 * 批量循环（产线 200~300 台）：
 * - [setAutoLoop] 打开 → 自动「扫描 → 抓取未刷设备 → 连接 → 刷入 → 记录 → 下一台」；
 * - **60 秒内扫不到下一台设备就中止自动升级**（工位电源座子有限，工人刷完拔掉、插下一台），
 *   需要换好设备后重新打开开关；
 * - [setManualConfirm] 打开 → 每台刷入前弹窗等待人工确认（确认/跳过/停止）；
 * - 记录落在 [OtaBatchStore]（App 私有目录），同 MAC + 同固件包 SHA 成功过就自动跳过；
 * - 单台失败自动重试 1 次；连续 3 台失败自动暂停，避免无人值守时放空炮。
 *
 * 注意：与 `com.gtapp.gtmap.ota`（App/仪表 HTTP OTA）没有任何关系。
 */
package com.gtapp.gtmap.device.bikelock.ota

import android.content.Context
import android.net.Uri
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import com.gtapp.gtmap.device.bikelock.connection.BikeLockProfile
import com.gtapp.gtmap.device.bikelock.connection.BikeLockProtocol
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockCoordinator
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockStatus
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockUiState
import com.gtapp.gtmap.device.bikelock.connection.internal.connectForOta
import com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchOutcome
import com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchRecord
import com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchStore
import com.gtapp.gtmap.device.bikelock.ota.batch.isAlreadyUpgraded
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object OtaCoordinator {

    private const val TAG = "BikeLockOta"
    private const val MAX_LOG_LINES = 240
    private const val SCAN_TIMEOUT_MILLIS = 20_000L
    private const val CONNECT_TIMEOUT_MILLIS = 30_000L

    /** 旧工具：40 次 × 120ms = 4.8s 未再广播即从列表移除。 */
    private const val DEVICE_TTL_MILLIS = 4_800L

    // ---- 批量循环参数 ----
    /** 单台设备最多尝试次数（首次 + 重试 1 次）。 */
    private const val BATCH_MAX_ATTEMPTS = 2
    /** 单台失败后到下一次尝试的等待。 */
    private const val BATCH_RETRY_DELAY_MILLIS = 1_200L
    /** 一台结束后的冷却，等设备复位/让出 GATT。 */
    private const val BATCH_COOLDOWN_MILLIS = 1_500L
    /** 连续失败多少台自动暂停（无人值守防放空炮）。 */
    private const val BATCH_CONSECUTIVE_FAILURE_LIMIT = 3
    /** 人工确认等待上限，超时按"跳过"处理，避免卡死。 */
    private const val MANUAL_CONFIRM_TIMEOUT_MILLIS = 5 * 60_000L
    /**
     * 产线节拍：工位电源座子有限，工人刷完一台拔掉、插下一台。
     * **60 秒内没有发现下一台设备就中止自动升级**，需要人工重新打开开关（避免无人值守时一直空转扫描）。
     */
    private const val BATCH_IDLE_SCAN_TIMEOUT_MILLIS = 60_000L

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, error ->
            if (error !is CancellationException) {
                com.gtapp.gtmap.core.GtLog.w(
                    "BikeLockOta",
                    "coroutine failed message=${error.message} ${error::class.simpleName}",
                )
            }
        }
    )
    private val _state = MutableStateFlow(OtaUiState())
    val state: StateFlow<OtaUiState> = _state.asStateFlow()

    private val logBuffer = ArrayDeque<String>()
    private var appContext: Context? = null
    private var scanner: OtaScanner? = null
    private var appConnectionObserver: Job? = null

    private var selectedPackage: OtaPackage? = null
    private var activeLeaseTransport: BikeLockOtaTransport? = null
    private var activeSession: OtaSession? = null
    private var scanJob: Job? = null
    private var connectJob: Job? = null
    private var batchJob: Job? = null
    private var job: Job? = null

    /** 用户在当前页面点「连接」的目标地址；为 null 表示只跟随 App 车控连接。 */
    private var connectTargetAddress: String? = null
    private var lastBikeStatus: BikeLockStatus? = null
    private var lastLoggedStep: OtaStep? = null
    private var lastLoggedBlock: Int = -1
    private var lastAppConnectionKey: String? = null

    // ---- 批量循环运行时状态 ----
    private var batchStore: OtaBatchStore? = null
    private var pendingBatchDecision: CompletableDeferred<OtaBatchDecision>? = null
    private var consecutiveBatchFailures = 0
    /** 本次循环里重试后仍失败的地址：本轮不再自动抓取，避免死磕同一台。 */
    private val batchGaveUp = mutableSetOf<String>()

    /** 用户在批量/单台模式里点了「当前设备 ✕ 取消」：这台按"跳过"处理（不记失败）。 */
    private var manualCancelledAddress: String? = null

    fun initialize(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        scanner = OtaScanner(context.applicationContext)
        batchStore = OtaBatchStore(context.applicationContext)
        _state.value = _state.value.copy(history = batchStore?.records().orEmpty())
        // 监听 App 车控（无配对控车）连接：已连上 → 直接显示"当前已连接设备"，不提供扫描/选择。
        appConnectionObserver = scope.launch {
            BikeLockCoordinator.state.collectLatest { bike -> onAppConnectionChanged(bike) }
        }
    }

    // ------------------------------------------------------ 复用 App 车控连接（无配对控车）

    private fun onAppConnectionChanged(bike: BikeLockUiState) {
        // 升级进行中由引擎自己报告进度/失败，这里只负责展示连接状态。
        if (_state.value.stage == OtaStage.RUNNING) {
            logBikeStatusTransition(bike)
            return
        }
        logBikeStatusTransition(bike)
        val device = bike.activeDevice
        val connected = bike.isReady && device != null
        if (connected) {
            val address = device!!.address
            val target = connectTargetAddress
            if (target != null && !target.equals(address, ignoreCase = true)) return
            connectTargetAddress = null
            connectJob?.cancel()
            connectJob = null
            val key = "$address|${device.name}"
            val modeChanged = _state.value.connectionMode != OtaConnectionMode.APP_CONNECTED
            _state.value = _state.value.copy(
                connectionMode = OtaConnectionMode.APP_CONNECTED,
                connectedDeviceName = device.name,
                connectedDeviceAddress = address,
                stage = if (_state.value.hasPackage) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                stepText = if (_state.value.hasPackage) "固件包已就绪，可以开始升级" else "使用当前已连接设备",
                scanning = false,
                devices = emptyList(),
                error = null,
            )
            if (modeChanged || key != lastAppConnectionKey) {
                lastAppConnectionKey = key
                appendLog("当前已连接设备：${device.name}（$address）")
                appendLog("复用 App 无配对控车连接（已完成 App 级鉴权），升级时独占该连接")
            }
            return
        }
        if (_state.value.connectionMode == OtaConnectionMode.APP_CONNECTED) {
            lastAppConnectionKey = null
            _state.value = _state.value.copy(
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                stage = if (_state.value.hasPackage) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                stepText = "等待车锁连接…",
            )
            appendLog("App 车锁连接已断开，可重新扫描或回车控页连接")
        }
        if (!_state.value.autoLoop &&
            connectTargetAddress != null &&
            bike.status in setOf(BikeLockStatus.Failed, BikeLockStatus.Disconnected) &&
            !bike.isReconnecting
        ) {
            buildConnectionFailure(bike, bike.error ?: "连接未完成")
        }
    }

    /** 把「无配对控车」连接阶段写进 LOG，用户能看到鉴权确实在走。 */
    private fun logBikeStatusTransition(bike: BikeLockUiState) {
        val status = bike.status
        if (status == lastBikeStatus) return
        lastBikeStatus = status
        when (status) {
            BikeLockStatus.Connecting -> appendLog("车锁 GATT 连接中（复用无配对控车）…")
            BikeLockStatus.Discovering -> appendLog("发现服务（NUS 业务服务 / DFU 服务）…")
            BikeLockStatus.Authenticating -> appendLog("App 级鉴权中：静态握手 → 动态 HOTP（免系统配对/Bond）")
            BikeLockStatus.Ready -> appendLog("无配对控车连接就绪（已鉴权）")
            BikeLockStatus.Failed, BikeLockStatus.Disconnected -> Unit
            else -> Unit
        }
    }

    private fun buildConnectionFailure(bike: BikeLockUiState, reason: String) {
        val address = connectTargetAddress
        connectTargetAddress = null
        connectJob?.cancel()
        connectJob = null
        failConnect("连接失败：$reason", address)
    }

    // ------------------------------------------------------ 扫描（车厂模式）

    fun startScan() {
        if (_state.value.autoLoop) {
            appendLog("自动循环进行中，扫描由循环自动执行")
            return
        }
        if (_state.value.connectionMode == OtaConnectionMode.APP_CONNECTED) return
        val context = appContext ?: return
        if (_state.value.scanning || _state.value.isBusy) return
        val activeScanner = scanner ?: OtaScanner(context).also { scanner = it }
        update {
            copy(
                scanning = true,
                devices = emptyList(),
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

    /**
     * 连接扫描列表里的设备。
     *
     * **不自己连**：调用 App 现有的无配对控车连接（[BikeLockCoordinator.connectForOta]），
     * GATT、NUS 通知、静态 + 动态 HOTP 鉴权全部复用同一份实现。
     */
    fun connect(address: String, name: String) {
        if (_state.value.isBusy) return
        if (_state.value.autoLoop) {
            appendLog("自动循环进行中，请先关闭自动循环再手动连接")
            return
        }
        if (_state.value.connectionMode == OtaConnectionMode.APP_CONNECTED) return
        stopScan()
        val profile = BikeLockProtocol.profileFor(name, serviceMatched = false)
        if (profile == BikeLockProfile.UNSUPPORTED) {
            failConnect("暂不支持该设备型号：$name", address)
            return
        }
        connectTargetAddress = address
        lastBikeStatus = null
        update {
            copy(
                stage = OtaStage.CONNECTING,
                stepText = "连接 $name…",
                error = null,
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
            )
        }
        appendLog("开始连接：$name（$address）— 复用 App 无配对控车连接")
        connectJob?.cancel()
        connectJob = scope.launch {
            val connected = runCatching { connectAndAwait(address, name, profile) }.getOrDefault(false)
            if (connected) {
                appendLog("连接就绪：$name（沿用同一份 App 鉴权，无需重复认证）")
                return@launch
            }
            if (connectTargetAddress == null) return@launch
            val reason = BikeLockCoordinator.state.value.error
                ?: "连接超时（${CONNECT_TIMEOUT_MILLIS / 1000}s，设备未响应或距离过远）"
            buildConnectionFailure(BikeLockCoordinator.state.value, reason)
            BikeLockCoordinator.disconnect()
        }
    }

    fun disconnectDevice() {
        if (_state.value.isBusy) return
        if (_state.value.autoLoop) {
            appendLog("自动循环进行中，请先关闭自动循环")
            return
        }
        connectJob?.cancel()
        connectJob = null
        connectTargetAddress = null
        lastBikeStatus = null
        BikeLockCoordinator.disconnect()
        update {
            copy(
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                stage = if (hasPackage) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                stepText = "已断开设备",
            )
        }
        appendLog("已断开设备（同时结束无配对控车连接）")
    }

    /**
     * 当前设备卡片上的 ✕：连错设备时用它取消，然后手动换一台。
     *
     * - 单台模式：断开当前「无配对控车」连接，自动重新扫描，列表里手动选正确的设备；
     * - 自动循环模式：取消当前这台的刷入/连接，**停止自动循环**，这台按"跳过"处理（不记失败），
     *   同样自动重新扫描，方便人工挑设备；换好后可重新打开自动循环。
     */
    fun cancelCurrentDevice() {
        val address = _state.value.connectedDeviceAddress
            ?: BikeLockCoordinator.state.value.activeDevice?.address
        val wasAuto = _state.value.autoLoop
        manualCancelledAddress = address
        appendLog(
            if (wasAuto) "已取消当前设备：停止自动循环，可手动换一台" else "已取消当前设备：断开连接，可重新选择",
        )
        if (wasAuto) {
            update { copy(autoLoop = false, batchPhase = OtaBatchPhase.PAUSED) }
            pendingBatchDecision?.complete(OtaBatchDecision.SKIP)
            pendingBatchDecision = null
        }
        activeSession?.cancel()
        val transport = activeLeaseTransport
        if (transport != null) {
            activeLeaseTransport = null
            transport.close()
        }
        runCatching { BikeLockCoordinator.endOtaLease(reconnect = false) }
        runCatching { BikeLockCoordinator.disconnect() }
        connectJob?.cancel()
        connectJob = null
        connectTargetAddress = null
        lastBikeStatus = null
        update {
            copy(
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                progressPercent = 0,
                stage = if (hasPackage) OtaStage.PACKAGE_READY else OtaStage.IDLE,
                stepText = "已取消当前设备，可手动选择",
                batchCurrentDevice = null,
                batchNotice = "已取消当前设备，可手动选择正确的设备" +
                    if (wasAuto) "；换好后可重新打开自动循环" else "",
                error = null,
            )
        }
        // 取消后立刻把扫描列表拉起来，方便人工点正确的设备。
        startScan()
    }

    // ------------------------------------------------------ 选包

    fun selectPackage(context: Context, uri: Uri) {
        if (_state.value.isBusy) return
        if (_state.value.autoLoop) {
            appendLog("自动循环中不能更换固件包，请先关闭自动循环")
            return
        }
        scope.launch {
            // ContentResolver queries can block for seconds on OEM cloud
            // providers. Never run them on the main thread.
            val displayName = withTimeoutOrNull(3_000L) {
                withContext(Dispatchers.IO) {
                    OtaPackageStore.displayName(context, uri)
                }
            } ?: "firmware.zip"
            appendLog("读取固件包：$displayName")
            val bytes = withTimeoutOrNull(20_000L) {
                withContext(Dispatchers.IO) { OtaPackageStore.readBytes(context, uri) }
            }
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
                            batchNotice = null,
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

    // ------------------------------------------------------ 单台升级

    fun start() {
        val pkg = selectedPackage
        if (pkg == null) {
            failBeforeStart("请先选择固件包")
            return
        }
        if (_state.value.isBusy) return
        if (_state.value.autoLoop) {
            failBeforeStart("自动循环进行中，单台升级请先关闭自动循环")
            return
        }
        if (_state.value.connectionMode != OtaConnectionMode.APP_CONNECTED ||
            _state.value.connectedDeviceAddress.isNullOrBlank()
        ) {
            failBeforeStart("请先连接车锁（复用无配对控车连接）")
            return
        }
        lastLoggedStep = null
        lastLoggedBlock = -1
        update { copy(stage = OtaStage.RUNNING, progressPercent = 0, stepText = "准备中…", error = null) }
        job = scope.launch {
            flashConnected(pkg, reconnectAfter = true, batchMode = false)
        }
    }

    /**
     * 独占 App 已连接的车锁会话：申请租约 + 预检（MTU / DFU 特征 / 订阅），再跑 8 步状态机。
     * 返回 null 表示预检失败（日志/状态已写入）。
     */
    private suspend fun flashConnected(
        pkg: OtaPackage,
        reconnectAfter: Boolean,
        batchMode: Boolean,
    ): OtaResult? {
        val transport = prepareLeaseTransport()
        if (transport == null) {
            if (batchMode) appendLog("预检失败：无法独占当前车锁连接")
            return null
        }
        val engine = OtaSession(
            transport = transport,
            timing = OtaTimingConfig.legacySafe,
            onProgress = { progress -> onEngineProgress(progress) },
        )
        activeSession = engine
        val result = try {
            engine.run(pkg)
        } catch (t: Throwable) {
            appendLog("升级异常：${t.javaClass.simpleName} ${t.message}")
            null
        }
        activeSession = null
        handleResult(result, transport, reconnectAfter, batchMode)
        return result
    }

    private suspend fun prepareLeaseTransport(): BikeLockOtaTransport? {
        // 状态回调是异步的：批量模式刚 Ready 时页面 state 可能还差一拍，用 Coordinator 的 activeDevice 兜底。
        val address = _state.value.connectedDeviceAddress
            ?: BikeLockCoordinator.state.value.activeDevice?.address
        if (address.isNullOrBlank()) {
            failBeforeStart("当前没有已连接的车锁")
            return null
        }
        val displayName = _state.value.connectedDeviceName
            ?: BikeLockCoordinator.state.value.activeDevice?.name
            ?: address
        val session = BikeLockCoordinator.beginOtaLease(address)
        if (session == null) {
            failBeforeStart("无法独占当前车锁连接，请回车控页确认已连接")
            return null
        }
        appendLog("开始升级：$displayName（$address），已独占无配对控车会话（无需重复鉴权）")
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
        // 自动循环中：取消 = 立刻停掉循环 + 取消当前这台（连/刷），并回到扫描列表。
        if (_state.value.autoLoop) {
            appendLog("取消升级：停止自动循环")
            cancelCurrentDevice()
            return
        }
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
        if (_state.value.autoLoop) {
            appendLog("离开页面，已停止自动循环")
            setAutoLoop(false)
        }
    }

    // ------------------------------------------------------ 批量循环 API

    /** 打开/关闭「自动循环 OTA」。 */
    fun setAutoLoop(enabled: Boolean) {
        if (enabled) {
            if (_state.value.autoLoop) return
            if (selectedPackage == null) {
                appendLog("打开自动循环前请先选择固件包")
                update { copy(error = "请先选择固件包", batchNotice = "请先选择固件包，再打开自动循环") }
                return
            }
            if (_state.value.stage == OtaStage.RUNNING) {
                appendLog("单台升级进行中，稍后再开启自动循环")
                return
            }
            consecutiveBatchFailures = 0
            batchGaveUp.clear()
            update {
                copy(
                    autoLoop = true,
                    batchPhase = OtaBatchPhase.SCANNING,
                    batchSuccess = 0,
                    batchFailed = 0,
                    batchSkipped = 0,
                    batchCurrentDevice = null,
                    batchConfirmDevice = null,
                    batchNotice = null,
                    progressPercent = 0,
                    error = null,
                )
            }
            appendLog("自动循环已开启（人工确认：${if (_state.value.manualConfirm) "开" else "关"}）")
            startBatchLoop()
        } else {
            if (!_state.value.autoLoop) return
            update { copy(autoLoop = false) }
            appendLog("正在停止自动循环（当前设备刷完后停止）")
            pendingBatchDecision?.complete(OtaBatchDecision.SKIP)
            pendingBatchDecision = null
        }
    }

    /** 打开/关闭「每台人工确认」。 */
    fun setManualConfirm(enabled: Boolean) {
        if (_state.value.manualConfirm == enabled) return
        update { copy(manualConfirm = enabled) }
        appendLog(
            if (enabled) "人工确认已开启：每台刷入前等待确认" else "人工确认已关闭：全自动刷入",
        )
    }

    /** 人工确认弹窗：确认刷入。 */
    fun confirmBatchDevice() {
        val pending = pendingBatchDecision ?: return
        appendLog("人工确认：刷入 ${_state.value.batchConfirmDevice?.name.orEmpty()}")
        pending.complete(OtaBatchDecision.FLASH)
    }

    /** 人工确认弹窗：跳过这台。 */
    fun skipBatchDevice() {
        val pending = pendingBatchDecision ?: return
        appendLog("人工跳过：${_state.value.batchConfirmDevice?.name.orEmpty()}")
        pending.complete(OtaBatchDecision.SKIP)
    }

    /** 人工确认弹窗：停止整个循环。 */
    fun stopBatchLoop() {
        appendLog("人工停止自动循环")
        setAutoLoop(false)
    }

    /** 清空已刷记录（下一轮会重新刷所有设备）。 */
    fun clearBatchHistory() {
        if (_state.value.autoLoop) {
            appendLog("自动循环进行中，不能清空记录")
            return
        }
        batchStore?.clear()
        update { copy(history = emptyList()) }
        appendLog("已清空批量刷入记录")
    }

    // ------------------------------------------------------ 批量循环实现

    private fun startBatchLoop() {
        batchJob?.cancel()
        batchJob = scope.launch {
            appendLog("自动循环开始：扫描 → 抓取 → 刷入 → 记录")
            var successCount = 0
            var failedCount = 0
            var skippedCount = 0
            while (isActive && _state.value.autoLoop) {
                val pkg = selectedPackage
                if (pkg == null) {
                    appendLog("没有固件包，停止自动循环")
                    update { copy(autoLoop = false, batchPhase = OtaBatchPhase.PAUSED, error = "请先选择固件包") }
                    break
                }
                // 1. 扫描抓取一台未刷过的设备；60 秒内没有下一台就中止整轮自动升级
                setBatchPhase(OtaBatchPhase.SCANNING, current = null)
                val candidate = awaitBatchCandidate(pkg.sha256)
                if (!isActive || !_state.value.autoLoop) break
                if (candidate == null) {
                    appendLog(
                        "${BATCH_IDLE_SCAN_TIMEOUT_MILLIS / 1000} 秒内没有发现下一台设备，" +
                            "自动循环已中止。请换好下一台后重新打开「自动循环 OTA」",
                    )
                    update {
                        copy(
                            autoLoop = false,
                            batchPhase = OtaBatchPhase.PAUSED,
                            batchNotice = "${BATCH_IDLE_SCAN_TIMEOUT_MILLIS / 1000} 秒内未发现下一台设备，" +
                                "已中止；换好设备后请重新打开自动循环",
                            error = "${BATCH_IDLE_SCAN_TIMEOUT_MILLIS / 1000} 秒内未发现下一台设备，已中止；" +
                                "换好设备后请重新打开自动循环",
                        )
                    }
                    break
                }
                appendLog("发现待刷设备：${candidate.name}（${candidate.address}）RSSI=${candidate.rssi}")

                // 2. 人工确认（可选）
                if (_state.value.manualConfirm) {
                    when (awaitManualDecision(candidate)) {
                        OtaBatchDecision.STOP -> {
                            appendLog("人工停止循环")
                            update { copy(autoLoop = false) }
                            break
                        }
                        OtaBatchDecision.SKIP -> {
                            // 人工跳过 = 本轮不再抓这台，避免立刻又弹同一个确认框。
                            batchGaveUp.add(candidate.address)
                            skippedCount += 1
                            update { copy(batchSkipped = skippedCount, batchConfirmDevice = null) }
                            appendLog("已跳过 ${candidate.name}，继续扫描")
                            continue
                        }
                        OtaBatchDecision.FLASH -> update { copy(batchConfirmDevice = null) }
                    }
                }
                if (!_state.value.autoLoop) break

                // 3. 连接 + 刷入（失败自动重试一次）
                val profile = BikeLockProtocol.profileFor(candidate.name, serviceMatched = false)
                var result: OtaResult? = null
                var attempt = 0
                while (attempt < BATCH_MAX_ATTEMPTS && isActive && _state.value.autoLoop) {
                    attempt += 1
                    if (attempt > 1) appendLog("重试 ${candidate.name}（第 $attempt 次）")
                    setBatchPhase(OtaBatchPhase.CONNECTING, candidate.name)
                    val connected = runCatching {
                        connectAndAwait(candidate.address, candidate.name, profile)
                    }.getOrDefault(false)
                    if (!connected) {
                        if (manualCancelledAddress.equals(candidate.address, ignoreCase = true)) break
                        appendLog("连接失败：${BikeLockCoordinator.state.value.error ?: "设备未响应"}")
                        disconnectBatch()
                        delay(BATCH_RETRY_DELAY_MILLIS)
                        continue
                    }
                    setBatchPhase(OtaBatchPhase.FLASHING, candidate.name)
                    result = flashConnected(pkg, reconnectAfter = false, batchMode = true)
                    if (result is OtaResult.Success || result is OtaResult.NoUpdateNeeded) break
                    if (manualCancelledAddress.equals(candidate.address, ignoreCase = true)) break
                    appendLog("刷入未成功（第 $attempt 次）")
                    disconnectBatch()
                    delay(BATCH_RETRY_DELAY_MILLIS)
                }

                // 4. 记录结果（人工 ✕ 取消的按"跳过"处理，不记失败）
                val manuallyCancelled =
                    manualCancelledAddress?.equals(candidate.address, ignoreCase = true) == true
                if (manuallyCancelled) {
                    manualCancelledAddress = null
                    batchGaveUp.add(candidate.address)
                    skippedCount += 1
                    update { copy(batchSkipped = skippedCount, batchCurrentDevice = null) }
                    appendLog("已取消 ${candidate.name}：本轮不再抓取，可手动选择正确的设备")
                    disconnectBatch()
                    break
                }
                val success = result is OtaResult.Success || result is OtaResult.NoUpdateNeeded
                recordBatchOutcome(candidate, pkg, success, result)
                disconnectBatch()
                if (success) {
                    successCount += 1
                    consecutiveBatchFailures = 0
                } else {
                    failedCount += 1
                    consecutiveBatchFailures += 1
                    batchGaveUp.add(candidate.address)
                }
                update {
                    copy(
                        batchSuccess = successCount,
                        batchFailed = failedCount,
                        batchSkipped = skippedCount,
                        batchCurrentDevice = null,
                    )
                }

                // 5. 安全兜底：连续失败暂停
                if (!success && consecutiveBatchFailures >= BATCH_CONSECUTIVE_FAILURE_LIMIT) {
                    appendLog("连续 $consecutiveBatchFailures 台失败，已自动暂停自动循环")
                    update {
                        copy(
                            autoLoop = false,
                            batchPhase = OtaBatchPhase.PAUSED,
                            error = "连续 $BATCH_CONSECUTIVE_FAILURE_LIMIT 台失败，已暂停：请检查设备/固件包后重新开启",
                        )
                    }
                    break
                }

                setBatchPhase(OtaBatchPhase.COOLDOWN, current = null)
                delay(BATCH_COOLDOWN_MILLIS)
            }

            pendingBatchDecision = null
            val paused = _state.value.batchPhase == OtaBatchPhase.PAUSED
            update {
                copy(
                    autoLoop = false,
                    batchPhase = if (paused) OtaBatchPhase.PAUSED else OtaBatchPhase.OFF,
                    batchCurrentDevice = null,
                    batchConfirmDevice = null,
                )
            }
            appendLog("自动循环结束：本批成功 $successCount 台，失败 $failedCount 台，跳过 $skippedCount 台")
        }
    }

    /** 扫描到第一台「当前固件包没刷成功过、本轮没放弃」的设备（最长等 60 秒）。 */
    private suspend fun awaitBatchCandidate(packageSha256: String): OtaScanDevice? {
        val context = appContext ?: return null
        val activeScanner = scanner ?: OtaScanner(context).also { scanner = it }
        appendLog("扫描下一台设备（最长等待 ${BATCH_IDLE_SCAN_TIMEOUT_MILLIS / 1000} 秒）…")
        return try {
            withTimeoutOrNull(BATCH_IDLE_SCAN_TIMEOUT_MILLIS + 1_000L) {
                activeScanner.scan(BATCH_IDLE_SCAN_TIMEOUT_MILLIS).firstOrNull { device ->
                    !_state.value.history.isAlreadyUpgraded(device.address, packageSha256) &&
                        device.address !in batchGaveUp
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            appendLog("批量扫描失败：${t.message}")
            null
        }
    }

    private suspend fun awaitManualDecision(device: OtaScanDevice): OtaBatchDecision {
        val deferred = CompletableDeferred<OtaBatchDecision>()
        pendingBatchDecision = deferred
        update {
            copy(
                batchPhase = OtaBatchPhase.WAITING_CONFIRM,
                batchConfirmDevice = device,
                batchCurrentDevice = device.name,
            )
        }
        appendLog("等待人工确认：${device.name}（${device.address}）")
        val decision = withTimeoutOrNull(MANUAL_CONFIRM_TIMEOUT_MILLIS) { deferred.await() }
        if (decision == null) appendLog("人工确认超时（5 分钟），跳过 ${device.name}")
        pendingBatchDecision = null
        return decision ?: OtaBatchDecision.SKIP
    }

    /**
     * 用「无配对控车」连接一台设备并等它 Ready。
     * 成功返回 true；失败/超时返回 false（不抛异常，批量循环据此继续下一台）。
     */
    private suspend fun connectAndAwait(
        address: String,
        name: String,
        profile: BikeLockProfile,
    ): Boolean {
        val current = BikeLockCoordinator.state.value
        if (current.isReady && current.activeDevice?.address?.equals(address, ignoreCase = true) == true) {
            return true
        }
        if (current.isReady) {
            appendLog("切换连接：${current.activeDevice?.name} → $name")
        }
        runCatching {
            BikeLockCoordinator.connectForOta(BikeLockDevice(address = address, name = name, profile = profile))
        }
        var becameActive = false
        val deadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MILLIS
        while (currentCoroutineContext().isActive && System.currentTimeMillis() < deadline) {
            val bike = BikeLockCoordinator.state.value
            val active = bike.activeDevice
            if (bike.isReady && active != null && active.address.equals(address, ignoreCase = true)) {
                return true
            }
            if (bike.status in setOf(
                    BikeLockStatus.Connecting,
                    BikeLockStatus.Discovering,
                    BikeLockStatus.Authenticating,
                )
            ) {
                becameActive = true
            }
            if (becameActive &&
                bike.status in setOf(BikeLockStatus.Failed, BikeLockStatus.Disconnected) &&
                !bike.isReconnecting
            ) {
                return false
            }
            delay(100L)
        }
        return false
    }

    /** 释放当前 GATT 会话，让下一台设备可以扫描/连接。 */
    private fun disconnectBatch() {
        activeLeaseTransport = null
        runCatching { BikeLockCoordinator.disconnect() }
        update {
            copy(
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                progressPercent = 0,
            )
        }
    }

    private fun setBatchPhase(phase: OtaBatchPhase, current: String?) {
        update { copy(batchPhase = phase, batchCurrentDevice = current) }
    }

    private fun recordBatchOutcome(
        device: OtaScanDevice,
        pkg: OtaPackage,
        success: Boolean,
        result: OtaResult?,
    ) {
        val detail = when (result) {
            is OtaResult.Success -> "selection=${result.selection}"
            OtaResult.NoUpdateNeeded -> "无需升级"
            is OtaResult.Failed -> "${stepLabel(result.step)}：${errorLabel(result.error)}"
            is OtaResult.ImageUpdateRequired -> "需要 ImageUpdate 路径"
            is OtaResult.Cancelled -> "已取消"
            null -> "未完成"
        }
        val record = OtaBatchRecord(
            address = device.address,
            name = device.name,
            packageSha256 = pkg.sha256,
            packageName = pkg.displayName,
            outcome = if (success) OtaBatchOutcome.SUCCESS else OtaBatchOutcome.FAILED,
            timestampMillis = System.currentTimeMillis(),
            detail = detail,
        )
        val records = batchStore?.record(record).orEmpty()
        update { copy(history = records) }
        appendLog(
            "记录：${device.name}（${device.address}）" +
                if (success) "已刷入（$detail）" else "失败（$detail）",
        )
    }

    // ------------------------------------------------------ 内部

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

    private fun handleResult(
        result: OtaResult?,
        transport: OtaGattTransport,
        reconnectAfter: Boolean,
        batchMode: Boolean,
    ) {
        when (result) {
            is OtaResult.Success -> {
                appendLog("升级成功：selection=${result.selection}，耗时 ${result.elapsedMillis / 1000}s")
                if (!batchMode) {
                    appendLog("设备正在重启；约 10 秒后可重新连接查看版本")
                    update {
                        copy(
                            stage = OtaStage.SUCCESS,
                            progressPercent = 100,
                            stepText = "升级完成，设备重启中",
                            error = null,
                        )
                    }
                }
                releaseLease(transport, reconnect = reconnectAfter, expectDeviceReboot = reconnectAfter)
            }

            OtaResult.NoUpdateNeeded -> {
                appendLog("设备返回 selection=4：当前固件不旧于该包，无需升级")
                if (!batchMode) {
                    update { copy(stage = OtaStage.SUCCESS, progressPercent = 100, stepText = "无需升级", error = null) }
                }
                releaseLease(transport, reconnect = reconnectAfter)
            }

            is OtaResult.ImageUpdateRequired -> {
                appendLog("设备返回 selection=3：需要先走 ImageUpdate 小固件路径（v1 不支持）")
                if (!batchMode) {
                    update {
                        copy(
                            stage = OtaStage.FAILED,
                            error = "该包要求 ImageUpdate 路径（v1 不支持），请使用普通 APP1/APP2 包",
                        )
                    }
                }
                releaseLease(transport, reconnect = reconnectAfter)
            }

            is OtaResult.Cancelled -> {
                appendLog("升级已取消（设备仍停留在旧固件）")
                if (!batchMode) update { copy(stage = OtaStage.CANCELLED, stepText = "已取消") }
                releaseLease(transport, reconnect = reconnectAfter)
            }

            is OtaResult.Failed -> {
                val message = "${stepLabel(result.step)}：${errorLabel(result.error)}"
                appendLog("升级失败：$message")
                if (!batchMode) update { copy(stage = OtaStage.FAILED, error = message) }
                releaseLease(transport, reconnect = reconnectAfter)
            }

            null -> {
                appendLog("升级中断：引擎异常结束")
                if (!batchMode) update { copy(stage = OtaStage.FAILED, error = "升级中断（引擎异常，详见日志）") }
                releaseLease(transport, reconnect = reconnectAfter)
            }
        }
        GtLog.i(TAG, "OTA finished result=$result batch=$batchMode")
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

    private fun failConnect(message: String, address: String?) {
        connectTargetAddress = null
        connectJob?.cancel()
        connectJob = null
        appendLog(message)
        update {
            copy(
                stage = OtaStage.FAILED,
                error = message,
                stepText = "连接失败",
                connectionMode = OtaConnectionMode.NONE,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
            )
        }
        if (address != null) {
            appendLog("可重试：再次点击设备列表，或回车控页确认车锁可连接")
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
