/**
 * 车锁扫描、连接、GATT 与认证流程。
 *
 * 边界：车锁设备域；禁止与仪表/TBOX 共享协议、适配器或状态机。
 */
/*
 * Bluetooth/Wi-Fi 权限在 MainActivity/权限门禁统一申请；本文件的 BLE 调用已用
 * runCatching 兜底 SecurityException。Lint 看不到入口契约，故在此文件级抑制
 * MissingPermission；不要新增未兜底的蓝牙调用。
 */
@file:Suppress("MissingPermission")

package com.gtapp.gtmap.device.bikelock.connection.internal
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import com.gtapp.gtmap.core.GtLog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import com.gtapp.gtmap.device.bikelock.connection.*

private const val FLOW_TAG = "BikeLockTarget"

internal fun BikeLockCoordinator.connect(
    device: BikeLockDevice,
    requireBond: Boolean,
    useSystemConnectionAuthentication: Boolean = requireBond,
    bluetoothDevice: BluetoothDevice? = null,
    fromReconnect: Boolean = false,
    fastConnect: Boolean = fromReconnect,
    persistLegacy: Boolean = legacyPersistenceEnabled,
    vehicleId: String? = null,
    /**
     * true = 正常车控连接：鉴权后查询一次整车状态，确认链路可用，并启动状态轮询/身份刷新。
     * false = OTA 专用（[connectForOta]）：只做 GATT 连接 + App 级鉴权，不查询整车状态，
     * 也不启动轮询。台架上的模组或未装配整车的车锁可能没有状态回执，不能因此判连接失败。
     */
    probeVehicleState: Boolean = true,
    /** 连接失败后是否自动进入重连循环；OTA 由用户显式操作，失败即止，不后台死循环。 */
    automaticReconnect: Boolean = true,
) {
    if (!initialized || device.profile == BikeLockProfile.UNSUPPORTED) {
        _state.value = _state.value.copy(
            status = BikeLockStatus.Failed,
            error = "暂不支持该车锁型号（错误代码：UNSUPPORTED_PROFILE）"
        )
        return
    }
    if (!fromReconnect) {
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectAttempt = 0
    }
    connectionGeneration += 1
    val generation = connectionGeneration
    // The mode was decided once when this app session first touched this lock.
    // Reconnects must keep using the same mode, even if Android later obtains
    // a system connection on its own.
    val mode = sessionConnectionMode(device.address)
    val leaseVehicleId = vehicleId ?: connectionLease?.vehicleId
    connectionLease = BikeLockConnectionLease(leaseVehicleId, device.address, mode, generation)
    systemDisconnectJob?.cancel()
    systemDisconnectJob = null
    GtLog.i("BikeLockTarget", "lease address=${device.address} mode=$mode generation=$generation fromReconnect=$fromReconnect")
    connectionJob?.cancel()
    connectionJob = scope.launch {
        identityRefreshJob?.cancel()
        identityRefreshJob = null
        vehicleStateMonitorJob?.cancel()
        vehicleStateMonitorJob = null
        connectionWatchdogJob?.cancel()
        connectionWatchdogJob = null
        closeCurrentSession()
        val intendedDevice = (if (persistLegacy) store.load() else _state.value.savedDevices).firstOrNull {
            it.address.equals(device.address, ignoreCase = true)
        }
        _state.value = _state.value.copy(
            status = BikeLockStatus.Connecting,
            activeDevice = intendedDevice,
            error = null,
            isRefreshingIdentity = false,
            poweredOn = null,
            doorsLocked = null,
            armed = null,
            tailgateOpen = null,
            isRefreshingVehicleState = true,
            isReconnecting = fromReconnect,
            reconnectAttempt = if (fromReconnect) reconnectAttempt else 0,
            communicationLogs = emptyList(),
            tailgateCooldownRemaining = 0,
            connectionMode = mode,
            connectionGeneration = generation
        )
        runCatching {
            val target = bluetoothDevice ?: context.getSystemService(android.bluetooth.BluetoothManager::class.java)
                ?.adapter?.getRemoteDevice(device.address)
                ?: throw BikeLockGattException("DEVICE_NOT_FOUND", "系统无法读取这辆车的蓝牙设备")
            if (requireBond && !ensureBonded(target)) {
                throw BikeLockGattException("BOND_NOT_READY", "系统蓝牙配对尚未完成")
            }
            _state.value = _state.value.copy(status = BikeLockStatus.Discovering)
            val connected = connectGattFast(target, reconnecting = fastConnect)
            check(generation == connectionGeneration) { "连接任务已被新的车辆连接替换" }
            session = connected
            connected.onDisconnected = { code ->
                scope.launch {
                    if (generation == connectionGeneration) {
                        handleConnectionLost(disconnectReason(code))
                    }
                }
            }
            connected.onNotification = { frame ->
                scope.launch {
                    if (generation == connectionGeneration && session === connected) {
                        recordReceivedFrame(frame)
                    }
                }
            }
            _state.value = _state.value.copy(status = BikeLockStatus.Authenticating)
            // The direct-fallback protocol is: static handshake first, wait
            // 500 ms, then the dynamic time-based handshake. There is no
            // protocol-mandated wait between "notify enabled" and the static
            // handshake, so start authentication immediately; the old 500 ms
            // settle delay only made startup slower.
            suspend fun sendAppHandshake(systemBonded: Boolean = false) {
                val appFrames = BikeLockProtocol.authenticationFrames(
                    profile = device.profile,
                    systemBonded = systemBonded
                )
                appFrames.forEachIndexed { index, frame ->
                    if (!connected.write(frame)) {
                        throw BikeLockGattException("AUTH_WRITE_FAILED", "车锁认证数据发送失败")
                    }
                    if (index < appFrames.lastIndex) delay(500L)
                }
            }
            var freshIdentity: BikeLockDeviceIdentity? = null
            if (mode == BikeLockConnectionMode.SYSTEM) {
                // Protocol v2-6: the system-bond path connects and queries the
                // device identity directly, without the app handshake.
                val identity = readDeviceIdentityWithRetries(connected)
                freshIdentity = identity
                if (identity == null) {
                    GtLog.w(
                        FLOW_TAG,
                        "system-bond path got no identity reply; falling back to app handshake"
                    )
                    sendAppHandshake(systemBonded = false)
                } else {
                    // GT12 answers 0x10 on a system-bonded link but requires
                    // the static app handshake before answering 0x30/0x14.
                    sendAppHandshake(systemBonded = true)
                }
            } else {
                sendAppHandshake(systemBonded = false)
            }

            val cached = savedDevices().firstOrNull { it.address.equals(device.address, ignoreCase = true) }
            val template = BikeLockVehicleCatalog.resolve(
                brand = cached?.vehicleBrand,
                version = cached?.vehicleVersion,
                hostsUpVersion = cached?.vehicleHostsUpVersion
            )
            // Fresh wire identity must win over any stale cached code; otherwise
            // a previously wrong code (for example GT02) can survive forever.
            val cachedIdentity = freshIdentity ?: identityCache[device.address.uppercase()]
            if (freshIdentity != null) {
                identityCache[device.address.uppercase()] = freshIdentity
            }
            val freshCode = freshIdentity?.let { BikeLockProtocol.modelCode(it) }
            val provisional = BikeLockSavedDevice(
                address = device.address,
                name = device.name,
                profile = device.profile,
                systemBonded = runCatching {
                    target.bondState == BluetoothDevice.BOND_BONDED
                }.getOrDefault(false),
                vehicleModelCode = freshCode ?: cached?.vehicleModelCode
                    ?: cachedIdentity?.let { BikeLockProtocol.modelCode(it) },
                vehicleBrand = freshIdentity?.brand ?: cached?.vehicleBrand ?: cachedIdentity?.brand,
                vehicleVersion = freshIdentity?.version ?: cached?.vehicleVersion ?: cachedIdentity?.version,
                vehicleHostsUpVersion = freshIdentity?.hostsUpVersion
                    ?: cached?.vehicleHostsUpVersion
                    ?: cachedIdentity?.hostsUpVersion,
                vehiclePageKey = cached?.vehiclePageKey ?: template.pageKey,
                vehicleImageAsset = cached?.vehicleImageAsset ?: template.imageAsset,
                identityConfirmedAt = if (freshIdentity != null) {
                    System.currentTimeMillis()
                } else {
                    cached?.identityConfirmedAt ?: 0L
                },
                lastSuccessfulConnectionAt = cached?.lastSuccessfulConnectionAt ?: 0L,
                lastSelectedAt = cached?.lastSelectedAt ?: 0L
            )
            GtLog.i(
                FLOW_TAG,
                "identity resolved address=${device.address} model=${provisional.vehicleModelCode} " +
                    "brand=${provisional.vehicleBrand} version=${provisional.vehicleVersion} " +
                    "hostsUp=${provisional.vehicleHostsUpVersion}"
            )
            if (persistLegacy) store.save(provisional)
            val inMemorySaved = (_state.value.savedDevices + provisional)
                .distinctBy { it.address.uppercase() }
            val prepared = (if (persistLegacy) store.load() else inMemorySaved)
                .first { it.address.equals(device.address, ignoreCase = true) }
            _state.value = _state.value.copy(
                activeDevice = prepared,
                savedDevices = if (persistLegacy) store.load() else inMemorySaved,
                error = null,
                isRefreshingVehicleState = true
            )
            lastHealthyResponseAt = SystemClock.elapsedRealtime()
            consecutiveHealthFailures = 0
            if (probeVehicleState) {
                val healthy = refreshVehicleStateInternal(trackConnectionHealth = false) || run {
                    delay(120L)
                    refreshVehicleStateInternal(trackConnectionHealth = false)
                }
                if (!healthy && freshIdentity == null) {
                    throw BikeLockGattException("PROTOCOL_NO_RESPONSE", "车锁已建立蓝牙连接，但没有回复状态查询")
                }
                if (!healthy) {
                    // GT12 answers identity but currently exposes no 0x30/0x14
                    // status reply. Keep the confirmed session usable instead
                    // of reconnecting forever and hiding the vehicle page.
                    GtLog.w(
                        FLOW_TAG,
                        "identity confirmed but state probe timed out address=${device.address}; continuing"
                    )
                }
            } else {
                GtLog.i(
                    FLOW_TAG,
                    "OTA 模式连接：App 级鉴权已完成，跳过整车状态探询/轮询 address=${device.address}"
                )
            }

            val connectedAt = System.currentTimeMillis()
            if (persistLegacy) store.save(prepared.copy(lastSuccessfulConnectionAt = connectedAt))
            val saved = (if (persistLegacy) store.load() else prepared.copy(lastSuccessfulConnectionAt = connectedAt).let { updated ->
                _state.value.savedDevices.map { existing ->
                    if (existing.address.equals(device.address, ignoreCase = true)) updated else existing
                }
            }).first { it.address.equals(device.address, ignoreCase = true) }
            reconnectAttempt = 0
            _state.value = _state.value.copy(
                status = BikeLockStatus.Ready,
                activeDevice = saved,
                savedDevices = if (persistLegacy) store.load() else _state.value.savedDevices,
                error = null,
                isRefreshingVehicleState = false,
                isReconnecting = false,
                reconnectAttempt = 0
            )
            if (probeVehicleState) startVehicleStateMonitor(saved.address)
            if (probeVehicleState && !saved.hasConfirmedIdentity()) scheduleIdentityRefresh(device.address, persistLegacy)
        }.onFailure { error ->
            if (generation != connectionGeneration || error is kotlinx.coroutines.CancellationException) {
                return@onFailure
            }
            identityRefreshJob?.cancel()
            identityRefreshJob = null
            vehicleStateMonitorJob?.cancel()
            vehicleStateMonitorJob = null
            connectionWatchdogJob?.cancel()
            connectionWatchdogJob = null
            closeCurrentSession()
            switchToAppDirect("CONNECT_FAILED")
            _state.value = _state.value.copy(
                status = BikeLockStatus.Disconnected,
                error = readableConnectionError(error),
                isRefreshingIdentity = false,
                isRefreshingVehicleState = false,
                isReconnecting = automaticReconnect,
                reconnectAttempt = if (automaticReconnect) reconnectAttempt + 1 else 0
            )
            if (automaticReconnect) {
                savedDevices().firstOrNull { it.address.equals(device.address, ignoreCase = true) }
                    ?.let(::scheduleReconnect)
            }
        }
    }
}

