/**
 * 车锁连接模块对外适配器。
 *
 * 边界：车锁设备域；禁止与仪表/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.bikelock.connection

import android.content.Context
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockCoordinator
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockStatus
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockUiState
import com.gtapp.gtmap.device.bikelock.connection.internal.scheduleReconnect
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.core.DeviceConnectionResult
import com.gtapp.gtmap.device.core.DeviceConnectionState
import com.gtapp.gtmap.device.core.DeviceConnectionTarget
import com.gtapp.gtmap.device.core.DeviceError
import com.gtapp.gtmap.device.core.DeviceErrorCode
import com.gtapp.gtmap.device.core.DeviceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.util.Locale
import com.gtapp.gtmap.device.core.DeviceConnectionSource

/**
 * M4 bridge for the existing bike-lock coordinator.
 *
 * The legacy singleton remains responsible for GATT, authentication, retries
 * and callbacks. This adapter only scopes operations to one MAC address and
 * exposes a product-neutral connection contract.
 */
internal class BikeLockConnectionAdapter(
    context: Context? = null,
    private val coordinator: BikeLockCoordinator = BikeLockCoordinator,
    private val adapterScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val connectionTimeoutMillis: Long = DEFAULT_CONNECTION_TIMEOUT_MILLIS,
) : BikeLockConnectionPort {
    override val deviceType: DeviceType = DeviceType.BIKE_LOCK

    private val _state = MutableStateFlow<DeviceConnectionState>(DeviceConnectionState.Disconnected)
    private val observationJob: Job = adapterScope.launch {
        coordinator.state.collect { legacy ->
            _state.value = mapState(legacy)
        }
    }

    @Volatile
    private var initialized = false

    @Volatile
    private var requestedTarget: DeviceConnectionTarget? = null

    init {
        require(connectionTimeoutMillis > 0L) { "connectionTimeoutMillis must be positive" }
        context?.let(::initialize)
    }

    fun initialize(context: Context) {
        coordinator.initialize(context.applicationContext)
        initialized = true
        GtLog.i(TAG, "initialized")
    }

    override fun observeState(): StateFlow<DeviceConnectionState> = _state.asStateFlow()

    /** Latest identity resolved by the shared coordinator, for Room persistence. */
    fun currentDevice(): BikeLockSavedDevice? = coordinator.state.value.activeDevice

    override suspend fun connect(target: DeviceConnectionTarget): DeviceConnectionResult {
        val normalized = target.normalized()
        GtLog.i(TAG, "connect vehicle=${normalized.vehicleId} module=${normalized.moduleId} target=${normalized.identity.hardwareKey}")
        runCatching { normalized.requireVehicleScope() }.onFailure {
            return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "蓝牙车锁连接缺少车辆或模块目标")
        }
        if (normalized.identity.type != deviceType) {
            return failed(normalized, DeviceErrorCode.DEVICE_UNSUPPORTED, "连接目标不是蓝牙车锁")
        }
        if (!initialized) {
            return failed(normalized, DeviceErrorCode.UNKNOWN, "蓝牙车锁连接模块尚未初始化")
        }
        val address = addressOf(normalized)
            ?: return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "蓝牙车锁缺少有效 MAC 地址")
        val saved = coordinator.state.value.savedDevices.firstOrNull {
            it.address.equals(address, ignoreCase = true)
        } ?: BikeLockSavedDevice(
            address = address,
            name = normalized.identity.displayName?.takeIf { it.isNotBlank() } ?: address,
            // A module loaded from the vehicle repository is already a verified
            // binding. Let the coordinator create only an in-memory session
            // record; persistence remains owned by the formal binding layer.
            profile = BikeLockProtocol.profileFor(
                normalized.identity.displayName.orEmpty(),
                serviceMatched = true,
            ),
            // The Room binding proves that first-add authorization already happened.
            // Live connection mode is resolved by the coordinator from Android's
            // current connection state, not this historical snapshot.
            systemBonded = false,
            vehicleModelCode = normalized.identity.modelCode,
        )
        GtLog.i(TAG, "resolved lock address=$address saved=${coordinator.state.value.savedDevices.any { it.address.equals(address, true) }}")
        if (saved.profile == BikeLockProfile.UNSUPPORTED) {
            return failed(normalized, DeviceErrorCode.DEVICE_UNSUPPORTED, "暂不支持该车锁型号")
        }

        requestedTarget = normalized
        val current = coordinator.state.value
        if (current.status == BikeLockStatus.Ready &&
            current.activeDevice?.address.equals(address, ignoreCase = true)
        ) {
            val connectedAt = current.activeDevice?.lastSuccessfulConnectionAt
                ?.takeIf { it > 0L } ?: System.currentTimeMillis()
            return DeviceConnectionResult.Connected(normalized, connectedAt)
        }

        coordinator.setLegacyPersistenceEnabled(false)
        val initialState = coordinator.state.value
        val terminal = try {
            coordinator.connectSavedLock(
                saved,
                persistLegacy = false,
                vehicleId = normalized.vehicleId,
            )
            withTimeoutOrNull(connectionTimeoutMillis) {
                awaitTerminal(address, initialState)
            }
        } finally {
            coordinator.setLegacyPersistenceEnabled(false)
        }
        if (terminal == null) {
            // Do not call disconnect() here: it cancels the coordinator's
            // background reconnect job. A timeout means "not yet", not "stop
            // trying", so keep (or restart) the retry loop.
            if (isCurrentAddress(address)) {
                coordinator.state.value.activeDevice?.let { coordinator.scheduleReconnect(it) }
            }
            val error = DeviceError(
                code = DeviceErrorCode.CONNECTION_TIMEOUT,
                message = "蓝牙车锁连接超时（错误代码：CONNECTION_TIMEOUT）",
                retryable = true,
            )
            GtLog.w(TAG, "connect timeout vehicle=${normalized.vehicleId} module=${normalized.moduleId} address=$address")
            _state.value = DeviceConnectionState.Failed(normalized, error)
            return DeviceConnectionResult.Failed(normalized, error)
        }
        return when (terminal.status) {
            BikeLockStatus.Ready -> {
                val connectedAt = terminal.activeDevice?.lastSuccessfulConnectionAt
                    ?.takeIf { it > 0L } ?: System.currentTimeMillis()
                DeviceConnectionResult.Connected(normalized, connectedAt)
            }
            BikeLockStatus.Failed, BikeLockStatus.Disconnected -> {
                val error = errorFrom(terminal.error, terminal.status)
                GtLog.w(TAG, "terminal vehicle=${normalized.vehicleId} module=${normalized.moduleId} address=$address status=${terminal.status} rawError=${terminal.error} code=${error.code}")
                _state.value = DeviceConnectionState.Failed(normalized, error)
                DeviceConnectionResult.Failed(normalized, error)
            }
            else -> {
                val error = DeviceError(
                    DeviceErrorCode.CONNECTION_TIMEOUT,
                    "蓝牙车锁连接未完成（错误代码：CONNECTION_TIMEOUT）",
                    retryable = true,
                )
                DeviceConnectionResult.Failed(normalized, error)
            }
        }
    }

    override suspend fun disconnect(target: DeviceConnectionTarget): DeviceConnectionResult {
        val normalized = target.normalized()
        runCatching { normalized.requireVehicleScope() }.onFailure {
            return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "蓝牙车锁断开缺少车辆或模块目标")
        }
        if (normalized.identity.type != deviceType) {
            return failed(normalized, DeviceErrorCode.DEVICE_UNSUPPORTED, "连接目标不是蓝牙车锁")
        }
        val address = addressOf(normalized)
            ?: return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "蓝牙车锁缺少有效 MAC 地址")
        if (!initialized) {
            return DeviceConnectionResult.Disconnected(normalized, System.currentTimeMillis())
        }
        if (isCurrentAddress(address)) {
            coordinator.disconnect()
        }
        requestedTarget = normalized
        return DeviceConnectionResult.Disconnected(normalized, System.currentTimeMillis())
    }

    override suspend fun sendCommand(
        target: DeviceConnectionTarget,
        command: Int,
        payload: ByteArray,
    ): Result<Boolean> = runCatching {
        val normalized = target.normalized()
        normalized.requireVehicleScope()
        require(normalized.identity.type == deviceType) { "连接目标不是蓝牙车锁" }
        val address = addressOf(normalized) ?: error("蓝牙车锁缺少有效 MAC 地址")
        val state = coordinator.state.value
        require(state.isReady && state.activeDevice?.address.equals(address, ignoreCase = true)) {
            "蓝牙车锁尚未连接"
        }
        withTimeoutOrNull(COMMAND_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine { continuation ->
                coordinator.sendCommand(command, payload) { success ->
                    if (continuation.isActive) continuation.resume(success)
                }
            }
        } ?: error("蓝牙车锁命令超时")
    }

    /** Releases only this adapter's collector; the legacy singleton is untouched. */
    fun close() {
        observationJob.cancel()
        adapterScope.cancel()
    }

    private suspend fun awaitTerminal(address: String, initialState: BikeLockUiState): BikeLockUiState {
        while (true) {
            val snapshot = coordinator.state.value
            val activeMatches = snapshot.activeDevice?.address.equals(address, ignoreCase = true)
            if (snapshot != initialState && activeMatches && snapshot.status in setOf(
                    BikeLockStatus.Ready,
                    BikeLockStatus.Failed,
                    BikeLockStatus.Disconnected,
                )
            ) {
                return snapshot
            }
            delay(POLL_INTERVAL_MILLIS)
        }
    }

    private fun isCurrentAddress(address: String): Boolean =
        coordinator.state.value.activeDevice?.address.equals(address, ignoreCase = true)

    private fun mapState(value: BikeLockUiState): DeviceConnectionState {
        val requested = requestedTarget ?: return DeviceConnectionState.Disconnected
        val active = value.activeDevice
        // Never mirror another vehicle's singleton state. During a target
        // switch the legacy coordinator can briefly still expose its previous
        // active device; keep this adapter disconnected until the requested
        // address becomes active.
        if (active != null && !active.address.equals(addressOf(requested), ignoreCase = true)) {
            return DeviceConnectionState.Disconnected
        }
        val target = requested
        if (value.isReconnecting) {
            return DeviceConnectionState.Reconnecting(
                target = target,
                attempt = value.reconnectAttempt,
                startedAtMillis = System.currentTimeMillis(),
            )
        }
        return when (value.status) {
            BikeLockStatus.Connecting -> target?.let {
                DeviceConnectionState.Connecting(it, System.currentTimeMillis())
            } ?: DeviceConnectionState.Disconnected
            BikeLockStatus.Discovering -> target?.let {
                DeviceConnectionState.DiscoveringServices(it)
            } ?: DeviceConnectionState.Disconnected
            BikeLockStatus.Authenticating -> target?.let {
                DeviceConnectionState.Authenticating(it)
            } ?: DeviceConnectionState.Disconnected
            BikeLockStatus.Ready -> target?.let {
                val connectedAt = active?.lastSuccessfulConnectionAt?.takeIf { timestamp -> timestamp > 0L }
                    ?: System.currentTimeMillis()
                DeviceConnectionState.Connected(it, connectedAt)
            } ?: DeviceConnectionState.Disconnected
            BikeLockStatus.Failed -> DeviceConnectionState.Failed(target, errorFrom(value.error, BikeLockStatus.Failed))
            BikeLockStatus.Disconnected -> DeviceConnectionState.Disconnected
            BikeLockStatus.Idle, BikeLockStatus.Scanning -> DeviceConnectionState.Disconnected
        }
    }

    private fun addressOf(target: DeviceConnectionTarget): String? {
        val fromMac = target.identity.macAddress?.trim()?.uppercase(Locale.ROOT)
        if (fromMac != null && MAC_PATTERN.matches(fromMac)) return fromMac
        val key = target.identity.hardwareKey.trim()
        val prefix = "BIKE_LOCK:"
        val fromKey = key.takeIf { it.startsWith(prefix, ignoreCase = true) }
            ?.substring(prefix.length)?.trim()?.uppercase(Locale.ROOT)
        return fromKey?.takeIf { MAC_PATTERN.matches(it) }
    }

    private fun failed(
        target: DeviceConnectionTarget,
        code: DeviceErrorCode,
        message: String,
    ): DeviceConnectionResult.Failed {
        GtLog.w(TAG, "connect failed vehicle=${target.vehicleId} module=${target.moduleId} code=$code message=$message target=${target.identity.hardwareKey}")
        return DeviceConnectionResult.Failed(target, DeviceError(code, message))
    }

    private fun errorFrom(message: String?, status: BikeLockStatus): DeviceError {
        val detail = message?.takeIf { it.isNotBlank() }
            ?: if (status == BikeLockStatus.Disconnected) "蓝牙车锁已断开" else "蓝牙车锁连接失败"
        val upper = detail.uppercase(Locale.ROOT)
        val code = when {
            upper.contains("133") || upper.contains("GATT") -> DeviceErrorCode.GATT_ERROR
            upper.contains("BOND") -> DeviceErrorCode.SYSTEM_BOND_FAILED
            upper.contains("TIMEOUT") || detail.contains("超时") -> DeviceErrorCode.CONNECTION_TIMEOUT
            upper.contains("AUTH") || detail.contains("认证") -> DeviceErrorCode.AUTHENTICATION_FAILED
            status == BikeLockStatus.Disconnected -> DeviceErrorCode.DISCONNECTED
            else -> DeviceErrorCode.UNKNOWN
        }
        return DeviceError(code, detail, retryable = code in RETRYABLE_ERRORS)
    }

    private companion object {
        const val TAG = "BikeLockTarget"
        // Includes GATT setup, application authentication and the first state reply.
        // It is an upper bound only; a nearby lock completes without this delay.
        const val DEFAULT_CONNECTION_TIMEOUT_MILLIS = 30_000L
        const val POLL_INTERVAL_MILLIS = 25L
        const val COMMAND_TIMEOUT_MILLIS = 3_000L
        val MAC_PATTERN = Regex("^[0-9A-F]{2}(?::[0-9A-F]{2}){5}$")
        val RETRYABLE_ERRORS = setOf(
            DeviceErrorCode.GATT_ERROR,
            DeviceErrorCode.CONNECTION_TIMEOUT,
            DeviceErrorCode.DISCONNECTED,
        )
    }
}

/** Connection boundary for the bike-lock product. */
interface BikeLockConnectionPort : DeviceConnectionSource {
    /** Sends one already-connected protocol command to this exact lock. */
    suspend fun sendCommand(
        target: DeviceConnectionTarget,
        command: Int,
        payload: ByteArray = byteArrayOf(),
    ): Result<Boolean>
}
