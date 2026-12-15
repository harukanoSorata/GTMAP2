/**
 * 车锁连接/身份/重连/命令总协调器。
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

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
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
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.vehicle.data.legacy.LegacyBikeLockReader
import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import org.json.JSONArray
import org.json.JSONObject

/*
 * Device isolation note:
 * Bike-lock/instrument/TBOX implementations must stay independent. Shared code is
 * limited to the generic contracts in device/core; do not merge device-specific
 * protocol, adapter or state-machine logic across the three families.
 */


internal object BikeLockCoordinator {
    internal var initialized = false
    internal lateinit var context: Context
    internal lateinit var client: BikeLockGattClient
    internal lateinit var store: BikeLockSessionDeviceCache
    internal var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var scanJob: Job? = null
    private var bluetoothStateReceiver: BroadcastReceiver? = null
    internal var identityRefreshJob: Job? = null
    internal var vehicleStateMonitorJob: Job? = null
    internal var connectionWatchdogJob: Job? = null
    internal var connectionJob: Job? = null
    internal var reconnectJob: Job? = null
    internal var session: BikeLockGattClient.Session? = null
    internal val requestMutex = Mutex()
    // Serialize the complete write -> reply window. A write-only lock still
    // lets a second command consume the first command's notification.
    private val commandMutex = Mutex()
    internal val lastSentMeaningByCommand = mutableMapOf<Int, String>()
    internal val pendingStateByCommand = mutableMapOf<Int, BikeLockVehicleState>()
    private val pendingSettingAcks = mutableMapOf<Int, (Boolean) -> Unit>()
    private val settingAckJobs = mutableMapOf<Int, Job>()
    private val pendingModuleAcks = mutableMapOf<Int, (Boolean) -> Unit>()
    private val moduleAckJobs = mutableMapOf<Int, Job>()
    internal var tailgateCooldownJob: Job? = null
    private var startupAutoConnectAttempted = false

    /**
     * Formal device adapters persist verified identities in Room/cloud. The
     * compatibility preference mirror is read-only during normal runtime.
     */
    @Volatile
    internal var legacyPersistenceEnabled = false
    internal var connectionGeneration = 0L
    internal var connectionLease: BikeLockConnectionLease? = null
    internal val systemTransportProvider: SystemBikeLockTransportProvider =
        object : SystemBikeLockTransportProvider {
            override fun isAvailable(): Boolean = true
            override fun isConnected(address: String): Boolean = client.connectedDevices(setOf(address))
                .any { it.address.equals(address, ignoreCase = true) }
        }

    /**
     * Connection mode is decided once per lock address per app launch:
     * - system bond is a precondition;
     * - the deciding condition is whether Android really holds a GATT
     *   connection right now.
     * Reconnects must reuse this decision for the whole app session; they may
     * not switch between SYSTEM and APP_DIRECT even if the system connects
     * later.
     */
    internal val sessionConnectionModes = mutableMapOf<String, BikeLockConnectionMode>()
    internal var systemDisconnectJob: Job? = null
    internal var reconnectAttempt = 0
    internal var lastHealthyResponseAt = 0L
    /** 用户最近一次下发命令的时间：轮询主动避让，避免查询把命令回执/写通道挤掉。 */
    internal var lastUserCommandAtElapsed = 0L
    /** 会话级身份缓存：车型/版本查过一次就复用，不断开重连不重复查。 */
    internal val identityCache = mutableMapOf<String, BikeLockDeviceIdentity>()
    /** QT 门锁状态查询降频计数（每 3 次轮询查一次 0x30）。 */
    internal var qtDoorQueryTick = 0
    internal var vehicleResponseSequence = 0L
    internal var consecutiveHealthFailures = 0

    // ---- 车锁 BLE 模组 OTA 独占租约 ----
    // OTA 期间停掉状态轮询/看门狗/身份刷新/自动重连，并拒绝普通命令，
    // 避免业务帧与 DFU 帧抢同一条 GATT；0x07 激活后设备复位属于"预期断线"。
    internal data class OtaLease(
        val address: String,
        val generation: Long,
        var expectDeviceReboot: Boolean = false,
    )

    internal var otaLease: OtaLease? = null
    internal val isOtaLeaseActive: Boolean get() = otaLease != null
    internal val _state = MutableStateFlow(BikeLockUiState())
    val state: StateFlow<BikeLockUiState> = _state.asStateFlow()
    internal val identityRetryDelaysMs = longArrayOf(1_500L, 3_000L, 6_000L, 12_000L, 20_000L)
    // Retry immediately. A GATT attempt includes connection, service discovery
    // and notification setup. The timeout is only an upper bound: nearby locks
    // complete immediately, while slow Android stacks are not aborted mid-setup.
    internal const val RECONNECT_INTERVAL_MS = 300L
    internal const val RECONNECT_GATT_TIMEOUT_MS = 1_700L
    internal const val HEALTH_RESPONSE_TIMEOUT_MS = 800L
    /** Identity can arrive after the first status window on slower GT modules. */
    internal const val IDENTITY_RESPONSE_TIMEOUT_MS = 1_500L
    // 8 polls × 2 s ≈ 16 s of complete protocol silence. At that point the GATT
    // object can still claim "connected" after a radio toggle, so force a clean
    // reconnect instead of showing a permanently fake online state.
    internal const val PROTOCOL_HEALTH_RECONNECT_THRESHOLD = 8
    internal const val HEALTH_DISCONNECT_TIMEOUT_MS = 4_000L
    internal const val VEHICLE_STATE_POLL_INTERVAL_MS = 2_000L
    // Bluetooth remains the primary channel for a full two seconds. The fallback
    // is triggered only after this wait and is launched independently by the caller.
    private const val COMMAND_RESPONSE_TIMEOUT_MS = 2_000L
    private const val SYSTEM_DISCONNECT_GRACE_MS = 500L

    fun initialize(appContext: Context) {
        if (initialized) return
        context = appContext.applicationContext
        client = BikeLockGattClient(context)
        store = BikeLockSessionDeviceCache(context)
        BikeLockVehicleCatalog.initialize(context)
        _state.value = BikeLockUiState(
            savedDevices = if (legacyPersistenceEnabled) store.load() else emptyList()
        )
        initialized = true
        // The formal vehicle-container flow owns persistence. Legacy imports
        // are read-only during startup; callers that explicitly support the
        // retired settings flow may opt in with persistLegacy=true.
        syncBondedLocksToGarage(persistLegacy = false)
        registerBluetoothStateReceiver()
    }

    /**
     * If Bluetooth is toggled off/on while the app stays in the foreground,
     * resume the retry loop instead of waiting for the next activity restart.
     * This is the "open the app at 100 m, then walk into range" scenario.
     */
    fun onBluetoothEnabled() {
        if (!initialized) return
        val adapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
        if (runCatching { adapter?.isEnabled == true }.getOrDefault(false).not()) return
        if (_state.value.isReady) return
        val active = _state.value.activeDevice
        if (active == null) {
            autoConnectLatest()
            return
        }
        if (connectionJob?.isActive == true) return
        if (reconnectJob?.isActive == true) return
        GtLog.i("BikeLockTarget", "bluetooth enabled, resuming reconnect address=${active.address}")
        scheduleReconnect(active)
    }