/**
 * OTA 专用连接入口：**完全复用**「无配对控车」的既有实现。
 *
 * 与车控连接走同一条 `connect()`：同一套 GATT 建立/服务发现/NUS 通知，同样发送
 * `BikeLockProtocol.authenticationFrames()` 的静态 + 动态 HOTP 鉴权帧（免系统配对/Bond）。
 * 差别只有两点，且都只影响 OTA：
 * - 不查询整车状态（台架模组可能没有整车状态回执）；
 * - 失败不自动重连（OTA 由用户显式触发，失败即返回日志）。
 *
 * 连接成功后 Coordinator 处于 Ready，OTA 再通过 `beginOtaLease` 独占这条已认证会话。
 */
internal fun BikeLockCoordinator.connectForOta(device: BikeLockDevice) {
    connect(
        device = device,
        requireBond = false,
        useSystemConnectionAuthentication = false,
        persistLegacy = false,
        probeVehicleState = false,
        automaticReconnect = false,
    )
}

internal suspend fun BikeLockCoordinator.readDeviceIdentityWithRetries(
    connected: BikeLockGattClient.Session
): BikeLockDeviceIdentity? = requestMutex.withLock {
    repeat(2) { attempt ->
        val query = BikeLockProtocol.deviceInfoQueryFrame()
        recordSentFrame(query)
        check(connected.write(query)) { "车型查询发送失败" }
        val deadline = System.currentTimeMillis() + IDENTITY_RESPONSE_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
            val response = connected.receive(remaining) ?: break
            BikeLockProtocol.parseDeviceInfoResponse(response)?.let { return@withLock it }
        }
        if (attempt < 1) delay(120L)
    }
    null
}

