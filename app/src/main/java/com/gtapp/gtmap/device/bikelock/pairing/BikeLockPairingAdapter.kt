/**
 * 车锁配对模块对外适配器。
 *
 * 边界：车锁设备域；禁止与仪表/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.bikelock.pairing

import android.content.Context
import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import com.gtapp.gtmap.device.bikelock.connection.BikeLockProfile
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockCoordinator
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockStatus
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockUiState
import com.gtapp.gtmap.device.bikelock.binding.BikeLockDetailsMapper
import com.gtapp.gtmap.device.core.DeviceError
import com.gtapp.gtmap.device.core.DeviceErrorCode
import com.gtapp.gtmap.device.core.DeviceIdentity
import com.gtapp.gtmap.device.core.DevicePairingMethod
import com.gtapp.gtmap.device.core.DevicePairingRequest
import com.gtapp.gtmap.device.core.DevicePairingResult
import com.gtapp.gtmap.device.core.DevicePairingState
import com.gtapp.gtmap.device.core.DeviceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import com.gtapp.gtmap.device.core.DevicePairingSource

/**
 * Compatibility adapter for the existing bike-lock coordinator.
 *
 * The coordinator remains the owner of scanning, Bond handling, GATT and
 * authentication. This class only translates its UI state to the device-layer
 * contract and turns its callback-style operations into suspend functions.
 */