    private fun registerBluetoothStateReceiver() {
        if (bluetoothStateReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                    BluetoothAdapter.STATE_ON -> onBluetoothEnabled()
                    BluetoothAdapter.STATE_OFF -> GtLog.w("BikeLockTarget", "bluetooth disabled; reconnect pauses")
                }
            }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(
                    receiver,
                    IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                    Context.RECEIVER_NOT_EXPORTED,
                )
            } else {
                context.registerReceiver(
                    receiver,
                    IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                )
            }
        }.onSuccess {
            bluetoothStateReceiver = receiver
        }.onFailure {
            GtLog.w("BikeLockTarget", "register bluetooth state receiver failed: ${it.message}")
        }
    }

    /** Controls whether compatibility preference writes are allowed for the next operation. */
    fun setLegacyPersistenceEnabled(enabled: Boolean) {
        legacyPersistenceEnabled = enabled
    }

    /**
     * Entry point for a future vendor/system transport callback. A transient
     * Android connected-device query must not cause a mode switch; only a
     * continuous absence for the grace period is considered a real loss.
     */
    fun onSystemConnectionChanged(address: String, connected: Boolean) {
        val lease = connectionLease ?: return
        if (lease.mode != BikeLockConnectionMode.SYSTEM ||
            !lease.address.equals(address, ignoreCase = true)
        ) return
        if (connected) {
            systemDisconnectJob?.cancel()
            systemDisconnectJob = null
            return
        }
        if (systemDisconnectJob?.isActive == true) return
        val generation = lease.generation
        systemDisconnectJob = scope.launch {
            delay(SYSTEM_DISCONNECT_GRACE_MS)
            val current = connectionLease
            if (current?.generation == generation &&
                current.mode == BikeLockConnectionMode.SYSTEM &&
                current.address.equals(address, ignoreCase = true) &&
                !systemTransportProvider.isConnected(address)
            ) {
                handleConnectionLost("系统蓝牙连接已断开（持续${SYSTEM_DISCONNECT_GRACE_MS}ms）")
            }
        }
    }

    /** Imports already bonded locks without requiring a model query or a confirmation dialog. */
    fun syncBondedLocksToGarage(persistLegacy: Boolean = false): List<BikeLockSavedDevice> {
        if (!initialized) return emptyList()
        val existing = savedDevicesByAddress()
        val imported = client.bondedDevices()
            .filter { it.profile != BikeLockProfile.UNSUPPORTED }
            .map { device ->
                existing[device.address.uppercase()] ?: BikeLockSavedDevice(
                    address = device.address,
                    name = device.name,
                    profile = device.profile,
                    systemBonded = true
                )
            }
        val newlyImported = imported.filterNot { existing.containsKey(it.address.uppercase()) }
        if (persistLegacy) newlyImported.forEach(store::save)
        val saved = if (persistLegacy) store.load() else (_state.value.savedDevices + newlyImported)
            .distinctBy { it.address.uppercase() }
        _state.value = _state.value.copy(savedDevices = saved)
        return imported.filterNot { existing.containsKey(it.address.uppercase()) }
    }

    /** Saves a newly bonded device immediately; identity remains optional until a later connect. */
    fun importSystemBondedLock(device: BikeLockDevice, persistLegacy: Boolean = false): BikeLockSavedDevice? {
        if (!initialized || device.profile == BikeLockProfile.UNSUPPORTED) return null
        val existing = savedDevices().firstOrNull { it.address.equals(device.address, ignoreCase = true) }
        if (existing != null) {
            _state.value = _state.value.copy(savedDevices = if (persistLegacy) store.load() else _state.value.savedDevices)
            return existing
        }
        val saved = BikeLockSavedDevice(
            address = device.address,
            name = device.name,
            profile = device.profile,
            systemBonded = true
        )
        if (persistLegacy) store.save(saved)
        _state.value = _state.value.copy(
            savedDevices = if (persistLegacy) store.load() else _state.value.savedDevices + saved,
        )
        return saved
    }

    fun startScan(persistLegacy: Boolean = false) {
        if (!initialized) return
        syncBondedLocksToGarage(persistLegacy)
        scanJob?.cancel()
        scanJob = scope.launch {
            _state.value = _state.value.copy(
                status = BikeLockStatus.Scanning,
                devices = client.bondedDevices(),
                error = null
            )
            runCatching {
                client.scan().collect { device ->
                    val updated = _state.value.devices
                        .filterNot { it.address.equals(device.address, ignoreCase = true) } + device
                    _state.value = _state.value.copy(devices = updated)
                    if (isSystemBonded(device.address)) {
                        importSystemBondedLock(device, persistLegacy)
                    }
                }
            }.onFailure { error ->
                _state.value = _state.value.copy(status = BikeLockStatus.Failed, error = error.message ?: "蓝牙扫描失败")
            }
            if (_state.value.status == BikeLockStatus.Scanning) {
                _state.value = _state.value.copy(status = BikeLockStatus.Idle)
            }
        }
    }

    /** Stops an in-flight discovery pass without touching an active GATT session. */
    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (_state.value.status == BikeLockStatus.Scanning) {
            _state.value = _state.value.copy(status = BikeLockStatus.Idle, error = null)
        }
    }

    fun pairDirect(device: BikeLockDevice, persistLegacy: Boolean = false) {
        legacyPersistenceEnabled = persistLegacy
        connect(device, requireBond = false, persistLegacy = persistLegacy)
    }

    fun pairWithSystemBond(device: BikeLockDevice, persistLegacy: Boolean = false) {
        legacyPersistenceEnabled = persistLegacy
        connect(device, requireBond = true, persistLegacy = persistLegacy)
    }

    fun inspectSystemBluetooth(): BikeLockSystemDetection {
        if (!initialized) return BikeLockSystemDetection()
        val savedByAddress = savedDevicesByAddress()
        val knownAddresses = savedByAddress.keys
        val connected = client.connectedDevices(knownAddresses).map(::normalize)
            .firstOrNull { it.profile != BikeLockProfile.UNSUPPORTED }
        val bonded = client.bondedDevices(knownAddresses)
            .map(::normalize)
            .filter { it.profile != BikeLockProfile.UNSUPPORTED }
            .distinctBy { it.address.uppercase() }
            .firstOrNull()
        return BikeLockSystemDetection(connected = connected, bonded = bonded)
    }

    /**
     * Returns system-connected devices first, then system-bonded devices. The UI deliberately
     * offers only one device per add action, but needs the full ordered set to skip duplicates.
     */
    fun systemLockCandidates(): List<BikeLockDevice> {
        if (!initialized) return emptyList()
        val savedByAddress = savedDevicesByAddress()
        val knownAddresses = savedByAddress.keys
        return (client.connectedDevices(knownAddresses) + client.bondedDevices(knownAddresses))
            .map(::normalize)
            .filter { it.profile != BikeLockProfile.UNSUPPORTED }
            .distinctBy { it.address.uppercase() }
    }

    fun isSavedLock(address: String): Boolean {
        return initialized && savedDevices().any { it.address.equals(address, ignoreCase = true) }
    }

    /** Converts a system-picker result into a supported lock without initiating a connection. */
    fun supportedSystemDevice(device: BluetoothDevice, assumeBikeLock: Boolean = false): BikeLockDevice? {
        if (!initialized) return null
        val address = runCatching { device.address }.getOrNull() ?: return null
        val name = runCatching { device.name ?: address }.getOrDefault(address)
        val saved = savedDevicesByAddress()[address.uppercase()]
        val detectedProfile = saved?.profile ?: BikeLockProtocol.profileFor(name, serviceMatched = false)
        val profile = if (detectedProfile == BikeLockProfile.UNSUPPORTED && assumeBikeLock) {
            BikeLockProfile.STATIC_THEN_DYNAMIC
        } else {
            detectedProfile
        }
        return profile.takeIf { it != BikeLockProfile.UNSUPPORTED }
            ?.let { BikeLockDevice(address = address, name = saved?.name ?: name, profile = it) }
    }

    fun connectSystemDevice(device: BikeLockDevice, persistLegacy: Boolean = false) {
        legacyPersistenceEnabled = persistLegacy
        connect(device, requireBond = true, persistLegacy = persistLegacy)
    }

    fun connectSavedLock(
        device: BikeLockSavedDevice,
        persistLegacy: Boolean = false,
        vehicleId: String? = null,
    ) {
        legacyPersistenceEnabled = persistLegacy
        connectStoredLock(
            device,
            markSelected = true,
            persistLegacy = persistLegacy,
            fastReconnect = true,
            vehicleId = vehicleId,
        )
    }

    private fun connectStoredLock(
        device: BikeLockSavedDevice,
        markSelected: Boolean,
        persistLegacy: Boolean = false,
        fastReconnect: Boolean = false,
        vehicleId: String? = null,
    ) {
        if (!initialized) return
        val selected = if (markSelected) {
            device.copy(lastSelectedAt = System.currentTimeMillis()).also { if (persistLegacy) store.save(it) }
            } else device
        // Keep the target in the in-memory session list before the first GATT
        // attempt. A fresh phone/account has no local saved device; without this
        // record a failed first attempt cannot schedule the normal reconnect.
        _state.value = _state.value.copy(
            savedDevices = if (persistLegacy) {
                store.load()
            } else {
                (_state.value.savedDevices + selected).distinctBy { it.address.uppercase() }
            }
        )
        val bluetoothDevice = runCatching {
            context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.getRemoteDevice(selected.address)
        }.getOrNull() ?: return
        val mode = sessionConnectionMode(selected.address)
        val bonded = isSystemBonded(selected.address)
        val systemConnected = mode == BikeLockConnectionMode.SYSTEM
        val existing = connectionLease
        val sameTarget = existing?.address.equals(selected.address, ignoreCase = true)
        val alreadyActive = _state.value.status in setOf(
            BikeLockStatus.Connecting,
            BikeLockStatus.Discovering,
            BikeLockStatus.Authenticating,
            BikeLockStatus.Ready,
        ) || _state.value.isReconnecting
        if (sameTarget && alreadyActive) return
        GtLog.i("BikeLockTarget", "connectSavedLock address=${selected.address} mode=$mode bonded=$bonded systemConnected=$systemConnected providerAvailable=${systemTransportProvider.isAvailable()}")
        connect(
            BikeLockDevice(selected.address, selected.name, selected.profile),
            // Bond only proves that the lock was authorized when it was added.
            // Daily use must not depend on that historical record: use the system
            // path only while Android currently owns a live connection, otherwise
            // establish an app GATT session and perform application authentication.
            requireBond = false,
            useSystemConnectionAuthentication = false,
            bluetoothDevice = bluetoothDevice,
            // A fresh phone/account has no successful session cache. Using the
            // fast reconnect timeout there cuts the first GATT attempt short and
            // makes a cross-device login look like an unsupported lock.
            fastConnect = fastReconnect && selected.lastSuccessfulConnectionAt > 0L,
            persistLegacy = persistLegacy,
            vehicleId = vehicleId,
        )
    }

    fun autoConnectLatest() {
        if (!initialized) return
        val adapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
        if (runCatching { adapter?.isEnabled == true }.getOrDefault(false).not()) return
        val current = _state.value
        if (current.isReady || current.status == BikeLockStatus.Connecting ||
            current.status == BikeLockStatus.Discovering || current.status == BikeLockStatus.Authenticating
        ) return
        if (connectionJob?.isActive == true || reconnectJob?.isActive == true) return
        startupAutoConnectAttempted = true
        savedDevices()
            .maxWithOrNull(
                compareBy<BikeLockSavedDevice> { it.lastSelectedAt }
                    .thenBy { it.lastSuccessfulConnectionAt }
            )
            ?.let { connectStoredLock(it, markSelected = false) }
    }

    fun onAppForeground() {
        if (!initialized) return
        val newlyImported = syncBondedLocksToGarage()
        startupAutoConnectAttempted = false
        if (!_state.value.isReady && newlyImported.isNotEmpty()) {
            connectStoredLock(newlyImported.last(), markSelected = true)
            return
        }
        autoConnectLatest()
    }

    fun removeSavedLock(device: BikeLockSavedDevice) {
        if (!initialized) return
        val active = _state.value.activeDevice?.address.equals(device.address, ignoreCase = true)
        if (active) {
            connectionGeneration += 1
            connectionJob?.cancel()
            connectionJob = null
            reconnectJob?.cancel()
            reconnectJob = null
            identityRefreshJob?.cancel()
            identityRefreshJob = null
            vehicleStateMonitorJob?.cancel()
            vehicleStateMonitorJob = null
            connectionWatchdogJob?.cancel()
            connectionWatchdogJob = null
            closeCurrentSession()
            connectionLease = null
            systemDisconnectJob?.cancel()
            systemDisconnectJob = null
        }
        if (legacyPersistenceEnabled) {
            store.remove(device.address)
        }
        _state.value = _state.value.copy(
            status = if (active) BikeLockStatus.Disconnected else _state.value.status,
            savedDevices = savedDevices().filterNot { it.address.equals(device.address, ignoreCase = true) },
            activeDevice = if (active) null else _state.value.activeDevice,
            error = null,
            isRefreshingIdentity = false,
            poweredOn = if (active) null else _state.value.poweredOn,
            doorsLocked = if (active) null else _state.value.doorsLocked,
            armed = if (active) null else _state.value.armed,
            tailgateOpen = if (active) null else _state.value.tailgateOpen,
            shakeLevel = if (active) null else _state.value.shakeLevel,
            autoSensingLevel = if (active) null else _state.value.autoSensingLevel,
            alarmEnabled = if (active) null else _state.value.alarmEnabled,
            autoLockEnabled = if (active) null else _state.value.autoLockEnabled,
            leavePowerOff = if (active) null else _state.value.leavePowerOff,
            vibrationScanEnabled = if (active) null else _state.value.vibrationScanEnabled,
            batteryVoltage = if (active) null else _state.value.batteryVoltage,
            tpmsPressure = if (active) null else _state.value.tpmsPressure,
            tpmsRaw = if (active) null else _state.value.tpmsRaw,
            hostSettingsLoaded = if (active) false else _state.value.hostSettingsLoaded,
            isRefreshingVehicleState = false,
            communicationLogs = if (active) emptyList() else _state.value.communicationLogs,
            tailgateCooldownRemaining = if (active) 0 else _state.value.tailgateCooldownRemaining,
            connectionMode = if (active) null else _state.value.connectionMode,
            connectionGeneration = connectionGeneration,
        )
    }

    fun sendCommand(
        command: Int,
        payload: ByteArray = byteArrayOf(),
        onResult: ((Boolean) -> Unit)? = null
    ) {
        if (!initialized) {
            onResult?.invoke(false)
            return
        }
        if (otaLease != null) {
            // OTA 独占期间禁止普通业务帧，避免与 DFU 抢 GATT。
            onResult?.invoke(false)
            return
        }
        val initial = _state.value
        val activeAddress = initial.activeDevice?.address ?: run {
            onResult?.invoke(false)
            return
        }
        if (!initial.isReady) {
            onResult?.invoke(false)
            return
        }
        if (command == 0x22 && initial.tailgateCooldownRemaining > 0) {
            onResult?.invoke(true)
            return
        }
        // User controls have priority over the background health query.
        vehicleStateMonitorJob?.cancel()
        vehicleStateMonitorJob = null
        scope.launch {
            var written = false
            var shouldAwaitAck = false
            var responseSequenceBeforeWrite = 0L
            commandMutex.withLock {
                try {
                    val current = _state.value
                    if (!current.isReady || current.activeDevice?.address?.equals(activeAddress, ignoreCase = true) != true) {
                        onResult?.invoke(false)
                        return@withLock
                    }
                    val frame = controlFrameForActiveVehicle(command, payload)
                    pendingStateFor(command, payload)?.let { pendingStateByCommand[command] = it }
                    responseSequenceBeforeWrite = vehicleResponseSequence
                    recordSentFrame(frame)
                    val sent = requestMutex.withLock { session?.write(frame) == true }
                    written = sent
                    if (sent) {
                        lastUserCommandAtElapsed = SystemClock.elapsedRealtime()
                    }
                    if (!sent) {
                        pendingStateByCommand.remove(command)
                        // A failed write does not prove that the GATT link is
                        // gone. The session also returns false when a previous
                        // write is still pending or the BCM does not implement
                        // the command. Only tear the connection down when the
                        // transport really reports a disconnect.
                        if (session?.isConnected != true) {
                            handleConnectionLost("车锁通信已中断（错误代码：COMMAND_WRITE_FAILED）")
                        }
                        onResult?.invoke(false)
                    } else if (onResult != null) {
                        shouldAwaitAck = true
                    }
                } finally {
                    if (!written || !shouldAwaitAck) {
                        val latest = _state.value
                        if (latest.isReady && latest.activeDevice?.address?.equals(activeAddress, ignoreCase = true) == true) {
                            startVehicleStateMonitor(activeAddress)
                        }
                    }
                }
            }
            if (shouldAwaitAck) {
                // 只有需要回执的调用才等待；并且等待放在命令队列锁之外。
                // 之前连“不需要回执”的按钮命令也会占着锁等满 2 秒，导致
                // 连点/连续操作全部排队，表现就是“操作延迟很高”。
                val deadline = SystemClock.elapsedRealtime() + COMMAND_RESPONSE_TIMEOUT_MS
                while (vehicleResponseSequence == responseSequenceBeforeWrite &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    delay(20L)
                }
                onResult?.invoke(vehicleResponseSequence != responseSequenceBeforeWrite)
                val latest = _state.value
                if (latest.isReady && latest.activeDevice?.address?.equals(activeAddress, ignoreCase = true) == true) {
                    startVehicleStateMonitor(activeAddress)
                }
            }
        }
    }

    fun refreshActiveDeviceIdentity() {
        if (!initialized || otaLease != null || _state.value.isRefreshingIdentity || !_state.value.isReady) return
        identityRefreshJob?.cancel()
        identityRefreshJob = null
        scope.launch {
            _state.value = _state.value.copy(isRefreshingIdentity = true, error = null)
            runCatching {
                check(refreshActiveDeviceIdentityInternal()) {
                    "设备代号查询没有收到车锁回执（错误代码：IDENTITY_QUERY_TIMEOUT）"
                }
            }.onFailure { error ->
                _state.value = _state.value.copy(
                    error = error.message ?: "设备代号查询失败（错误代码：IDENTITY_QUERY_FAILED）"
                )
            }
            _state.value = _state.value.copy(isRefreshingIdentity = false)
        }
    }

    fun refreshHostSettings() {
        if (!_state.value.isReady) return
        sendCommand(0x1F, byteArrayOf(0x01))
        sendCommand(0x14, byteArrayOf(0x01))
        sendCommand(0x72, byteArrayOf(0x01))
    }

    fun syncBleTpms(onResult: (Boolean) -> Unit) {
        val raw = _state.value.tpmsRaw
        if (!_state.value.isReady || raw == null || raw.isEmpty()) {
            onResult(false)
            return
        }
        val command = 0x71
        pendingSettingAcks[command] = onResult
        settingAckJobs.remove(command)?.cancel()
        settingAckJobs[command] = scope.launch {
            delay(6_000L)
            pendingSettingAcks.remove(command)?.invoke(false)
            settingAckJobs.remove(command)
        }
        sendCommand(command, raw)
    }

    fun sendSetting(settingId: String, command: Int, value: Int) {
        if (settingId == "reaction_dw") {
            if (value == 0) {
                sendCommand(0x36, byteArrayOf(0))
            } else {
                sendCommand(0x36, byteArrayOf(1))
                scope.launch {
                    delay(120L)
                    if (_state.value.isReady) {
                        val frame = controlFrameForActiveVehicle(command, byteArrayOf((value - 1).coerceIn(0, 255).toByte()))
                        recordSentFrame(frame)
                        requestMutex.withLock { session?.write(frame) }
                    }
                }
            }
            return
        }
        sendCommand(command, byteArrayOf(value.toByte()))
    }

    fun sendSettingWithAck(
        settingId: String,
        command: Int,
        value: Int,
        onResult: (Boolean) -> Unit,
    ) {
        val ready = _state.value.isReady
        GtLog.i(
            "BikeLockAck",
            "request setting=$settingId cmd=0x${Integer.toHexString(command)} value=$value ready=$ready"
        )
        if (!ready) {
            onResult(false)
            return
        }
        pendingSettingAcks[command] = onResult
        settingAckJobs.remove(command)?.cancel()
        settingAckJobs[command] = scope.launch {
            delay(6_000L)
            GtLog.w("BikeLockAck", "timeout cmd=0x${Integer.toHexString(command)}")
            pendingSettingAcks.remove(command)?.invoke(false)
            settingAckJobs.remove(command)
        }
        sendSetting(settingId, command, value)
    }

    internal fun hasPendingSettingAck(command: Int): Boolean = pendingSettingAcks.containsKey(command)

    internal fun resolveSettingAck(command: Int, success: Boolean) {
        settingAckJobs.remove(command)?.cancel()
        val pending = pendingSettingAcks.remove(command)
        GtLog.i(
            "BikeLockAck",
            "response cmd=0x${Integer.toHexString(command)} success=$success pending=${pending != null}"
        )
        pending?.invoke(success)
    }

    fun setBleModuleName(name: String, onResult: (Boolean) -> Unit) {
        if (!_state.value.isReady) {
            onResult(false)
            return
        }
        val command = 0x21
        pendingModuleAcks[command] = onResult
        moduleAckJobs.remove(command)?.cancel()
        moduleAckJobs[command] = scope.launch {
            delay(6_000L)
            pendingModuleAcks.remove(command)?.invoke(false)
            moduleAckJobs.remove(command)
        }
        val frame = BikeLockProtocol.broadcastNameFrame(name)
        scope.launch {
            val written = requestMutex.withLock { session?.write(frame) == true }
            if (written) {
                recordSentFrame(frame)
            } else {
                moduleAckJobs.remove(command)?.cancel()
                pendingModuleAcks.remove(command)?.invoke(false)
            }
        }
    }

    internal fun resolveModuleAck(command: Int, success: Boolean) {
        moduleAckJobs.remove(command)?.cancel()
        pendingModuleAcks.remove(command)?.invoke(success)
    }

    fun changePairingPassword(password: String) {
        sendAuthenticatedFrame(BikeLockProtocol.pairingPasswordFrame(password))
    }

    fun enterPairingMode() {
        sendAuthenticatedFrame(BikeLockProtocol.pairingModeFrame())
    }

    fun disconnect() {
        // 用户主动断开时一并废弃 OTA 租约（OTA 层会因写失败/断线自行结束）。
        otaLease = null
        connectionGeneration += 1
        connectionJob?.cancel()
        connectionJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectAttempt = 0
        identityRefreshJob?.cancel()
        identityRefreshJob = null
        vehicleStateMonitorJob?.cancel()
        vehicleStateMonitorJob = null
        connectionWatchdogJob?.cancel()
        connectionWatchdogJob = null
        closeCurrentSession()
        connectionLease = null
        systemDisconnectJob?.cancel()
        systemDisconnectJob = null
        _state.value = _state.value.copy(
            status = BikeLockStatus.Disconnected,
            isRefreshingIdentity = false,
            poweredOn = null,
            doorsLocked = null,
            armed = null,
            tailgateOpen = null,
            isRefreshingVehicleState = false,
            communicationLogs = emptyList(),
            tailgateCooldownRemaining = 0,
            isReconnecting = false,
            reconnectAttempt = 0,
            connectionMode = null,
            connectionGeneration = connectionGeneration
        )
    }

    /**
     * 为车锁 BLE 模组 OTA 申请独占租约。
     *
     * 返回当前已认证的 GATT 会话（不新建连接）；不满足条件（未就绪/地址不符/已有租约）返回 null。
     * 调用方（OtaCoordinator）必须配对调用 [endOtaLease]。
     */
    fun beginOtaLease(address: String): BikeLockGattClient.Session? {
        if (!initialized || otaLease != null) return null
        val current = _state.value
        if (!current.isReady) return null
        if (current.activeDevice?.address?.equals(address, ignoreCase = true) != true) return null
        val activeSession = session ?: return null
        otaLease = OtaLease(address = address, generation = connectionGeneration)
        vehicleStateMonitorJob?.cancel()
        vehicleStateMonitorJob = null
        connectionWatchdogJob?.cancel()
        connectionWatchdogJob = null
        identityRefreshJob?.cancel()
        identityRefreshJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        GtLog.i(OTA_TAG, "OTA lease acquired address=$address generation=$connectionGeneration")
        return activeSession
    }

    /**
     * 释放 OTA 租约。
     *
     * @param reconnect 是否恢复连接/轮询
     * @param expectDeviceReboot true = 0x07 激活成功后的预期复位：延迟 [OTA_REBOOT_RECONNECT_DELAY_MS]
     *        再主动重连，避免现有 300ms 重连循环撞在设备还没起来时产生 GATT 133 风暴。
     */
    fun endOtaLease(reconnect: Boolean = true, expectDeviceReboot: Boolean = false) {
        val lease = otaLease ?: return
        otaLease = null
        GtLog.i(
            OTA_TAG,
            "OTA lease released address=${lease.address} reconnect=$reconnect reboot=$expectDeviceReboot",
        )
        if (!reconnect) return
        if (expectDeviceReboot) {
            scope.launch {
                delay(OTA_REBOOT_RECONNECT_DELAY_MS)
                val latest = _state.value.activeDevice ?: return@launch
                connectStoredLock(latest, markSelected = false)
            }
        } else if (session?.isConnected == true) {
            startVehicleStateMonitor(lease.address)
        } else {
            _state.value.activeDevice?.let(::scheduleReconnect)
        }
    }

    /** OTA 已发 0x07：把后续断线标记为预期（由 OtaCoordinator 在激活前调用）。 */
    internal fun markOtaExpectDeviceReboot() {
        otaLease?.expectDeviceReboot = true
    }

    private fun sendAuthenticatedFrame(frame: ByteArray) {
        if (!initialized || otaLease != null) return
        scope.launch {
            if (!_state.value.isReady) return@launch
            if (requestMutex.withLock { session?.write(frame) != true }) {
                if (session?.isConnected != true) {
                    handleConnectionLost("车锁通信已中断（错误代码：COMMAND_WRITE_FAILED）")
                }
            }
        }
    }

}

