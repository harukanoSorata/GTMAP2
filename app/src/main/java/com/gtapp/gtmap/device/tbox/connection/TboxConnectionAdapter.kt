/**
 * TBOX 连接/模块运行时适配器。
 *
 * 边界：TBOX 设备域；禁止与车锁/仪表共享协议、适配器或状态机。
 */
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
import com.gtapp.gtmap.device.tbox.domain.TboxHostSettings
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
import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.domain.VehicleRepository
import com.gtapp.gtmap.vehicle.runtime.VehicleCoordinatorTarget
import com.gtapp.gtmap.vehicle.runtime.VehicleCoordinatorTargetResolver
import com.gtapp.gtmap.vehicle.runtime.VehicleTargetException
import com.gtapp.gtmap.vehicle.runtime.resolveServerTboxIds
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID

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
            return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "4G/GPS 模块 连接缺少车辆或模块目标")
        }
        if (normalized.identity.type != deviceType) {
            return failed(normalized, DeviceErrorCode.DEVICE_UNSUPPORTED, "连接目标不是 4G/GPS 模块")
        }
        if (!initialized) {
            return failed(normalized, DeviceErrorCode.UNKNOWN, "4G/GPS 模块 连接模块尚未初始化")
        }
        identifierOf(normalized)
            ?: return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "4G/GPS 模块 缺少服务器设备 ID 或 SN")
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
                "未找到指定的 4G/GPS 模块（错误代码：DEVICE_NOT_FOUND）",
                retryable = true,
            )
        }
        _state.value = DeviceConnectionState.Failed(normalized, error)
        return DeviceConnectionResult.Failed(normalized, error)
    }

    override suspend fun disconnect(target: DeviceConnectionTarget): DeviceConnectionResult {
        val normalized = target.normalized()
        runCatching { normalized.requireVehicleScope() }.onFailure {
            return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "4G/GPS 模块 断开缺少车辆或模块目标")
        }
        if (normalized.identity.type != deviceType) {
            return failed(normalized, DeviceErrorCode.DEVICE_UNSUPPORTED, "连接目标不是 4G/GPS 模块")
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
        val detail = message?.takeIf { it.isNotBlank() } ?: "4G/GPS 模块 连接失败"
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

/** Routes TBOX operations through a module owned by the selected vehicle. */
private val TBOX_QUERY_FIELDS = setOf(
    "queryShakeLevel",
    "queryAutoSensingLevel",
    "queryAlarmState",
    "queryAutoLockState",
    "queryInductionType",
    "queryVibrationScanState",
)

private val TBOX_PAIRING_FIELDS = setOf(
    "pairRemoteKey",
    "pairNfc",
    "startPairing",
    "clearPairing",
    "completePairing",
)

class TboxModuleRuntimeAdapter(
    private val repository: VehicleRepository,
    private val cloudRepository: CloudVehicleRepository,
) {
    suspend fun send(accountId: String, vehicleId: String, method: String, params: JSONObject = JSONObject()): Result<Unit> =
        runCatching {
            executeNamed(accountId, vehicleId, method, params)
            Unit
        }

    suspend fun refreshLocation(accountId: String, vehicleId: String): Result<Unit> =
        runCatching {
            val target = VehicleCoordinatorTargetResolver(repository).requireAnyModule(accountId, vehicleId, VehicleModuleType.TBOX)
            var deviceId = runCatching { resolveDeviceId(target) }.getOrNull()
            val resolvedIds = resolveServerTboxIds(repository, cloudRepository, accountId, vehicleId).getOrThrow()
            val serverVehicleId = resolvedIds.serverVehicleId
            val serverModuleId = resolvedIds.serverModuleId
            val requestId = UUID.randomUUID().toString()
            val submitted = cloudRepository.sendLocationCommand(serverVehicleId, serverModuleId, requestId)
            val commandId = submitted.optString("id").takeIf { it.isNotBlank() }
                ?: submitted.optString("commandId").takeIf { it.isNotBlank() }
            if (commandId != null) {
                val final = cloudRepository.awaitCommand(commandId)
                check(final.optString("status").lowercase() in setOf("success", "succeeded", "completed", "submitted")) {
                    final.optString("message").ifBlank { "4G/GPS 模块 位置查询失败" }
                }
            }
            cloudRepository.sync(accountId)
            // The first resolve can run before the sync has filled in the
            // server device id. Retry after sync before falling back to the
            // legacy device list.
            if (deviceId == null) {
                deviceId = runCatching { resolveDeviceId(target) }.getOrNull()
            }
            deviceId?.let { TboxCoordinator.refreshLocationForDeviceAwait(it).getOrThrow() }
        }

    suspend fun queryIdentity(accountId: String, vehicleId: String): Result<String> = query(accountId, vehicleId, "queryDeviceIdentity")

    suspend fun queryHostStatus(accountId: String, vehicleId: String): Result<String> = query(accountId, vehicleId, "queryHostStatus")

    suspend fun queryHostSettings(accountId: String, vehicleId: String): Result<String> = query(accountId, vehicleId, "queryHostSettings")

    suspend fun queryHostFirmware(accountId: String, vehicleId: String): Result<String> = query(accountId, vehicleId, "queryHostFirmware")

    suspend fun queryTpms(accountId: String, vehicleId: String): Result<String> = query(accountId, vehicleId, "queryTpms")

    suspend fun queryHostField(accountId: String, vehicleId: String, method: String): Result<String> = runCatching {
        require(method in TBOX_QUERY_FIELDS) { "不支持的 4G/GPS 模块 查询" }
        query(accountId, vehicleId, method).getOrThrow()
    }

    suspend fun pairHost(accountId: String, vehicleId: String, method: String): Result<String> = runCatching {
        require(method in TBOX_PAIRING_FIELDS) { "不支持的 4G/GPS 模块 配对命令" }
        val final = executeNamed(accountId, vehicleId, method, JSONObject())
        val response = final.optJSONObject("response")
        val data = response?.optJSONObject("data") ?: final.optJSONObject("data") ?: response ?: final
        data.toString(2)
    }

    suspend fun syncTpmsFromReading(accountId: String, vehicleId: String): Result<Unit> = runCatching {
        val reading = JSONObject(query(accountId, vehicleId, "queryTpms").getOrThrow())
        val mac = reading.optString("mac").takeIf { it.isNotBlank() }
            ?: error("胎压模块未返回 MAC，无法同步")
        val params = JSONObject()
            .put("number", reading.optInt("number", 1))
            .put("mac", mac)
            .put("voltage", reading.optInt("voltage", 0))
            .put("pressure", reading.optInt("pressure", 0))
            .put("temperature", reading.optInt("temperature", 0))
            .put("status", reading.optInt("status", 0))
        send(accountId, vehicleId, "syncTpms", params).getOrThrow()
    }

    suspend fun queryHostSettingsSnapshot(accountId: String, vehicleId: String): Result<TboxHostSettings> = runCatching {        val main = JSONObject(query(accountId, vehicleId, "queryHostSettings").getOrThrow())
        val auto = runCatching {
            JSONObject(query(accountId, vehicleId, "queryAutoSensingLevel").getOrThrow())
        }.getOrNull()
        val induction = runCatching {
            JSONObject(query(accountId, vehicleId, "queryInductionType").getOrThrow())
        }.getOrNull()
        TboxHostSettings(
            shakeLevel = main.optInt("shakeLevel", 0).coerceIn(0, 3),
            autoSensingLevel = auto?.optInt("autoSensingLevel", main.optInt("inductionLevel", 2))
                ?.coerceIn(0, 4) ?: 2,
            alarmEnabled = main.booleanOrFalse("alarmEnabled"),
            autoLockEnabled = main.booleanOrFalse("autoLockOnLeave"),
            leavePowerOff = main.booleanOrFalse("leavePowerOff"),
            inductionType = induction?.optInt("inductionType", 0)?.coerceIn(0, 2) ?: 0,
            vibrationScanEnabled = main.booleanOrFalse("shakeToPowerOn") ||
                main.booleanOrFalse("vibrationScanEnabled"),
        )
    }

    private fun JSONObject.booleanOrFalse(key: String): Boolean = when (val value = opt(key)) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> value == "1" || value.equals("true", ignoreCase = true)
        else -> false
    }

    suspend fun setHostSetting(accountId: String, vehicleId: String, command: Int, value: Int): Result<Unit> = runCatching {
        val method = when (command) {
            0x31 -> "setShakeLevel"
            0x32 -> "setAutoSensingLevel"
            0x33 -> "setAlarm"
            0x36 -> "setAutoLock"
            0x37 -> "setLeavePowerOff"
            0x38 -> "setVibrationScan"
            else -> error("当前 4G/GPS 模块 设置项暂不支持")
        }
        val params = when (command) {
            0x31, 0x32 -> JSONObject().put("level", value)
            0x33, 0x36, 0x37, 0x38 -> JSONObject().put("enabled", value != 0)
            else -> JSONObject()
        }
        executeNamed(accountId, vehicleId, method, params)
        Unit
    }

    suspend fun pollHostStatus(accountId: String, vehicleId: String): Result<JSONObject> = runCatching {
        val target = VehicleCoordinatorTargetResolver(repository).requireAnyModule(accountId, vehicleId, VehicleModuleType.TBOX)
        val deviceId = runCatching { resolveDeviceId(target) }.getOrNull()
        val final = executeNamed(accountId, vehicleId, "queryHostStatus", JSONObject())
        val response = final.optJSONObject("response")
        val data = response?.optJSONObject("data") ?: final.optJSONObject("data") ?: response ?: final
        deviceId?.let { TboxCoordinator.updateVehicleState(it, data) }
        data
    }

    private suspend fun query(accountId: String, vehicleId: String, method: String): Result<String> = runCatching {
        val final = executeNamed(accountId, vehicleId, method, JSONObject())
        val response = final.optJSONObject("response")
        val data = response?.optJSONObject("data") ?: final.optJSONObject("data") ?: response ?: final
        data.toString(2)
    }

    private suspend fun executeNamed(accountId: String, vehicleId: String, method: String, params: JSONObject): JSONObject {
        val resolvedIds = resolveServerTboxIds(repository, cloudRepository, accountId, vehicleId).getOrThrow()
        val serverVehicleId = resolvedIds.serverVehicleId
        val serverModuleId = resolvedIds.serverModuleId
        val requestId = UUID.randomUUID().toString()
        val submitted = cloudRepository.sendNamedCommand(serverVehicleId, serverModuleId, method, params, requestId)
        val commandId = submitted.optString("id").takeIf { it.isNotBlank() }
            ?: submitted.optString("commandId").takeIf { it.isNotBlank() }
        val attempts = when {
            method.startsWith("query", ignoreCase = true) -> 40
            method in TBOX_PAIRING_FIELDS -> 40
            else -> 60
        }
        val final = commandId?.let { cloudRepository.awaitCommand(it, attempts) } ?: submitted
        val status = final.optString("status", "submitted").lowercase()
        check(status in setOf("success", "succeeded", "completed")) {
            final.optString("message").ifBlank { "4G/GPS 模块 命令未成功（$status）" }
        }
        // Feed the response back into the shared TBOX state/identity so query
        // results (state/parsedHostReport) are not discarded.
        val deviceId = runCatching {
            resolveDeviceId(
                VehicleCoordinatorTargetResolver(repository).requireAnyModule(
                    accountId, vehicleId, VehicleModuleType.TBOX,
                )
            )
        }.getOrNull()
        if (deviceId != null) {
            runCatching { TboxCoordinator.applyResponse(deviceId, final) }
        }
        return final
    }

    private suspend fun resolveDeviceId(target: VehicleCoordinatorTarget): String {
        repository.tboxServerDeviceId(target.module.id)?.let { return it }
        target.module.hardwareKey.substringAfter("TBOX_ID:", "").takeIf { it.isNotBlank() }?.let { return it }
        val hardwareKey = target.module.hardwareKey
        val imei = hardwareKey.substringAfter("TBOX_IMEI:", "").takeIf { it.isNotBlank() }
        val sn = hardwareKey.substringAfter("TBOX_SN:", "").takeIf { it.isNotBlank() }
        if (imei == null && sn == null) throw VehicleTargetException("当前车辆的 4G/GPS 模块 缺少服务器设备标识")
        fun findLoaded(): String? = TboxCoordinator.state.value.devices.firstOrNull { device ->
            (imei != null && device.imei == imei) ||
                (sn != null && device.moduleSn.equals(sn, ignoreCase = true))
        }?.id
        findLoaded()?.let { return it }
        withTimeoutOrNull(5_000L) { TboxCoordinator.refresh().join() }
        return findLoaded() ?: throw VehicleTargetException("当前车辆的 4G/GPS 模块 尚未加载")
    }
}
