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

internal object BikeLockCoordinator {
    private var initialized = false
    private lateinit var context: Context
    private lateinit var client: BikeLockGattClient
    private lateinit var store: BikeLockSessionDeviceCache
    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var scanJob: Job? = null
    private var identityRefreshJob: Job? = null
    private var vehicleStateMonitorJob: Job? = null
    private var connectionWatchdogJob: Job? = null
    private var connectionJob: Job? = null
    private var reconnectJob: Job? = null
    private var session: BikeLockGattClient.Session? = null
    private val requestMutex = Mutex()
    // Serialize the complete write -> reply window. A write-only lock still
    // lets a second command consume the first command's notification.
    private val commandMutex = Mutex()
    private val lastSentMeaningByCommand = mutableMapOf<Int, String>()
    private val pendingStateByCommand = mutableMapOf<Int, BikeLockVehicleState>()
    private var tailgateCooldownJob: Job? = null
    private var startupAutoConnectAttempted = false

    /**
     * Formal device adapters persist verified identities in Room/cloud. The
     * compatibility preference mirror is read-only during normal runtime.
     */
    @Volatile
    private var legacyPersistenceEnabled = false
    private var connectionGeneration = 0L
    private var connectionLease: BikeLockConnectionLease? = null
    private val systemTransportProvider: SystemBikeLockTransportProvider =
        object : SystemBikeLockTransportProvider {
            override fun isConnected(address: String): Boolean = client.connectedDevices(setOf(address))
                .any { it.address.equals(address, ignoreCase = true) }
        }
    private var systemDisconnectJob: Job? = null
    private var reconnectAttempt = 0
    private var lastHealthyResponseAt = 0L
    private var vehicleResponseSequence = 0L
    private var consecutiveHealthFailures = 0
    private val _state = MutableStateFlow(BikeLockUiState())
    val state: StateFlow<BikeLockUiState> = _state.asStateFlow()
    private val identityRetryDelaysMs = longArrayOf(1_500L, 3_000L, 6_000L, 12_000L, 20_000L)
    // Retry immediately. A GATT attempt includes connection, service discovery
    // and notification setup. The timeout is only an upper bound: nearby locks
    // complete immediately, while slow Android stacks are not aborted mid-setup.
    private const val RECONNECT_INTERVAL_MS = 300L
    private const val RECONNECT_GATT_TIMEOUT_MS = 1_700L
    private const val HEALTH_RESPONSE_TIMEOUT_MS = 800L
    private const val HEALTH_DISCONNECT_TIMEOUT_MS = 4_000L
    private const val VEHICLE_STATE_POLL_INTERVAL_MS = 2_000L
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
                    _state.value = _state.value.copy(devices = (_state.value.devices + device).distinctBy { it.address })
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
        _state.value = _state.value.copy(savedDevices = if (persistLegacy) store.load() else _state.value.savedDevices)
        val bluetoothDevice = runCatching {
            context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.getRemoteDevice(selected.address)
        }.getOrNull() ?: return
        val systemConnected = systemTransportProvider.isAvailable() &&
            systemTransportProvider.isConnected(selected.address)
        val mode = BikeLockConnectionModePolicy.initialMode(
            systemTransportAvailable = systemTransportProvider.isAvailable(),
            systemTransportConnected = systemConnected,
        )
        val existing = connectionLease
        val sameTarget = existing?.address.equals(selected.address, ignoreCase = true)
        val alreadyActive = _state.value.status in setOf(
            BikeLockStatus.Connecting,
            BikeLockStatus.Discovering,
            BikeLockStatus.Authenticating,
            BikeLockStatus.Ready,
        ) || _state.value.isReconnecting
        if (sameTarget && alreadyActive) return
        GtLog.i("BikeLockTarget", "connectSavedLock address=${selected.address} mode=$mode systemConnected=$systemConnected providerAvailable=${systemTransportProvider.isAvailable()}")
        connect(
            BikeLockDevice(selected.address, selected.name, selected.profile),
            // Bond only proves that the lock was authorized when it was added.
            // Daily use must not depend on that historical record: use the system
            // path only while Android currently owns a live connection, otherwise
            // establish an app GATT session and perform application authentication.
            requireBond = false,
            useSystemConnectionAuthentication = false,
            bluetoothDevice = bluetoothDevice,
            fastConnect = fastReconnect,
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
            commandMutex.withLock {
                try {
                    val current = _state.value
                    if (!current.isReady || current.activeDevice?.address?.equals(activeAddress, ignoreCase = true) != true) {
                        onResult?.invoke(false)
                        return@withLock
                    }
                    val frame = controlFrameForActiveVehicle(command, payload)
                    pendingStateFor(command, payload)?.let { pendingStateByCommand[command] = it }
                    val responseSequenceBeforeWrite = vehicleResponseSequence
                    recordSentFrame(frame)
                    val sent = requestMutex.withLock { session?.write(frame) == true }
                    if (!sent) {
                        pendingStateByCommand.remove(command)
                        handleConnectionLost("车锁通信已中断（错误代码：COMMAND_WRITE_FAILED）")
                        onResult?.invoke(false)
                    } else {
                        val deadline = SystemClock.elapsedRealtime() + COMMAND_RESPONSE_TIMEOUT_MS
                        while (vehicleResponseSequence == responseSequenceBeforeWrite &&
                            SystemClock.elapsedRealtime() < deadline
                        ) {
                            delay(20L)
                        }
                        onResult?.invoke(vehicleResponseSequence != responseSequenceBeforeWrite)
                    }
                } finally {
                    val latest = _state.value
                    if (latest.isReady && latest.activeDevice?.address?.equals(activeAddress, ignoreCase = true) == true) {
                        startVehicleStateMonitor(activeAddress)
                    }
                }
            }
        }
    }

    fun refreshActiveDeviceIdentity() {
        if (!initialized || _state.value.isRefreshingIdentity || !_state.value.isReady) return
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

    fun changePairingPassword(password: String) {
        sendAuthenticatedFrame(BikeLockProtocol.pairingPasswordFrame(password))
    }

    fun enterPairingMode() {
        sendAuthenticatedFrame(BikeLockProtocol.pairingModeFrame())
    }

    fun disconnect() {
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

    private fun sendAuthenticatedFrame(frame: ByteArray) {
        if (!initialized) return
        scope.launch {
            if (!_state.value.isReady) return@launch
            if (requestMutex.withLock { session?.write(frame) != true }) {
                handleConnectionLost("车锁通信已中断（错误代码：COMMAND_WRITE_FAILED）")
            }
        }
    }

    private fun connect(
        device: BikeLockDevice,
        requireBond: Boolean,
        useSystemConnectionAuthentication: Boolean = requireBond,
        bluetoothDevice: BluetoothDevice? = null,
        fromReconnect: Boolean = false,
        fastConnect: Boolean = fromReconnect,
        persistLegacy: Boolean = legacyPersistenceEnabled,
        vehicleId: String? = null,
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
        val mode = if (fromReconnect) {
            BikeLockConnectionModePolicy.modeAfterConfirmedDisconnect()
        } else {
            BikeLockConnectionModePolicy.initialMode(
                systemTransportAvailable = useSystemConnectionAuthentication && systemTransportProvider.isAvailable(),
                systemTransportConnected = useSystemConnectionAuthentication,
            )
        }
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
                val frames = BikeLockProtocol.authenticationFrames(
                    profile = device.profile,
                    systemBonded = useSystemConnectionAuthentication
                )
                frames.forEachIndexed { index, frame ->
                    if (!connected.write(frame)) {
                        throw BikeLockGattException("AUTH_WRITE_FAILED", "车锁认证数据发送失败")
                    }
                    if (index < frames.lastIndex) delay(180L)
                }

                val cached = savedDevices().firstOrNull { it.address.equals(device.address, ignoreCase = true) }
                val template = BikeLockVehicleCatalog.resolve(
                    brand = cached?.vehicleBrand,
                    version = cached?.vehicleVersion,
                    hostsUpVersion = cached?.vehicleHostsUpVersion
                )
                val provisional = BikeLockSavedDevice(
                    address = device.address,
                    name = device.name,
                    profile = device.profile,
                    systemBonded = runCatching {
                        target.bondState == BluetoothDevice.BOND_BONDED
                    }.getOrDefault(false),
                    vehicleModelCode = cached?.vehicleModelCode,
                    vehicleBrand = cached?.vehicleBrand,
                    vehicleVersion = cached?.vehicleVersion,
                    vehicleHostsUpVersion = cached?.vehicleHostsUpVersion,
                    vehiclePageKey = cached?.vehiclePageKey ?: template.pageKey,
                    vehicleImageAsset = cached?.vehicleImageAsset ?: template.imageAsset,
                    identityConfirmedAt = cached?.identityConfirmedAt ?: 0L,
                    lastSuccessfulConnectionAt = cached?.lastSuccessfulConnectionAt ?: 0L,
                    lastSelectedAt = cached?.lastSelectedAt ?: 0L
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
                val healthy = refreshVehicleStateInternal(trackConnectionHealth = false) || run {
                    delay(120L)
                    refreshVehicleStateInternal(trackConnectionHealth = false)
                }
                if (!healthy) {
                    throw BikeLockGattException("PROTOCOL_NO_RESPONSE", "车锁已建立蓝牙连接，但没有回复状态查询")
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
                startVehicleStateMonitor(saved.address)
                if (!saved.hasConfirmedIdentity()) scheduleIdentityRefresh(device.address, persistLegacy)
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
                    isReconnecting = true,
                    reconnectAttempt = reconnectAttempt + 1
                )
                savedDevices().firstOrNull { it.address.equals(device.address, ignoreCase = true) }
                    ?.let(::scheduleReconnect)
            }
        }
    }

    private suspend fun readDeviceIdentityWithRetries(
        connected: BikeLockGattClient.Session
    ): BikeLockDeviceIdentity? = requestMutex.withLock {
        repeat(2) { attempt ->
            val query = BikeLockProtocol.deviceInfoQueryFrame()
            recordSentFrame(query)
            check(connected.write(query)) { "车型查询发送失败" }
            val deadline = System.currentTimeMillis() + HEALTH_RESPONSE_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline) {
                val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                val response = connected.receive(remaining) ?: break
                BikeLockProtocol.parseDeviceInfoResponse(response)?.let { return@withLock it }
            }
            if (attempt < 1) delay(120L)
        }
        null
    }

    private suspend fun refreshVehicleStateInternal(trackConnectionHealth: Boolean = true): Boolean {
        val connected = session ?: return false
        if (!connected.isConnected) {
            if (trackConnectionHealth) handleConnectionLost("车锁蓝牙连接已断开（错误代码：GATT_DISCONNECTED）")
            return false
        }
        val active = _state.value.activeDevice ?: return false
        val legacyProtocol = active.vehicleBrand?.trim()?.uppercase() in setOf("BN", "WS")
        _state.value = _state.value.copy(isRefreshingVehicleState = true)
        val state = requestMutex.withLock {
            val queries = if (legacyProtocol) {
                listOf(BikeLockProtocol.legacyHostStateQueryFrame())
            } else if (active.vehicleBrand?.trim()?.uppercase() == "DW") {
                // DW 实机优先回复 0x14；先发它可省去一次无效的 0x30 等待。
                listOf(BikeLockProtocol.hostStateQueryFrame(), BikeLockProtocol.vehicleStateQueryFrame())
            } else {
                listOf(BikeLockProtocol.vehicleStateQueryFrame(), BikeLockProtocol.hostStateQueryFrame())
            }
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
            val silentFor = SystemClock.elapsedRealtime() - lastHealthyResponseAt
            if (consecutiveHealthFailures >= 3 ||
                (consecutiveHealthFailures >= 2 && silentFor >= HEALTH_DISCONNECT_TIMEOUT_MS)
            ) {
                handleConnectionLost("车锁状态查询连续超时（错误代码：PROTOCOL_HEALTH_TIMEOUT）")
            }
        }
        return false
    }

    private fun startVehicleStateMonitor(address: String) {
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
                if (SystemClock.elapsedRealtime() - lastHealthyResponseAt >= HEALTH_DISCONNECT_TIMEOUT_MS) {
                    handleConnectionLost("车锁状态查询超过4秒没有回复（错误代码：PROTOCOL_HEALTH_TIMEOUT）")
                    return@launch
                }
            }
        }
    }

    private fun pendingStateFor(command: Int, payload: ByteArray): BikeLockVehicleState? {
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

    private fun recordSentFrame(frame: ByteArray) {
        val command = sentCommand(frame)
        val meaning = sentMeaning(frame, command)
        if (command != null) lastSentMeaningByCommand[command] = meaning
        val message = "TX  ${frame.toHexLog()}（$meaning）"
        GtLog.d("BikeLockWire", message)
        appendCommunicationLog(message)
    }

    private fun recordReceivedFrame(frame: ByteArray) {
        val command = frame.getOrNull(1)?.toInt()?.and(0xff)
        val meaning = command?.let(lastSentMeaningByCommand::get)?.let { "${it}回执" } ?: "设备返回"
        val message = "RX  ${frame.toHexLog()}（$meaning）"
        GtLog.d("BikeLockWire", message)
        appendCommunicationLog(message)
        applyRealtimeVehicleState(frame)
        applyCommandAcknowledgement(frame)
    }

    /**
     * Notifications are delivered independently of the request/response coroutine.
     * Apply state frames here so a physical action on the vehicle is reflected on the
     * next UI frame instead of waiting for the next polling request to consume it.
     */
    private fun applyRealtimeVehicleState(frame: ByteArray) {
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
            isRefreshingVehicleState = false
        )
    }

    private fun applyCommandAcknowledgement(frame: ByteArray) {
        if (frame.size != 5 || (frame[0].toInt() and 0xff) != 0x05 ||
            (frame[2].toInt() and 0xff) != 0x01 || (frame[4].toInt() and 0xff) != 0x0a) return
        val command = frame[1].toInt() and 0xff
        if ((frame[3].toInt() and 0xff) != 0x01) {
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

    private fun startTailgateCooldown() {
        tailgateCooldownJob?.cancel()
        tailgateCooldownJob = scope.launch {
            for (remaining in 3 downTo 1) {
                _state.value = _state.value.copy(tailgateCooldownRemaining = remaining)
                delay(1_000L)
            }
            _state.value = _state.value.copy(tailgateCooldownRemaining = 0)
        }
    }

    private fun ByteArray.toHexLog(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xff) }

    private fun appendCommunicationLog(message: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.getDefault()).format(java.util.Date())
        _state.value = _state.value.copy(
            communicationLogs = (_state.value.communicationLogs + "$time  $message").takeLast(40)
        )
    }

    private fun sentCommand(frame: ByteArray): Int? = when {
        frame.size < 3 -> null
        frame[1].toInt() and 0xff == 0 -> frame[2].toInt() and 0xff
        else -> frame[1].toInt() and 0xff
    }

    private fun sentMeaning(frame: ByteArray, command: Int?): String {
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

    private suspend fun refreshActiveDeviceIdentityInternal(persistLegacy: Boolean = legacyPersistenceEnabled): Boolean {
        val active = _state.value.activeDevice ?: return false
        val connected = session ?: return false
        val identity = runCatching { readDeviceIdentityWithRetries(connected) }.getOrNull() ?: return false
        val template = BikeLockVehicleCatalog.resolve(identity.brand, identity.version, identity.hostsUpVersion)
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

    private fun scheduleIdentityRefresh(address: String, persistLegacy: Boolean = legacyPersistenceEnabled) {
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

    private suspend fun ensureBonded(device: BluetoothDevice): Boolean {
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

    private fun savedDevices(): List<BikeLockSavedDevice> {
        return if (legacyPersistenceEnabled) store.load() else _state.value.savedDevices
    }

    private fun savedDevicesByAddress(): Map<String, BikeLockSavedDevice> {
        return savedDevices().associateBy { it.address.uppercase() }
    }

    private fun isSystemBonded(address: String): Boolean {
        return runCatching {
            context.getSystemService(android.bluetooth.BluetoothManager::class.java)
                ?.adapter
                ?.getRemoteDevice(address)
                ?.bondState == BluetoothDevice.BOND_BONDED
        }.getOrDefault(false)
    }

    private fun controlFrameForActiveVehicle(command: Int, payload: ByteArray): ByteArray {
        val brand = _state.value.activeDevice?.vehicleBrand?.trim()?.uppercase()
        return if (brand == "BN" || brand == "WS") {
            BikeLockProtocol.shortControlFrame(command, payload)
        } else {
            BikeLockProtocol.controlFrame(command, payload)
        }
    }

    private fun normalize(device: BikeLockDevice): BikeLockDevice {
        val stored = savedDevicesByAddress()[device.address.uppercase()]
        return if (stored == null) device else device.copy(name = stored.name, profile = stored.profile)
    }

    private suspend fun connectGattFast(
        device: BluetoothDevice,
        reconnecting: Boolean = false
    ): BikeLockGattClient.Session {
        var lastError: Throwable? = null
        val maxAttempts = if (reconnecting) 1 else 2
        val timeoutMillis = if (reconnecting) RECONNECT_GATT_TIMEOUT_MS else 4_000L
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

    private fun handleConnectionLost(message: String) {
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

    private fun switchToAppDirect(reason: String) {
        val current = connectionLease ?: return
        if (current.mode != BikeLockConnectionMode.APP_DIRECT) {
            val directMode = BikeLockConnectionModePolicy.modeAfterConfirmedDisconnect()
            connectionLease = current.copy(mode = directMode)
            _state.value = _state.value.copy(connectionMode = directMode)
            GtLog.w("BikeLockTarget", "mode transition address=${current.address} SYSTEM->APP_DIRECT generation=${current.generation} reason=$reason")
        }
        systemDisconnectJob?.cancel()
        systemDisconnectJob = null
    }

    private fun scheduleReconnect(device: BikeLockSavedDevice) {
        if (!initialized || reconnectJob?.isActive == true) return
        val adapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
        if (runCatching { adapter?.isEnabled == true }.getOrDefault(false).not()) return
        reconnectJob = scope.launch {
            var firstAttempt = true
            while (isActive && !_state.value.isReady) {
                // Let the previous GATT close settle before creating another one.
                // Without this gap some Android stacks enter a permanent GATT 133 loop.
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

    private fun closeCurrentSession() {
        session?.onDisconnected = null
        session?.onNotification = null
        session?.close()
        session = null
    }

    private fun readableConnectionError(error: Throwable): String {
        val message = error.message?.takeIf { it.isNotBlank() }
        if (message?.contains("错误代码：") == true) return message
        return when (error) {
            is SecurityException -> "缺少附近设备权限，无法连接车锁（错误代码：BLUETOOTH_PERMISSION_DENIED）"
            else -> "车锁连接没有完成${message?.let { "：$it" }.orEmpty()}（错误代码：CONNECTION_FAILED）"
        }
    }

    private fun disconnectReason(code: String): String = when (code) {
        "GATT_8" -> "车辆已离开蓝牙范围或连接超时（错误代码：GATT_8）"
        "GATT_19" -> "车锁主动结束了蓝牙连接（错误代码：GATT_19）"
        "GATT_22" -> "本次蓝牙连接被系统终止（错误代码：GATT_22）"
        "GATT_133" -> "Android 蓝牙通信状态异常，正在重新连接（错误代码：GATT_133）"
        else -> "车锁蓝牙连接已断开（错误代码：$code）"
    }

    private fun BikeLockSavedDevice.hasConfirmedIdentity(): Boolean =
        !vehicleModelCode.isNullOrBlank() && !vehicleBrand.isNullOrBlank() &&
            vehicleVersion != null && vehicleHostsUpVersion != null
}