/** Pure policy so connection ownership cannot oscillate between transports. */
internal object BikeLockConnectionModePolicy {
    fun initialMode(
        systemTransportAvailable: Boolean,
        systemTransportConnected: Boolean,
    ): BikeLockConnectionMode = if (systemTransportAvailable && systemTransportConnected) {
        BikeLockConnectionMode.SYSTEM
    } else {
        BikeLockConnectionMode.APP_DIRECT
    }

    fun modeAfterConfirmedDisconnect(): BikeLockConnectionMode = BikeLockConnectionMode.APP_DIRECT

    fun systemDisconnectConfirmed(
        firstMissingAtElapsedMillis: Long?,
        nowElapsedMillis: Long,
        graceMillis: Long,
    ): Boolean = firstMissingAtElapsedMillis != null &&
        nowElapsedMillis - firstMissingAtElapsedMillis >= graceMillis
}

private const val IDENTITY_TAG = "BikeLockTarget"

/** OTA 日志标签（车锁 BLE 模组固件升级）。 */
internal const val OTA_TAG = "BikeLockOta"

/** 0x07 激活后设备约 1s 复位；给足复位时间再重连，避免 GATT 133 循环。 */
private const val OTA_REBOOT_RECONNECT_DELAY_MS = 5_000L

internal fun BikeLockCoordinator.scheduleIdentityRefresh(address: String, persistLegacy: Boolean = legacyPersistenceEnabled) {
    identityRefreshJob?.cancel()
    identityRefreshJob = scope.launch {
        identityRetryDelaysMs.forEach { delayMillis ->
            delay(delayMillis)
            val active = _state.value.activeDevice
            if (!_state.value.isReady || active?.address?.equals(address, ignoreCase = true) != true) return@launch
            if (active.hasConfirmedIdentity()) return@launch

            _state.value = _state.value.copy(isRefreshingIdentity = true, error = null)
            val refreshed = refreshActiveDeviceIdentityInternal(persistLegacy)
            _state.value = _state.value.copy(isRefreshingIdentity = false)
            if (refreshed) return@launch
        }
    }
}