internal suspend fun BikeLockCoordinator.refreshVehicleStateInternal(trackConnectionHealth: Boolean = true): Boolean {
    if (otaLease != null) return false
    val connected = session ?: return false
    if (!connected.isConnected) {
        if (trackConnectionHealth) handleConnectionLost("车锁蓝牙连接已断开（错误代码：GATT_DISCONNECTED）")
        return false
    }
    val active = _state.value.activeDevice ?: return false
    val legacyProtocol = active.vehicleBrand?.trim()?.uppercase() in setOf("BN", "WS")
    _state.value = _state.value.copy(isRefreshingVehicleState = true)
    val brandCode = active.vehicleBrand?.trim()?.uppercase()
    val state = requestMutex.withLock {
        val queries = if (legacyProtocol) {
            listOf(BikeLockProtocol.legacyHostStateQueryFrame())
        } else if (brandCode in setOf("DW", "QT")) {
            // DW/QT 实机优先回复 0x14；先发它可省去一次无效的 0x30 等待。
            listOf(BikeLockProtocol.hostStateQueryFrame(), BikeLockProtocol.vehicleStateQueryFrame())
        } else {
            listOf(BikeLockProtocol.vehicleStateQueryFrame(), BikeLockProtocol.hostStateQueryFrame())
        }
        if (brandCode == "QT") {
            // QT 表里只列了 0x14/0x1F，但门锁状态来自 0x30：
            // 0x14 每次都查；0x30 每 3 次轮询查一次（降频，避免两条查询把链路和命令回执挤掉）。
            val doorQueryDue = qtDoorQueryTick % 3 == 0
            qtDoorQueryTick += 1
            val effectiveQueries = if (doorQueryDue) queries else queries.take(1)
            var merged: BikeLockVehicleState? = null
            effectiveQueries.forEachIndexed { index, query ->
                recordSentFrame(query)
                if (!connected.write(query)) return@forEachIndexed
                val timeout = if (index == 0) HEALTH_RESPONSE_TIMEOUT_MS else HEALTH_RESPONSE_TIMEOUT_MS / 2
                val deadline = System.currentTimeMillis() + timeout
                var parsed: BikeLockVehicleState? = null
                while (parsed == null && System.currentTimeMillis() < deadline) {
                    val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                    val response = connected.receive(remaining) ?: break
                    parsed = BikeLockProtocol.parseVehicleStateResponse(response)
                }
                parsed?.let { merged = mergeVehicleState(merged, it) }
            }
            merged
        } else {
            queries.firstNotNullOfOrNull { query ->
                recordSentFrame(query)
                if (!connected.write(query)) return@firstNotNullOfOrNull null
                val deadline = System.currentTimeMillis() + HEALTH_RESPONSE_TIMEOUT_MS
                var parsed: BikeLockVehicleState? = null
                while (parsed == null && System.currentTimeMillis() < deadline) {
                    val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                    val response = connected.receive(remaining) ?: break
                    parsed = BikeLockProtocol.parseVehicleStateResponse(response)
                }
                parsed
            }
        }
    }
    if (state != null) {
        lastHealthyResponseAt = SystemClock.elapsedRealtime()
        consecutiveHealthFailures = 0
        val ignoreDwHostDoorBit = active.vehicleBrand?.trim()?.uppercase() == "DW" && !state.hasDirectDoorState
        _state.value = _state.value.copy(
            poweredOn = state.poweredOn ?: _state.value.poweredOn,
            doorsLocked = if (ignoreDwHostDoorBit) _state.value.doorsLocked
            else state.doorsLocked ?: _state.value.doorsLocked,
            armed = state.armed ?: _state.value.armed,
            isRefreshingVehicleState = false
        )
        return true
    }
    _state.value = _state.value.copy(isRefreshingVehicleState = false)
    if (trackConnectionHealth) {
        consecutiveHealthFailures += 1
        // Status-query timeouts are not an immediate transport disconnect (some
        // BCMs do not answer every poll), but a long run of silence means the
        // link is dead — for example after Bluetooth was toggled off/on while
        // the GATT session object still reports connected. Reconnect so the
        // "walk into range / radio recovery" path keeps working.
        if (consecutiveHealthFailures >= PROTOCOL_HEALTH_RECONNECT_THRESHOLD) {
            consecutiveHealthFailures = 0
            handleConnectionLost("连续 ${PROTOCOL_HEALTH_RECONNECT_THRESHOLD} 次状态查询无回复（错误代码：PROTOCOL_NO_RESPONSE）")
            return false
        }
        GtLog.w(FLOW_TAG, "vehicle state query timeout failures=$consecutiveHealthFailures address=${active.address}")
    }
    return false
}