internal class BikeLockPairingAdapter(
    context: Context? = null,
    private val coordinator: BikeLockCoordinator = BikeLockCoordinator,
    private val adapterScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BikeLockPairingPort {
    override val deviceType: DeviceType = DeviceType.BIKE_LOCK

    private val _state = MutableStateFlow<DevicePairingState>(DevicePairingState.Idle)
    private val observationJob: Job = adapterScope.launch {
        coordinator.state.collect { legacy ->
            if (!cancelledOverride) {
                _state.value = mapState(legacy)
            }
        }
    }

    @Volatile
    private var initialized = false

    @Volatile
    private var cancelledOverride = false

    @Volatile
    private var pendingIdentity: DeviceIdentity? = null

    init {
        context?.let(::initialize)
    }

    /** Initializes the legacy coordinator once. Safe to call repeatedly. */
    fun initialize(context: Context) {
        coordinator.initialize(context.applicationContext)
        initialized = true
    }

    /** Product runtime state for the formal device module surface. */
    val productState: StateFlow<BikeLockUiState> get() = coordinator.state
    fun syncBondedLocks(persistLegacy: Boolean = false) = coordinator.syncBondedLocksToGarage(persistLegacy)
    fun supportedSystemDevice(device: android.bluetooth.BluetoothDevice, assumeBikeLock: Boolean = false): BikeLockDevice? =
        coordinator.supportedSystemDevice(device, assumeBikeLock)
    fun importBondedLock(device: BikeLockDevice, persistLegacy: Boolean = false) =
        coordinator.importSystemBondedLock(device, persistLegacy)
    fun connectSavedLock(device: BikeLockSavedDevice, persistLegacy: Boolean = false) =
        coordinator.connectSavedLock(device, persistLegacy)
    fun autoConnectLatest() = coordinator.autoConnectLatest()
    fun onAppForeground() = coordinator.onAppForeground()
    fun removeSavedLock(device: BikeLockSavedDevice) = coordinator.removeSavedLock(device)
    fun disconnect() = coordinator.disconnect()
    fun refreshIdentity() = coordinator.refreshActiveDeviceIdentity()
    fun refreshHostSettings() = coordinator.refreshHostSettings()
    fun sendSetting(settingId: String, command: Int, value: Int) =
        coordinator.sendSetting(settingId, command, value)
    fun sendSettingWithAck(
        settingId: String,
        command: Int,
        value: Int,
        onResult: (Boolean) -> Unit,
    ) = coordinator.sendSettingWithAck(settingId, command, value, onResult)
    fun setBleModuleName(name: String, onResult: (Boolean) -> Unit) =
        coordinator.setBleModuleName(name, onResult)
    fun syncBleTpms(onResult: (Boolean) -> Unit) =
        coordinator.syncBleTpms(onResult)

    override fun observeState(): StateFlow<DevicePairingState> = _state.asStateFlow()

    /**
     * The generic contract intentionally has no untrusted Bluetooth device
     * parameter. Callers must use [scan] followed by one of the explicit pair
     * methods instead of accidentally pairing a global/first device.
     */
    override suspend fun start(request: DevicePairingRequest): DevicePairingResult =
        invalidRequest("车锁配对需要先扫描并选择设备")

    override suspend fun scan(request: DevicePairingRequest): List<DeviceIdentity> {
        cancelledOverride = false
        if (!initialized) {
            _state.value = failedState(DeviceErrorCode.UNKNOWN, "车锁配对模块尚未初始化")
            return emptyList()
        }

        pendingIdentity = null
        val initial = coordinator.state.value
        val waiter = adapterScope.async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.state.first { value ->
                value != initial && value.status in setOf(BikeLockStatus.Idle, BikeLockStatus.Failed)
            }
        }
        coordinator.startScan(persistLegacy = false)
        val terminal = withTimeoutOrNull(request.timeoutMillis) { waiter.await() }
        waiter.cancel()

        val finalState = terminal ?: coordinator.state.value
        if (terminal == null && finalState.status == BikeLockStatus.Scanning) {
            _state.value = failedState(DeviceErrorCode.SCAN_TIMEOUT, "车锁扫描超时", retryable = true)
            return emptyList()
        }
        if (finalState.status == BikeLockStatus.Failed) {
            _state.value = mapState(finalState)
            return emptyList()
        }
        val identities = finalState.devices.mapNotNull(::identityOf).distinctBy { it.hardwareKey }
        _state.value = if (identities.isEmpty()) {
            DevicePairingState.Idle
        } else {
            DevicePairingState.Discovered(identities, System.currentTimeMillis())
        }
        return identities
    }

    override suspend fun pairDirect(
        device: BikeLockDevice,
        request: DevicePairingRequest,
    ): DevicePairingResult = pair(device, DevicePairingMethod.BLE_DIRECT, requireBond = false, request)

    override suspend fun pairWithSystemBond(
        device: BikeLockDevice,
        request: DevicePairingRequest,
    ): DevicePairingResult = pair(device, DevicePairingMethod.ANDROID_SYSTEM_BOND, requireBond = true, request)

    override suspend fun pairSaved(
        device: BikeLockSavedDevice,
        request: DevicePairingRequest,
    ): DevicePairingResult {
        if (!initialized) return invalidRequest("车锁配对模块尚未初始化")
        val identity = runCatching { BikeLockDetailsMapper.toIdentity(device) }.getOrElse {
            return failedResult(DeviceErrorCode.INVALID_PAYLOAD, "车锁设备信息无效")
        }
        if (device.profile == BikeLockProfile.UNSUPPORTED) {
            return failedResult(DeviceErrorCode.DEVICE_UNSUPPORTED, "暂不支持该车锁型号")
        }
        cancelledOverride = false
        pendingIdentity = identity
        _state.value = DevicePairingState.Pairing(identity, pairingMethodFor(device.systemBonded))
        val initial = coordinator.state.value
        val waiter = terminalWaiter(initial, identity, request.timeoutMillis)
        coordinator.setLegacyPersistenceEnabled(false)
        return try {
            coordinator.connectSavedLock(device, persistLegacy = false)
            awaitResult(waiter, identity, pairingMethodFor(device.systemBonded), request.timeoutMillis)
        } finally {
            coordinator.setLegacyPersistenceEnabled(false)
        }
    }

    private suspend fun pair(
        device: BikeLockDevice,
        method: DevicePairingMethod,
        requireBond: Boolean,
        request: DevicePairingRequest,
    ): DevicePairingResult {
        if (!initialized) return invalidRequest("车锁配对模块尚未初始化")
        val identity = identityOf(device)
            ?: return failedResult(DeviceErrorCode.INVALID_PAYLOAD, "车锁设备信息无效")
        if (device.profile == BikeLockProfile.UNSUPPORTED) {
            return failedResult(DeviceErrorCode.DEVICE_UNSUPPORTED, "暂不支持该车锁型号")
        }
        if (coordinator.isSavedLock(device.address)) {
            return DevicePairingResult.AlreadyPaired(identity, method)
        }

        cancelledOverride = false
        pendingIdentity = identity
        _state.value = DevicePairingState.Pairing(identity, method)
        val initial = coordinator.state.value
        val waiter = terminalWaiter(initial, identity, request.timeoutMillis)
        coordinator.setLegacyPersistenceEnabled(false)
        return try {
            if (requireBond) {
                coordinator.pairWithSystemBond(device, persistLegacy = false)
            } else {
                coordinator.pairDirect(device, persistLegacy = false)
            }
            awaitResult(waiter, identity, method, request.timeoutMillis)
        } finally {
            coordinator.setLegacyPersistenceEnabled(false)
        }
    }

    /** Cancels the legacy operation and closes any active lock session. */
    override suspend fun cancel() {
        cancelledOverride = true
        pendingIdentity = null
        coordinator.stopScan()
        coordinator.disconnect()
        _state.value = DevicePairingState.Cancelled
    }

    /** Releases only the adapter's observer; the legacy singleton stays intact. */
    fun close() {
        observationJob.cancel()
        adapterScope.cancel()
    }

    private fun terminalWaiter(
        initial: BikeLockUiState,
        identity: DeviceIdentity,
        @Suppress("UNUSED_PARAMETER") timeoutMillis: Long,
    ) = adapterScope.async(start = CoroutineStart.UNDISPATCHED) {
        coordinator.state.first { value ->
            value != initial && when (value.status) {
                BikeLockStatus.Ready -> value.activeDevice?.address.equals(identity.macAddress, ignoreCase = true)
                BikeLockStatus.Failed, BikeLockStatus.Disconnected -> true
                else -> false
            }
        }
    }

    private suspend fun awaitResult(
        waiter: kotlinx.coroutines.Deferred<BikeLockUiState>,
        identity: DeviceIdentity,
        method: DevicePairingMethod,
        timeoutMillis: Long,
    ): DevicePairingResult {
        val terminal = withTimeoutOrNull(timeoutMillis) { waiter.await() }
        waiter.cancel()
        if (terminal == null) {
            _state.value = failedState(DeviceErrorCode.CONNECTION_TIMEOUT, "车锁配对超时", retryable = true)
            return failedResult(DeviceErrorCode.CONNECTION_TIMEOUT, "车锁配对超时", retryable = true)
        }
        if (terminal.status == BikeLockStatus.Ready && !cancelledOverride) {
            val saved = terminal.activeDevice
            val resultIdentity = saved?.let { BikeLockDetailsMapper.toIdentity(it) } ?: identity
            val pairedAt = saved?.lastSuccessfulConnectionAt?.takeIf { it > 0L } ?: System.currentTimeMillis()
            _state.value = DevicePairingState.Paired(resultIdentity, method, pairedAt)
            return DevicePairingResult.Success(resultIdentity, method, pairedAt)
        }
        val error = errorFrom(terminal.error, terminal.status)
        _state.value = DevicePairingState.Failed(error)
        return DevicePairingResult.Failed(error)
    }

    private fun mapState(value: BikeLockUiState): DevicePairingState {
        val identity = pendingIdentity ?: value.activeDevice?.let(::identityOf) ?: value.devices.firstOrNull()?.let(::identityOf)
        return when (value.status) {
            BikeLockStatus.Idle -> {
                val devices = value.devices.mapNotNull(::identityOf).distinctBy { it.hardwareKey }
                if (devices.isEmpty()) DevicePairingState.Idle
                else DevicePairingState.Discovered(devices, System.currentTimeMillis())
            }
            BikeLockStatus.Scanning -> {
                val devices = value.devices.mapNotNull(::identityOf).distinctBy { it.hardwareKey }
                if (devices.isEmpty()) DevicePairingState.Scanning(System.currentTimeMillis())
                else DevicePairingState.Discovered(devices, System.currentTimeMillis())
            }
            BikeLockStatus.Connecting, BikeLockStatus.Discovering ->
                identity?.let { DevicePairingState.Pairing(it, methodFor(value.activeDevice)) }
                    ?: DevicePairingState.Scanning(System.currentTimeMillis())
            BikeLockStatus.Authenticating ->
                identity?.let { DevicePairingState.Verifying(it) }
                    ?: DevicePairingState.Scanning(System.currentTimeMillis())
            BikeLockStatus.Ready ->
                identity?.let {
                    DevicePairingState.Paired(
                        it,
                        methodFor(value.activeDevice),
                        value.activeDevice?.lastSuccessfulConnectionAt?.takeIf { timestamp -> timestamp > 0L }
                            ?: System.currentTimeMillis(),
                    )
                } ?: DevicePairingState.Idle
            BikeLockStatus.Failed -> DevicePairingState.Failed(errorFrom(value.error, value.status))
            BikeLockStatus.Disconnected -> DevicePairingState.Failed(
                errorFrom(value.error ?: "车锁已断开", value.status),
            )
        }
    }

    private fun methodFor(device: BikeLockSavedDevice?): DevicePairingMethod =
        pairingMethodFor(device?.systemBonded == true)

    private fun pairingMethodFor(systemBonded: Boolean): DevicePairingMethod =
        if (systemBonded) DevicePairingMethod.ANDROID_SYSTEM_BOND else DevicePairingMethod.BLE_DIRECT

    private fun identityOf(device: BikeLockDevice): DeviceIdentity? {
        val address = device.address.trim().uppercase(Locale.ROOT).takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            DeviceIdentity(
                type = DeviceType.BIKE_LOCK,
                hardwareKey = "BIKE_LOCK:$address",
                displayName = device.name.trim().takeIf { it.isNotBlank() },
                macAddress = address,
            ).normalized()
        }.getOrNull()
    }

    private fun identityOf(device: BikeLockSavedDevice): DeviceIdentity? =
        runCatching { BikeLockDetailsMapper.toIdentity(device) }.getOrNull()

    private fun invalidRequest(message: String): DevicePairingResult =
        failedResult(DeviceErrorCode.INVALID_PAYLOAD, message)

    private fun failedResult(
        code: DeviceErrorCode,
        message: String,
        retryable: Boolean = false,
    ): DevicePairingResult.Failed = DevicePairingResult.Failed(DeviceError(code, message, retryable))

    private fun failedState(
        code: DeviceErrorCode,
        message: String,
        retryable: Boolean = false,
    ): DevicePairingState.Failed = DevicePairingState.Failed(DeviceError(code, message, retryable))

    private fun errorFrom(message: String?, status: BikeLockStatus): DeviceError {
        val detail = message?.takeIf { it.isNotBlank() } ?: when (status) {
            BikeLockStatus.Disconnected -> "车锁已断开"
            BikeLockStatus.Failed -> "车锁配对失败"
            else -> "车锁配对失败"
        }
        val upper = detail.uppercase(Locale.ROOT)
        val code = when {
            upper.contains("BOND") -> DeviceErrorCode.SYSTEM_BOND_FAILED
            upper.contains("133") || upper.contains("GATT") -> DeviceErrorCode.GATT_ERROR
            upper.contains("TIMEOUT") || detail.contains("超时") -> DeviceErrorCode.CONNECTION_TIMEOUT
            detail.contains("权限") -> DeviceErrorCode.PERMISSION_DENIED
            status == BikeLockStatus.Disconnected -> DeviceErrorCode.DISCONNECTED
            else -> DeviceErrorCode.UNKNOWN
        }
        val retryable = code in setOf(
            DeviceErrorCode.GATT_ERROR,
            DeviceErrorCode.CONNECTION_TIMEOUT,
            DeviceErrorCode.DISCONNECTED,
        )
        return DeviceError(code, detail, retryable)
    }
}



/** Pairing boundary for the bike-lock product. */
interface BikeLockPairingPort : DevicePairingSource {
    /** Starts a discovery pass and returns only supported lock identities. */
    suspend fun scan(request: DevicePairingRequest = DevicePairingRequest()): List<DeviceIdentity>

    /** Pairs a lock over the direct (non-Bond) protocol. */
    suspend fun pairDirect(
        device: BikeLockDevice,
        request: DevicePairingRequest = DevicePairingRequest(),
    ): DevicePairingResult

    /** Pairs a lock through Android system Bond, then runs the lock protocol. */
    suspend fun pairWithSystemBond(
        device: BikeLockDevice,
        request: DevicePairingRequest = DevicePairingRequest(),
    ): DevicePairingResult

    /** Reconnects an already stored lock without treating it as a new binding. */
    suspend fun pairSaved(
        device: BikeLockSavedDevice,
        request: DevicePairingRequest = DevicePairingRequest(),
    ): DevicePairingResult
}