internal suspend fun BikeLockCoordinator.ensureBonded(device: BluetoothDevice): Boolean {
    if (device.bondState == BluetoothDevice.BOND_BONDED) return true
    return suspendCancellableCoroutine { continuation ->
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                val changed = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                if (changed?.address != device.address) return
                val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                if (state == BluetoothDevice.BOND_BONDED || state == BluetoothDevice.BOND_NONE) {
                    runCatching { context.unregisterReceiver(this) }
                    if (continuation.isActive) continuation.resume(state == BluetoothDevice.BOND_BONDED)
                }
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            if (!device.createBond()) {
                context.unregisterReceiver(receiver)
                continuation.resume(false)
            }
        }.onFailure {
            runCatching { context.unregisterReceiver(receiver) }
            continuation.resume(false)
        }
        continuation.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
    }
}

internal fun BikeLockCoordinator.savedDevices(): List<BikeLockSavedDevice> {
    return if (legacyPersistenceEnabled) store.load() else _state.value.savedDevices
}

internal fun BikeLockCoordinator.savedDevicesByAddress(): Map<String, BikeLockSavedDevice> {
    return savedDevices().associateBy { it.address.uppercase() }
}

internal fun BikeLockCoordinator.isSystemBonded(address: String): Boolean {
    return runCatching {
        context.getSystemService(android.bluetooth.BluetoothManager::class.java)
            ?.adapter
            ?.getRemoteDevice(address)
            ?.bondState == BluetoothDevice.BOND_BONDED
    }.getOrDefault(false)
}