internal fun BikeLockCoordinator.startVehicleStateMonitor(address: String) {
    if (otaLease != null) return
    vehicleStateMonitorJob?.cancel()
    connectionWatchdogJob?.cancel()
    vehicleStateMonitorJob = scope.launch {
        while (isActive) {
            delay(VEHICLE_STATE_POLL_INTERVAL_MS)
            val current = _state.value
            if (!current.isReady || current.activeDevice?.address?.equals(address, ignoreCase = true) != true) {
                return@launch
            }
            // A notification or the previous query already supplied a fresh state;
            // avoid immediately queueing another request behind it.
            if (SystemClock.elapsedRealtime() - lastHealthyResponseAt < VEHICLE_STATE_POLL_INTERVAL_MS) {
                continue
            }
            // 用户刚点过按钮：先让命令/回执走完，别让查询抢链路。
            if (SystemClock.elapsedRealtime() - lastUserCommandAtElapsed < 3_000L) {
                continue
            }
            refreshVehicleStateInternal(trackConnectionHealth = true)
        }
    }
    connectionWatchdogJob = scope.launch {
        while (isActive) {
            delay(500L)
            val current = _state.value
            if (!current.isReady || current.activeDevice?.address?.equals(address, ignoreCase = true) != true) {
                return@launch
            }
            // Do not infer a transport disconnect from protocol silence. Some
            // BCM firmwares accept a connection but do not answer every poll;
            // actual disconnects are delivered by BikeLockGattClient.
            if (session?.isConnected != true) {
                handleConnectionLost("车锁蓝牙连接已断开（错误代码：GATT_DISCONNECTED）")
                return@launch
            }
        }
    }
}

