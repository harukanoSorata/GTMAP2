package com.gtapp.gtmap.device.tbox.connection

import android.content.Context
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.core.DeviceConnectionResult
import com.gtapp.gtmap.device.core.DeviceConnectionState
import com.gtapp.gtmap.device.core.DeviceConnectionTarget
import com.gtapp.gtmap.device.core.DeviceError
import com.gtapp.gtmap.device.core.DeviceErrorCode
import com.gtapp.gtmap.device.core.DeviceType
import com.gtapp.gtmap.device.tbox.connection.internal.TboxCoordinator
import com.gtapp.gtmap.device.tbox.connection.internal.TboxDevice
import com.gtapp.gtmap.device.tbox.connection.internal.TboxStatus
import com.gtapp.gtmap.device.tbox.connection.internal.TboxUiState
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
import java.util.Locale
import com.gtapp.gtmap.device.core.DeviceConnectionSource

/**
 * Connection bridge for the HTTP/MQTT-backed TBOX coordinator.
 *
 * TBOX has no client-owned long-lived socket in the current app. A connection
 * attempt therefore refreshes the server device list and succeeds only when
 * the exact target reports online. We never substitute the account's active
 * or first device for an explicit target.
 */
internal class TboxConnectionAdapter(
    context: Context? = null,
    private val coordinator: TboxCoordinator = TboxCoordinator,
    private val adapterScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val connectionTimeoutMillis: Long = DEFAULT_CONNECTION_TIMEOUT_MILLIS,
) : TboxConnectionPort {
    init {
        require(connectionTimeoutMillis > 0L) { "connectionTimeoutMillis must be positive" }
        context?.let(::initialize)
    }

    override val deviceType: DeviceType = DeviceType.TBOX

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

    fun initialize(context: Context) {
        coordinator.initialize(context.applicationContext)
        initialized = true
        GtLog.i(TAG, "initialized")
    }

    override fun observeState(): StateFlow<DeviceConnectionState> = _state.asStateFlow()

    override suspend fun connect(target: DeviceConnectionTarget): DeviceConnectionResult {
        val normalized = target.normalized()
        GtLog.i(TAG, "connect vehicle=${normalized.vehicleId} module=${normalized.moduleId} target=${normalized.identity.hardwareKey}")
        runCatching { normalized.requireVehicleScope() }.onFailure {
            return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "TBOX 连接缺少车辆或模块目标")
        }
        if (normalized.identity.type != deviceType) {
            return failed(normalized, DeviceErrorCode.DEVICE_UNSUPPORTED, "连接目标不是 TBOX")
        }
        if (!initialized) {
            return failed(normalized, DeviceErrorCode.UNKNOWN, "TBOX 连接模块尚未初始化")
        }
        identifierOf(normalized)
            ?: return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "TBOX 缺少服务器设备 ID 或 SN")
        requestedTarget = normalized

        val immediate = findDevice(coordinator.state.value.devices, normalized)
        if (immediate?.online == true) {
            return DeviceConnectionResult.Connected(normalized, System.currentTimeMillis())
        }

        // Refresh is deliberately read-only for the new module boundary.
        coordinator.refresh()
        GtLog.i(TAG, "refresh requested vehicle=${normalized.vehicleId} target=${normalized.identity.hardwareKey}")
        val deadline = System.currentTimeMillis() + connectionTimeoutMillis
        var observedOffline = false
        while (System.currentTimeMillis() < deadline) {
            val snapshot = coordinator.state.value
            val device = findDevice(snapshot.devices, normalized)
            if (device != null) {
                observedOffline = true
                if (device.online) {
                    return DeviceConnectionResult.Connected(normalized, System.currentTimeMillis())
                }
            }
            if (snapshot.status == TboxStatus.Error && snapshot.error?.isNotBlank() == true) {
                val error = errorFrom(snapshot.error)
                _state.value = DeviceConnectionState.Failed(normalized, error)
                return DeviceConnectionResult.Failed(normalized, error)
            }
            delay(POLL_INTERVAL_MILLIS)
        }

        val error = if (observedOffline) {
            DeviceError(
                DeviceErrorCode.NETWORK_UNAVAILABLE,
                "TBOX 当前离线（错误代码：TBOX_OFFLINE）",
                retryable = true,
            )
        } else {
            DeviceError(
                DeviceErrorCode.DEVICE_NOT_FOUND,
                "未找到指定的 TBOX（错误代码：DEVICE_NOT_FOUND）",
                retryable = true,
            )
        }
        _state.value = DeviceConnectionState.Failed(normalized, error)
        return DeviceConnectionResult.Failed(normalized, error)
    }

    override suspend fun disconnect(target: DeviceConnectionTarget): DeviceConnectionResult {
        val normalized = target.normalized()
        runCatching { normalized.requireVehicleScope() }.onFailure {
            return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "TBOX 断开缺少车辆或模块目标")
        }
        if (normalized.identity.type != deviceType) {
            return failed(normalized, DeviceErrorCode.DEVICE_UNSUPPORTED, "连接目标不是 TBOX")
        }
        // TBOX communication is request/response based; there is no local
        // socket to close. Treat disconnect as an idempotent state transition
        // so callers can reliably clear the selected vehicle session.
        requestedTarget = normalized
        _state.value = DeviceConnectionState.Disconnected
        return DeviceConnectionResult.Disconnected(normalized, System.currentTimeMillis())
    }

    fun close() {
        observationJob.cancel()
        adapterScope.cancel()
    }

    private fun mapState(value: TboxUiState): DeviceConnectionState {
        val target = requestedTarget ?: return DeviceConnectionState.Disconnected
        val device = findDevice(value.devices, target)
        if (device?.online == true) {
            return DeviceConnectionState.Connected(target, System.currentTimeMillis())
        }
        return when (value.status) {
            TboxStatus.Loading, TboxStatus.Querying, TboxStatus.CommandPending ->
                if (device != null) {
                    DeviceConnectionState.Connecting(target, System.currentTimeMillis())
                } else {
                    DeviceConnectionState.Disconnected
                }
            TboxStatus.Error -> if (device != null) {
                DeviceConnectionState.Failed(target, errorFrom(value.error))
            } else {
                DeviceConnectionState.Disconnected
            }
            else -> DeviceConnectionState.Disconnected
        }
    }

    private fun findDevice(devices: List<TboxDevice>, target: DeviceConnectionTarget): TboxDevice? {
        val identifier = identifierOf(target) ?: return null
        return devices.firstOrNull { device ->
            when (identifier.kind) {
                IdentifierKind.SERVER_ID -> device.id.equals(identifier.value, ignoreCase = true)
                IdentifierKind.MODULE_IMEI -> device.imei == identifier.value
                IdentifierKind.MODULE_SN -> device.moduleSn.equals(identifier.value, ignoreCase = true)
            }
        }
    }

    private fun identifierOf(target: DeviceConnectionTarget): Identifier? {
        val identity = target.identity
        val key = identity.hardwareKey.trim()
        val idPrefix = "TBOX_ID:"
        val imeiPrefix = "TBOX_IMEI:"
        val snPrefix = "TBOX_SN:"
        return when {
            key.startsWith(idPrefix, ignoreCase = true) -> key.substring(idPrefix.length)
                .trim()
                .uppercase(Locale.ROOT)
                .takeIf { it.isNotBlank() }
                ?.let { Identifier(IdentifierKind.SERVER_ID, it) }
            key.startsWith(imeiPrefix, ignoreCase = true) -> key.substring(imeiPrefix.length)
                .trim()
                .takeIf { it.isNotBlank() }
                ?.let { Identifier(IdentifierKind.MODULE_IMEI, it) }
            key.startsWith(snPrefix, ignoreCase = true) -> key.substring(snPrefix.length)
                .trim()
                .uppercase(Locale.ROOT)
                .takeIf { it.isNotBlank() }
                ?.let { Identifier(IdentifierKind.MODULE_SN, it) }
            !identity.serialNumber.isNullOrBlank() -> Identifier(
                IdentifierKind.MODULE_SN,
                identity.serialNumber!!.trim().uppercase(Locale.ROOT),
            )
            else -> null
        }
    }

    private fun failed(
        target: DeviceConnectionTarget,
        code: DeviceErrorCode,
        message: String,
    ): DeviceConnectionResult.Failed {
        GtLog.w(TAG, "connect failed vehicle=${target.vehicleId} module=${target.moduleId} code=$code message=$message target=${target.identity.hardwareKey}")
        return DeviceConnectionResult.Failed(target, DeviceError(code, message))
    }

    private fun errorFrom(message: String?): DeviceError {
        val detail = message?.takeIf { it.isNotBlank() } ?: "TBOX 连接失败"
        val upper = detail.uppercase(Locale.ROOT)
        val code = when {
            upper.contains("TIMEOUT") || detail.contains("超时") -> DeviceErrorCode.CONNECTION_TIMEOUT
            upper.contains("NETWORK") || detail.contains("网络") -> DeviceErrorCode.NETWORK_UNAVAILABLE
            upper.contains("AUTH") || detail.contains("登录") -> DeviceErrorCode.PERMISSION_DENIED
            else -> DeviceErrorCode.UNKNOWN
        }
        return DeviceError(code, detail, retryable = code == DeviceErrorCode.NETWORK_UNAVAILABLE)
    }

    private data class Identifier(val kind: IdentifierKind, val value: String)

    private enum class IdentifierKind {
        SERVER_ID,
        MODULE_IMEI,
        MODULE_SN,
    }

    private companion object {
        const val TAG = "TboxTarget"
        const val DEFAULT_CONNECTION_TIMEOUT_MILLIS = 4_000L
        const val POLL_INTERVAL_MILLIS = 100L
    }
}

/** Connection boundary for the TBOX product. */
interface TboxConnectionPort : DeviceConnectionSource