internal const val HID_HOST_PROFILE = 4

/**
 * "System already connected" must reflect what the user sees in Android's
 * Bluetooth settings. A bonded lock exposes HID over GATT (Hogp) alongside the
 * vendor GATT service, so checking only BluetoothProfile.GATT reports false
 * even while the system shows the lock as connected. Check the profiles that
 * represent a live system link for this device type.
 */
internal fun BikeLockCoordinator.isSystemConnected(address: String): Boolean {
    val manager = context.getSystemService(android.bluetooth.BluetoothManager::class.java)
        ?: return false
    val adapter = manager.adapter
    val gattConnected = runCatching {
        manager.getConnectedDevices(android.bluetooth.BluetoothProfile.GATT).any {
            it.address.equals(address, ignoreCase = true)
        }
    }.getOrDefault(false)
    // HID-over-GATT (Hogp) is the "system shows connected" state on many
    // phones. Some OEMs hide the profile list from third-party apps, so also
    // consult the per-profile connection state.
    val hidConnected = runCatching {
        manager.getConnectedDevices(HID_HOST_PROFILE).any {
            it.address.equals(address, ignoreCase = true)
        }
    }.getOrDefault(false)
    val hidState = runCatching {
        adapter?.getProfileConnectionState(HID_HOST_PROFILE)
    }.getOrNull()
    // HID_HOST is not visible through getConnectedDevices() on some OEM ROMs,
    // so ask the device directly. This is a per-device answer, unlike the global
    // profile state which could belong to another HID device.
    val deviceConnected = runCatching {
        val device = adapter?.getRemoteDevice(address) ?: return@runCatching false
        val method = device.javaClass.getMethod("isConnected")
        method.invoke(device) as? Boolean ?: false
    }.getOrDefault(false)
    val connected = gattConnected || hidConnected || deviceConnected
    GtLog.i(
        "BikeLockTarget",
        "system connection probe address=$address gatt=$gattConnected hid=$hidConnected " +
            "deviceConnected=$deviceConnected hidState=$hidState connected=$connected"
    )
    return connected
}