internal fun BikeLockCoordinator.pendingStateFor(command: Int, payload: ByteArray): BikeLockVehicleState? {
    val value = payload.firstOrNull()?.toInt()?.and(0xff)
    val brand = _state.value.activeDevice?.vehicleBrand?.trim()?.uppercase()
    return when {
        command == 0x24 -> BikeLockVehicleState(poweredOn = true)
        command == 0x23 && brand in setOf("BN", "WS") -> BikeLockVehicleState(poweredOn = value != 0)
        command == 0x23 -> BikeLockVehicleState(poweredOn = false)
        command == 0x21 && value != null -> BikeLockVehicleState(doorsLocked = value == 0)
        command == 0x28 && brand == "KY" && value != null -> BikeLockVehicleState(doorsLocked = value != 2)
        command == 0x20 && value != null -> BikeLockVehicleState(armed = value != 0)
        else -> null
    }
}

internal fun BikeLockCoordinator.recordSentFrame(frame: ByteArray) {
    val command = sentCommand(frame)
    val meaning = sentMeaning(frame, command)
    if (command != null) lastSentMeaningByCommand[command] = meaning
    val message = "TX  ${frame.toHexLog()}（$meaning）"
    GtLog.d("BikeLockWire", message)
    appendCommunicationLog(message)
}