/**
 * One-time per app launch, cached per lock address. A = system bonded must be
 * true; B = Android actually reports a live GATT connection. Only then use the
 * system path. The decision is never recomputed for the rest of the process.
 */
internal fun BikeLockCoordinator.sessionConnectionMode(address: String): BikeLockConnectionMode {
    val key = address.trim().uppercase()
    sessionConnectionModes[key]?.let { return it }
    val bonded = isSystemBonded(address)
    val systemConnected = bonded && isSystemConnected(address)
    val mode = if (bonded && systemConnected) {
        BikeLockConnectionMode.SYSTEM
    } else {
        BikeLockConnectionMode.APP_DIRECT
    }
    sessionConnectionModes[key] = mode
    GtLog.i(
        "BikeLockTarget",
        "session mode decided address=$address bonded=$bonded systemConnected=$systemConnected mode=$mode"
    )
    return mode
}

internal fun BikeLockCoordinator.controlFrameForActiveVehicle(command: Int, payload: ByteArray): ByteArray {
    val brand = _state.value.activeDevice?.vehicleBrand?.trim()?.uppercase()
    return if (brand == "BN" || brand == "WS") {
        BikeLockProtocol.shortControlFrame(command, payload)
    } else {
        BikeLockProtocol.controlFrame(command, payload)
    }
}

internal fun BikeLockCoordinator.normalize(device: BikeLockDevice): BikeLockDevice {
    val stored = savedDevicesByAddress()[device.address.uppercase()]
    return if (stored == null) device else device.copy(name = stored.name, profile = stored.profile)
}

internal suspend fun BikeLockCoordinator.connectGattFast(
    device: BluetoothDevice,
    reconnecting: Boolean = false
): BikeLockGattClient.Session {
    var lastError: Throwable? = null
    val maxAttempts = if (reconnecting) 2 else 2
    // Android can take noticeably longer than 4 s to finish service discovery
    // and descriptor writes while the app is rendering or another BLE device is
    // being connected. The old 4 s upper bound aborted healthy sessions in the
    // middle of setup and produced a disconnect/reconnect loop every few
    // seconds. Keep a generous upper bound; a nearby lock still returns as soon
    // as the notification channel is ready.
    val timeoutMillis = 20_000L
    repeat(maxAttempts) { attempt ->
        try {
            return client.connect(device, timeoutMillis)
        } catch (error: Throwable) {
            lastError = error
            val code = (error as? BikeLockGattException)?.errorCode
            val transient = code in setOf("GATT_133", "GATT_8", "GATT_19", "GATT_22")
            if (!transient || attempt == maxAttempts - 1) throw error
            delay(250L)
        }
    }
    throw lastError ?: BikeLockGattException("GATT_CONNECT_FAILED", "无法建立车锁蓝牙连接")
}

private const val RECONNECT_TAG = "BikeLockTarget"