internal fun BikeLockCoordinator.recordReceivedFrame(frame: ByteArray) {
    val command = frame.getOrNull(1)?.toInt()?.and(0xff)
    val meaning = command?.let(lastSentMeaningByCommand::get)?.let { "${it}回执" } ?: "设备返回"
    val message = "RX  ${frame.toHexLog()}（$meaning）"
    GtLog.d("BikeLockWire", message)
    appendCommunicationLog(message)
    BikeLockProtocol.parseModuleConfigReply(frame)?.let { (command, success) ->
        resolveModuleAck(command, success)
    }
    applyRealtimeVehicleState(frame)
    applyCommandAcknowledgement(frame)
}

/**
 * Notifications are delivered independently of the request/response coroutine.
 * Apply state frames here so a physical action on the vehicle is reflected on the
 * next UI frame instead of waiting for the next polling request to consume it.
 */
internal fun BikeLockCoordinator.applyRealtimeVehicleState(frame: ByteArray) {
    val parsed = BikeLockProtocol.parseVehicleStateResponse(frame) ?: return
    val active = _state.value.activeDevice ?: return
    val isDwHostState = active.vehicleBrand?.trim()?.uppercase() == "DW" && !parsed.hasDirectDoorState
    lastHealthyResponseAt = SystemClock.elapsedRealtime()
    vehicleResponseSequence += 1L
    consecutiveHealthFailures = 0
    _state.value = _state.value.copy(
        poweredOn = parsed.poweredOn ?: _state.value.poweredOn,
        doorsLocked = if (isDwHostState) {
            _state.value.doorsLocked
        } else {
            parsed.doorsLocked ?: _state.value.doorsLocked
        },
        armed = parsed.armed ?: _state.value.armed,
        shakeLevel = parsed.shakeLevel ?: _state.value.shakeLevel,
        autoSensingLevel = parsed.autoSensingLevel ?: _state.value.autoSensingLevel,
        alarmEnabled = parsed.alarmEnabled ?: _state.value.alarmEnabled,
        autoLockEnabled = parsed.autoLockEnabled ?: _state.value.autoLockEnabled,
        leavePowerOff = parsed.leavePowerOff ?: _state.value.leavePowerOff,
        vibrationScanEnabled = parsed.vibrationScanEnabled ?: _state.value.vibrationScanEnabled,
        batteryVoltage = parsed.batteryVoltage ?: _state.value.batteryVoltage,
        tpmsPressure = parsed.tpmsPressure ?: _state.value.tpmsPressure,
        tpmsRaw = parsed.tpmsRaw ?: _state.value.tpmsRaw,
        hostSettingsLoaded = parsed.hasHostSettings || _state.value.hostSettingsLoaded,
        isRefreshingVehicleState = false
    )
}