internal fun BikeLockCoordinator.handleConnectionLost(message: String) {
    val ota = otaLease
    if (ota != null) {
        val expected = ota.expectDeviceReboot
        GtLog.i(
            OTA_TAG,
            "connection lost during OTA lease address=${ota.address} expectedReboot=$expected reason=$message",
        )
        connectionGeneration += 1
        connectionJob?.cancel()
        connectionJob = null
        identityRefreshJob?.cancel()
        identityRefreshJob = null
        vehicleStateMonitorJob?.cancel()
        vehicleStateMonitorJob = null
        connectionWatchdogJob?.cancel()
        connectionWatchdogJob = null
        closeCurrentSession()
        connectionLease = null
        consecutiveHealthFailures = 0
        _state.value = _state.value.copy(
            status = BikeLockStatus.Disconnected,
            isRefreshingIdentity = false,
            isRefreshingVehicleState = false,
            isReconnecting = false,
            error = if (expected) null else "升级中断：车锁蓝牙连接已断开",
            connectionGeneration = connectionGeneration,
        )
        // 不调用 scheduleReconnect：重连时机由 OtaCoordinator.endOtaLease 决定。
        return
    }
    val lease = connectionLease
    GtLog.w(
        "BikeLockTarget",
        "connection lost address=${lease?.address} mode=${lease?.mode} generation=${lease?.generation} reason=$message"
    )
    switchToAppDirect(message)
    val active = _state.value.activeDevice
    if (_state.value.status == BikeLockStatus.Disconnected && session == null) return
    connectionGeneration += 1
    connectionJob?.cancel()
    connectionJob = null
    identityRefreshJob?.cancel()
    identityRefreshJob = null
    vehicleStateMonitorJob?.cancel()
    vehicleStateMonitorJob = null
    connectionWatchdogJob?.cancel()
    connectionWatchdogJob = null
    closeCurrentSession()
    consecutiveHealthFailures = 0
    _state.value = _state.value.copy(
        status = BikeLockStatus.Disconnected,
        error = "已断开，重连中",
        isRefreshingIdentity = false,
        poweredOn = null,
        doorsLocked = null,
        armed = null,
        tailgateOpen = null,
        isRefreshingVehicleState = false,
        isReconnecting = true,
        reconnectAttempt = reconnectAttempt + 1
    )
    active?.let(::scheduleReconnect)
}

internal fun BikeLockCoordinator.switchToAppDirect(reason: String) {
    // The system/app-direct choice is fixed for the whole app session. A
    // disconnect may be transient (the lock comes back into range), so keep the
    // original mode instead of silently switching transports mid-session.
    val current = connectionLease
    if (current?.mode == BikeLockConnectionMode.SYSTEM) {
        GtLog.w(
            "BikeLockTarget",
            "keeping session SYSTEM mode after disconnect address=${current.address} generation=${current.generation} reason=$reason"
        )
    }
    systemDisconnectJob?.cancel()
    systemDisconnectJob = null
}

internal fun BikeLockCoordinator.scheduleReconnect(device: BikeLockSavedDevice) {
    if (!initialized || otaLease != null || reconnectJob?.isActive == true) return
    val adapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
    if (runCatching { adapter?.isEnabled == true }.getOrDefault(false).not()) return
    reconnectJob = scope.launch {
        var firstAttempt = true
        while (isActive && !_state.value.isReady) {
            // Let the previous GATT close settle before creating another one.
            // Without this gap some Android stacks enter a permanent GATT 133 loop.
            // Keep retrying aggressively while the selected vehicle stays
            // active; the user expects the lock to come back as soon as it is
            // in range again.
            if (!firstAttempt) delay(RECONNECT_INTERVAL_MS)
            firstAttempt = false
            if (!isActive || _state.value.isReady) break
            _state.value = _state.value.copy(
                status = BikeLockStatus.Disconnected,
                error = "已断开，重连中",
                isReconnecting = true,
                reconnectAttempt = reconnectAttempt + 1
            )
            reconnectAttempt += 1
            val latest = savedDevices().firstOrNull { it.address.equals(device.address, ignoreCase = true) }
                ?: break
            val activeAdapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)
                ?.adapter ?: continue
            if (runCatching { activeAdapter.isEnabled }.getOrDefault(false).not()) continue
            val target = runCatching { activeAdapter.getRemoteDevice(latest.address) }.getOrNull() ?: continue
            connect(
                device = BikeLockDevice(latest.address, latest.name, latest.profile),
                // A reconnect follows a lost system/app connection, so it must
                // be able to recover through the application-authenticated path.
                requireBond = false,
                useSystemConnectionAuthentication = false,
                bluetoothDevice = target,
                fromReconnect = true
            )
            connectionJob?.join()
        }
        reconnectJob = null
    }
}

internal fun BikeLockCoordinator.closeCurrentSession() {
    session?.onDisconnected = null
    session?.onNotification = null
    session?.close()
    session = null
}

internal fun BikeLockCoordinator.readableConnectionError(error: Throwable): String {
    val message = error.message?.takeIf { it.isNotBlank() }
    if (message?.contains("错误代码：") == true) return message
    return when (error) {
        is SecurityException -> "缺少附近设备权限，无法连接车锁（错误代码：BLUETOOTH_PERMISSION_DENIED）"
        else -> "车锁连接没有完成${message?.let { "：$it" }.orEmpty()}（错误代码：CONNECTION_FAILED）"
    }
}



/**
 * Process-local device cache used by the GATT state machine.
 *
 * Legacy preferences are read once as migration input. Mutations deliberately
 * stay in memory; authoritative module details belong to Room/cloud through
 * the binding adapters.
 */
internal class BikeLockSessionDeviceCache(context: Context) {
    private val devices = LegacyBikeLockReader(context.applicationContext)
        .read()
        .toMutableList()

    @Synchronized
    fun load(): List<BikeLockSavedDevice> = devices.toList()

    @Synchronized
    fun save(device: BikeLockSavedDevice) {
        val index = devices.indexOfFirst { it.address.equals(device.address, ignoreCase = true) }
        if (index >= 0) devices[index] = device else devices += device
    }

    @Synchronized
    fun remove(address: String) {
        devices.removeAll { it.address.equals(address, ignoreCase = true) }
    }
}

enum class BikeLockStatus {
    Idle,
    Scanning,
    Connecting,
    Discovering,
    Authenticating,
    Ready,
    Failed,
    Disconnected
}

enum class BikeLockConnectionMode { SYSTEM, APP_DIRECT }

data class BikeLockConnectionLease(
    val vehicleId: String?,
    val address: String,
    val mode: BikeLockConnectionMode,
    val generation: Long,
)

/**
 * Android's public API can report a connected GATT device but cannot expose
 * another process' BluetoothGatt for protocol I/O. Keep this provider as the
 * explicit extension point for a vendor/system transport; the default is
 * deliberately unavailable so we never open a competing GATT by assumption.
 */
interface SystemBikeLockTransportProvider {
    fun isAvailable(): Boolean = false
    fun isConnected(address: String): Boolean
}

data class BikeLockUiState(
    val status: BikeLockStatus = BikeLockStatus.Idle,
    val devices: List<BikeLockDevice> = emptyList(),
    val savedDevices: List<BikeLockSavedDevice> = emptyList(),
    val activeDevice: BikeLockSavedDevice? = null,
    val error: String? = null,
    val isRefreshingIdentity: Boolean = false,
    val poweredOn: Boolean? = null,
    val doorsLocked: Boolean? = null,
    val armed: Boolean? = null,
    val tailgateOpen: Boolean? = null,
    val shakeLevel: Int? = null,
    val autoSensingLevel: Int? = null,
    val alarmEnabled: Boolean? = null,
    val autoLockEnabled: Boolean? = null,
    val leavePowerOff: Boolean? = null,
    val vibrationScanEnabled: Boolean? = null,
    val batteryVoltage: Double? = null,
    val tpmsPressure: Int? = null,
    val tpmsRaw: ByteArray? = null,
    val hostSettingsLoaded: Boolean = false,
    val isRefreshingVehicleState: Boolean = false,
    val communicationLogs: List<String> = emptyList(),
    val tailgateCooldownRemaining: Int = 0,
    val isReconnecting: Boolean = false,
    val reconnectAttempt: Int = 0,
    val connectionMode: BikeLockConnectionMode? = null,
    val connectionGeneration: Long = 0L
) {
    val isReady: Boolean get() = status == BikeLockStatus.Ready && activeDevice != null
}