internal fun BikeLockCoordinator.applyCommandAcknowledgement(frame: ByteArray) {
    lastHealthyResponseAt = SystemClock.elapsedRealtime()
    consecutiveHealthFailures = 0
    if (frame.size != 5 || (frame[0].toInt() and 0xff) != 0x05 ||
        (frame[2].toInt() and 0xff) != 0x01 || (frame[4].toInt() and 0xff) != 0x0a) {
        // 等待回执的指令如果收到的是非标准 5 字节回执，记录原始帧，便于区分
        // “没有回执（超时）”和“回执格式不符（判失败）”。
        val pendingCommand = frame.getOrNull(1)?.toInt()?.and(0xff)
        if (pendingCommand != null && hasPendingSettingAck(pendingCommand)) {
            GtLog.w(
                "BikeLockAck",
                "non-ack response cmd=0x${Integer.toHexString(pendingCommand)} " +
                    "size=${frame.size} data=${frame.toHexLog()}"
            )
        }
        return
    }
    val command = frame[1].toInt() and 0xff
    val ackSuccess = (frame[3].toInt() and 0xff) == 0x01
    resolveSettingAck(command, ackSuccess)
    if (!ackSuccess) {
        pendingStateByCommand.remove(command)
        return
    }
    vehicleResponseSequence += 1L
    if (command == 0x22) {
        _state.value = _state.value.copy(tailgateOpen = _state.value.tailgateOpen != true)
        startTailgateCooldown()
        return
    }
    val pending = pendingStateByCommand.remove(command) ?: return
    _state.value = _state.value.copy(
        poweredOn = pending.poweredOn ?: _state.value.poweredOn,
        doorsLocked = pending.doorsLocked ?: _state.value.doorsLocked,
        armed = pending.armed ?: _state.value.armed
    )
}

internal fun BikeLockCoordinator.startTailgateCooldown() {
    tailgateCooldownJob?.cancel()
    tailgateCooldownJob = scope.launch {
        for (remaining in 3 downTo 1) {
            _state.value = _state.value.copy(tailgateCooldownRemaining = remaining)
            delay(1_000L)
        }
        _state.value = _state.value.copy(tailgateCooldownRemaining = 0)
    }
}

internal fun BikeLockCoordinator.appendCommunicationLog(message: String) {
    val time = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.getDefault()).format(java.util.Date())
    _state.value = _state.value.copy(
        communicationLogs = (_state.value.communicationLogs + "$time  $message").takeLast(40)
    )
}