data class BikeLockSystemDetection(
    val connected: BikeLockDevice? = null,
    val bonded: BikeLockDevice? = null
)



internal fun ByteArray.toHexLog(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xff) }

internal fun sentCommand(frame: ByteArray): Int? = when {
    frame.size < 3 -> null
    frame[1].toInt() and 0xff == 0 -> frame[2].toInt() and 0xff
    else -> frame[1].toInt() and 0xff
}

internal fun disconnectReason(code: String): String = when (code) {
    "GATT_8" -> "车辆已离开蓝牙范围或连接超时（错误代码：GATT_8）"
    "GATT_19" -> "车锁主动结束了蓝牙连接（错误代码：GATT_19）"
    "GATT_22" -> "本次蓝牙连接被系统终止（错误代码：GATT_22）"
    "GATT_133" -> "Android 蓝牙通信状态异常，正在重新连接（错误代码：GATT_133）"
    else -> "车锁蓝牙连接已断开（错误代码：$code）"
}

internal fun BikeLockSavedDevice.hasConfirmedIdentity(): Boolean =
    !vehicleModelCode.isNullOrBlank() && !vehicleBrand.isNullOrBlank() &&
        vehicleVersion != null && vehicleHostsUpVersion != null

data class BikeLockControlDefinition(
    val id: String,
    val name: String,
    val text: String,
    val command: Int,
    val value: Int,
    val special: Boolean = false
)

data class BikeLockSettingDefinition(
    val id: String,
    val name: String,
    val options: List<String>,
    val command: Int?
)

data class BikeLockVehicleTemplate(
    val brand: String,
    val version: Int,
    val hostsUpVersion: Int,
    val imageAsset: String?,
    val pageKey: String?,
    val voltage: Boolean,
    val generalControls: List<BikeLockControlDefinition>,
    val specialControls: List<BikeLockControlDefinition>,
    val settings: List<BikeLockSettingDefinition>
) {
    val isFullFunction: Boolean get() = pageKey == null
}

object BikeLockVehicleCatalog {
    private const val ASSET_PATH = "bikelock/devBrandsTemp.json"
    private var initialized = false
    private var fullFunctionTemplate = defaultFullFunctionTemplate()
    private val templates = mutableListOf<BikeLockVehicleTemplate>()

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        runCatching {
            context.assets.open(ASSET_PATH).bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val json = JSONObject(line)
                    if (json.optString("_id") == "devTemp") {
                        fullFunctionTemplate = parseFullFunction(json)
                    } else {
                        parseTemplate(json)?.let(templates::add)
                    }
                }
            }
        }
    }

    fun resolve(brand: String?, version: Int?, hostsUpVersion: Int?): BikeLockVehicleTemplate {
        val match = templates.firstOrNull {
            it.brand.equals(brand.orEmpty(), ignoreCase = true) &&
                it.version == version &&
                it.hostsUpVersion == hostsUpVersion
        }
        return match ?: fullFunctionTemplate
    }

    fun fullFunction(): BikeLockVehicleTemplate = fullFunctionTemplate

    private fun parseFullFunction(json: JSONObject): BikeLockVehicleTemplate {
        return BikeLockVehicleTemplate(
            brand = "full",
            version = 0,
            hostsUpVersion = 0,
            imageAsset = "test_car",
            pageKey = null,
            voltage = true,
            generalControls = parseControls(json.optJSONArray("generalControlList"), special = false),
            specialControls = parseControls(json.optJSONArray("carCtrMessageList"), special = true),
            settings = parseSettings(json.optJSONArray("carSetMessageList"))
        )
    }

    private fun parseTemplate(json: JSONObject): BikeLockVehicleTemplate? {
        val brands = json.optJSONObject("brands") ?: return null
        val brand = brands.optString("name").trim()
        if (brand.isEmpty()) return null
        val pageUrl = json.optString("pageUrl").trim()
        val pageKey = pageUrl.substringAfter("/pages/carInfo_ot/", "")
            .substringBefore('/')
            .takeIf { it.isNotBlank() }
        return BikeLockVehicleTemplate(
            brand = brand,
            version = brands.optDouble("version", 0.0).toInt(),
            hostsUpVersion = brands.optDouble("hostsUpVer", 0.0).toInt(),
            imageAsset = json.optString("local_image").substringAfterLast('/').substringBeforeLast('.')
                .lowercase().takeIf { it.isNotBlank() },
            pageKey = pageKey,
            voltage = json.optBoolean("voltage", false),
            generalControls = parseControls(
                json.optJSONArray("generalCtr"),
                special = false,
                fallback = fullFunctionTemplate.generalControls
            ),
            specialControls = parseControls(
                json.optJSONArray("carCtrMessage"),
                special = true,
                fallback = fullFunctionTemplate.specialControls
            ),
            settings = parseSettings(
                json.optJSONArray("carSetMessage"),
                fallback = fullFunctionTemplate.settings
            )
        )
    }

    private fun parseControls(
        array: JSONArray?,
        special: Boolean,
        fallback: List<BikeLockControlDefinition> = emptyList()
    ): List<BikeLockControlDefinition> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").ifBlank { "command_$index" }
                val name = item.optString("name").ifBlank { id }
                val fallbackControl = fallback.firstOrNull { it.id == id }
                val command = item.numberValue("commVal") ?: fallbackControl?.command ?: continue
                val value = item.numberValue("ctrVal") ?: fallbackControl?.value ?: continue
                add(
                    BikeLockControlDefinition(
                        id = id,
                        name = name,
                        text = item.optString("text").ifBlank { name },
                        command = command,
                        value = value,
                        special = special
                    )
                )
            }
        }
    }

    private fun parseSettings(
        array: JSONArray?,
        fallback: List<BikeLockSettingDefinition> = emptyList()
    ): List<BikeLockSettingDefinition> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val options = item.optJSONArray("array")?.let { values ->
                    List(values.length()) { values.optString(it) }
                }.orEmpty()
                val id = item.optString("id").ifBlank { "setting_$index" }
                val fallbackSetting = fallback.firstOrNull { it.id == id }
                add(
                    BikeLockSettingDefinition(
                        id = id,
                        name = item.optString("name").ifBlank { "车辆设置" },
                        options = options,
                        command = item.numberValue("commVal") ?: fallbackSetting?.command
                    )
                )
            }
        }
    }

    private fun JSONObject.numberValue(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        return when (val value = opt(key)) {
            is Number -> value.toInt()
            is String -> value.toIntOrNull()
            else -> null
        }
    }

    private fun defaultFullFunctionTemplate() = BikeLockVehicleTemplate(
        brand = "full",
        version = 0,
        hostsUpVersion = 0,
        imageAsset = "test_car",
        pageKey = null,
        voltage = true,
        generalControls = listOf(
            BikeLockControlDefinition("blackoutOn", "开锁", "开锁", 0x21, 1),
            BikeLockControlDefinition("blackoutOff", "关锁", "关锁", 0x21, 0),
            BikeLockControlDefinition("powerOn", "上电", "上电", 0x24, 1),
            BikeLockControlDefinition("powerOff", "下电", "下电", 0x23, 1)
        ),
        specialControls = emptyList(),
        settings = emptyList()
    )
}