internal fun BikeLockCoordinator.sentMeaning(frame: ByteArray, command: Int?): String {
    val standard = frame.getOrNull(1)?.toInt()?.and(0xff) == 0
    val value = frame.getOrNull(if (standard) 3 else 2)?.toInt()?.and(0xff)
    val brand = _state.value.activeDevice?.vehicleBrand?.trim()?.uppercase()
    return when (command) {
        0x10 -> "查询设备代号"
        0x30, 0x14, 0xba -> "查询车辆状态"
        0x24 -> "上电"
        0x23 -> if (brand in setOf("BN", "WS")) {
            if (value == 0) "下电" else "上电"
        } else "下电"
        0x20 -> if (value == 0) "撤防" else "设防"
        0x21 -> if (value == 0) "闭锁" else "解锁"
        0x22 -> "尾门开锁"
        0x28 -> if (value == 2) "解锁" else "闭锁"
        else -> "命令 ${command?.let { "%02X".format(it) } ?: "--"}"
    }
}

internal suspend fun BikeLockCoordinator.refreshActiveDeviceIdentityInternal(persistLegacy: Boolean = legacyPersistenceEnabled): Boolean {
    val active = _state.value.activeDevice ?: return false
    val connected = session ?: return false
    val identity = runCatching { readDeviceIdentityWithRetries(connected) }.getOrNull() ?: return false
    val template = BikeLockVehicleCatalog.resolve(identity.brand, identity.version, identity.hostsUpVersion)
    identityCache[active.address.uppercase()] = identity
    val updated = active.copy(
        vehicleModelCode = BikeLockProtocol.modelCode(identity),
        vehicleBrand = identity.brand,
        vehicleVersion = identity.version,
        vehicleHostsUpVersion = identity.hostsUpVersion,
        vehiclePageKey = template.pageKey,
        vehicleImageAsset = template.imageAsset,
        identityConfirmedAt = System.currentTimeMillis(),
        systemBonded = runCatching {
            context.getSystemService(android.bluetooth.BluetoothManager::class.java)
                ?.adapter
                ?.getRemoteDevice(active.address)
                ?.bondState == BluetoothDevice.BOND_BONDED
        }.getOrDefault(false)
    )
    if (persistLegacy) store.save(updated)
    _state.value = _state.value.copy(
        activeDevice = updated,
        savedDevices = if (persistLegacy) store.load() else _state.value.savedDevices,
    )
    return true
}

/** 合并 0x14 / 0x30 两次查询的结果（QT 需要一边给上电、一边给门锁）。 */
private fun mergeVehicleState(
    base: BikeLockVehicleState?,
    next: BikeLockVehicleState,
): BikeLockVehicleState = if (base == null) {
    next
} else {
    next.copy(
        poweredOn = next.poweredOn ?: base.poweredOn,
        doorsLocked = next.doorsLocked ?: base.doorsLocked,
        armed = next.armed ?: base.armed,
        hasDirectDoorState = next.hasDirectDoorState || base.hasDirectDoorState,
        shakeLevel = next.shakeLevel ?: base.shakeLevel,
        autoSensingLevel = next.autoSensingLevel ?: base.autoSensingLevel,
        alarmEnabled = next.alarmEnabled ?: base.alarmEnabled,
        autoLockEnabled = next.autoLockEnabled ?: base.autoLockEnabled,
        leavePowerOff = next.leavePowerOff ?: base.leavePowerOff,
        vibrationScanEnabled = next.vibrationScanEnabled ?: base.vibrationScanEnabled,
        batteryVoltage = next.batteryVoltage ?: base.batteryVoltage,
        tpmsPressure = next.tpmsPressure ?: base.tpmsPressure,
        tpmsRaw = next.tpmsRaw ?: base.tpmsRaw,
        hasHostSettings = next.hasHostSettings || base.hasHostSettings,
    )
}