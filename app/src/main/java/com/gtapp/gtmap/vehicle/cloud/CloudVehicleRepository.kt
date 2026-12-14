/**
 * 车辆云同步仓储与云 API。
 *
 * 边界：车辆域数据/运行时；设备协议在 device 层。
 */
package com.gtapp.gtmap.vehicle.cloud

import android.content.Context
import com.gtapp.gtmap.vehicle.data.BikeLockDetailsEntity
import com.gtapp.gtmap.vehicle.data.CloudVehicleSnapshot
import com.gtapp.gtmap.vehicle.data.InstrumentDetailsEntity
import com.gtapp.gtmap.vehicle.data.LocalVehicleSnapshot
import com.gtapp.gtmap.vehicle.data.RoomVehicleRepository
import com.gtapp.gtmap.vehicle.data.TboxDetailsEntity
import com.gtapp.gtmap.vehicle.data.VehicleEntity
import com.gtapp.gtmap.vehicle.data.VehicleModuleEntity
import com.gtapp.gtmap.vehicle.domain.BindingState
import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import com.gtapp.gtmap.data.settings.AccountStore
import com.gtapp.gtmap.core.net.GtHttpClient
import com.gtapp.gtmap.core.net.GtHttpException

sealed interface CloudSyncState {
    data object Idle : CloudSyncState
    data object Syncing : CloudSyncState
    data class Ready(val syncedAt: Long, val notice: String? = null) : CloudSyncState
    data class Failed(val reason: String, val code: String? = null) : CloudSyncState
}

/** The only component allowed to reconcile server vehicle relations into Room. */
class CloudVehicleRepository(
    context: Context,
    private val local: RoomVehicleRepository,
) {
    private val api = CloudVehicleApi(context.applicationContext)
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val mutableState = MutableStateFlow<CloudSyncState>(CloudSyncState.Idle)
    val state: StateFlow<CloudSyncState> = mutableState.asStateFlow()

    suspend fun sync(accountId: String): Result<Unit> = runCatching {
        val scope = VehicleIdentity.requireAccountId(accountId)
        require(scope != VehicleIdentity.GUEST_ACCOUNT_ID) { "游客数据不上传云端" }
        locks.getOrPut(scope) { Mutex() }.withLock {
            var lastFailure: Throwable? = null
            for (attempt in 0 until 4) {
                try {
                    mutableState.value = CloudSyncState.Syncing
                    local.flushPendingVehicleDeletes(scope) { serverVehicleId ->
                        withContext(Dispatchers.IO) { api.delete(serverVehicleId) }
                    }
                    val localSnapshot = local.loadLocalSnapshot(scope)
                    val response = withContext(Dispatchers.IO) { api.sync(localSnapshot.toJson()) }
                    val cloud = parseSnapshot(scope, response, localSnapshot)
                    val droppedTboxHardwareKeys = local.replaceCloudSnapshot(scope, cloud)
                    local.finishPendingVehicleUpserts(scope)
                    val notice = droppedTboxHardwareKeys.takeIf { it.isNotEmpty() }?.let { keys ->
                        "以下 4G/GPS 模块 未在云端绑定，已从本地移除，请重新扫码绑定：${keys.joinToString("、") { it.substringAfter(':') }}"
                    }
                    mutableState.value = CloudSyncState.Ready(System.currentTimeMillis(), notice)
                    return@withLock
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    lastFailure = error
                    if (error is CloudVehicleException || attempt == 3) throw error
                    delay(when (attempt) {
                        0 -> 1_000L
                        1 -> 3_000L
                        else -> 8_000L
                    })
                }
            }
            throw lastFailure ?: IllegalStateException("车辆同步失败")
        }
    }.onFailure { error ->
        if (error !is CancellationException) {
            mutableState.value = CloudSyncState.Failed(error.message ?: "车辆同步失败", (error as? CloudVehicleException)?.code)
        }
    }

    suspend fun createVehicleWithModule(accountId: String, module: CloudModulePayload): Result<Unit> = runCatching {
        require(accountId != VehicleIdentity.GUEST_ACCOUNT_ID) { "请先登录后绑定云端车辆" }
        withContext(Dispatchers.IO) { api.create(module) }
        sync(accountId).getOrThrow()
    }

    suspend fun attachModule(accountId: String, serverVehicleId: String, module: CloudModulePayload): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) { api.attach(serverVehicleId, module) }
        sync(accountId).getOrThrow()
    }

    suspend fun detachModule(accountId: String, serverVehicleId: String, serverModuleId: String): Result<Unit> = runCatching {
        detachModuleRemote(accountId, serverVehicleId, serverModuleId).getOrThrow()
        sync(accountId).getOrThrow()
    }

    /** Performs only the remote relation removal. Local Room must be updated before sync(). */
    suspend fun detachModuleRemote(accountId: String, serverVehicleId: String, serverModuleId: String): Result<Unit> = runCatching {
        require(accountId != VehicleIdentity.GUEST_ACCOUNT_ID) { "游客数据不上传云端" }
        withContext(Dispatchers.IO) { api.detach(serverVehicleId, serverModuleId) }
    }

    suspend fun deleteVehicle(accountId: String, serverVehicleId: String): Result<Unit> = runCatching {
        deleteVehicleRemote(accountId, serverVehicleId).getOrThrow()
        sync(accountId).getOrThrow()
    }

    /** Performs only the remote vehicle deletion. Local Room must be updated before sync(). */
    suspend fun deleteVehicleRemote(accountId: String, serverVehicleId: String): Result<Unit> = runCatching {
        require(accountId != VehicleIdentity.GUEST_ACCOUNT_ID) { "游客数据不上传云端" }
        withContext(Dispatchers.IO) { api.delete(serverVehicleId) }
    }

    suspend fun sendNamedCommand(
        serverVehicleId: String,
        serverModuleId: String,
        method: String,
        params: JSONObject = JSONObject(),
        clientRequestId: String = java.util.UUID.randomUUID().toString(),
    ): JSONObject = withContext(Dispatchers.IO) {
        api.command(serverVehicleId, JSONObject()
            .put("vehicleId", serverVehicleId)
            .put("moduleId", serverModuleId)
            .put("method", method)
            .put("params", params)
            .put("clientRequestId", clientRequestId))
    }

    suspend fun sendCommand(
        serverVehicleId: String,
        serverModuleId: String,
        action: String,
        clientRequestId: String,
        controlKey: String? = null,
        desired: Int? = null,
    ): JSONObject {
        val params = JSONObject().put("action", action)
        if (controlKey != null) params.put("controlKey", controlKey)
        if (desired != null) params.put("desired", desired)
        return sendNamedCommand(serverVehicleId, serverModuleId, "vehicleControl", params, clientRequestId)
    }

    suspend fun getShadow(serverVehicleId: String): JSONObject = withContext(Dispatchers.IO) {
        api.shadow(serverVehicleId)
    }

    suspend fun sendShadowIntent(
        serverVehicleId: String,
        control: String,
        desired: Boolean,
        clientMutationId: String = java.util.UUID.randomUUID().toString(),
    ): JSONObject = withContext(Dispatchers.IO) {
        api.shadowIntent(serverVehicleId, JSONObject()
            .put("control", control)
            .put("desired", desired)
            .put("clientMutationId", clientMutationId))
    }

    suspend fun sendLocationCommand(serverVehicleId: String, serverModuleId: String, clientRequestId: String): JSONObject =
        withContext(Dispatchers.IO) {
            api.command(serverVehicleId, JSONObject()
                .put("vehicleId", serverVehicleId)
                .put("moduleId", serverModuleId)
                .put("method", "getLocation")
                .put("params", JSONObject())
                .put("clientRequestId", clientRequestId))
        }

    suspend fun awaitCommand(commandId: String, attempts: Int = 60): JSONObject =
        awaitCommandInternal(commandId, attempts, setOf("success", "succeeded", "completed", "failed", "error", "timeout", "offline"))

    suspend fun awaitCommandAccepted(commandId: String, attempts: Int = 60): JSONObject =
        awaitCommandInternal(commandId, attempts, setOf("success", "succeeded", "completed", "accepted", "failed", "error", "timeout", "offline"))

    private suspend fun awaitCommandInternal(commandId: String, attempts: Int, terminalStatuses: Set<String>): JSONObject =
        withContext(Dispatchers.IO) {
            var latest = api.commandStatus(commandId)
            repeat((attempts - 1).coerceAtLeast(0)) {
                val status = latest.optString("status").lowercase()
                if (status in terminalStatuses) {
                    return@withContext latest
                }
                delay(200L)
                latest = api.commandStatus(commandId)
            }
            latest
        }

    private fun LocalVehicleSnapshot.toJson(): JSONArray = JSONArray().also { vehiclesJson ->
        vehicles.forEach { vehicle ->
            val modulesForVehicle = modules.filter { it.vehicleId == vehicle.id }
            vehiclesJson.put(JSONObject()
                .put("localId", vehicle.id)
                .put("displayName", vehicle.displayName)
                .put("profileKey", vehicle.profileKey)
                .put("serverVehicleId", vehicle.serverVehicleId)
                .put("updatedAt", vehicle.updatedAt)
                .put("modules", JSONArray().also { list -> modulesForVehicle.forEach { list.put(it.toJson(this)) } }))
        }
    }

    private fun VehicleModuleEntity.toJson(snapshot: LocalVehicleSnapshot): JSONObject {
        val tbox = snapshot.tboxes.firstOrNull { it.moduleId == id }
        return JSONObject()
            .put("localId", id)
            .put("serverModuleId", serverModuleId)
            .put("type", type.name)
            .put("hardwareKey", hardwareKey)
            .put("displayName", displayName)
            .put("modelCode", modelCode)
            .put("updatedAt", updatedAt)
            .put("moduleSn", tbox?.moduleSn)
            .put("imei", tbox?.imei)
            .put("details", JSONObject().apply {
                when (type) {
                    VehicleModuleType.BIKE_LOCK -> snapshot.bikeLocks.firstOrNull { it.moduleId == id }?.let {
                        put("address", it.address); put("profile", it.profile); put("vehicleBrand", it.vehicleBrand)
                        put("vehicleModelCode", it.vehicleModelCode)
                        put("vehicleVersion", it.vehicleVersion); put("vehicleHostsUpVersion", it.vehicleHostsUpVersion)
                        put("vehiclePageKey", it.vehiclePageKey); put("vehicleImageAsset", it.vehicleImageAsset)
                        put("systemBonded", it.systemBonded); put("identityConfirmedAt", it.identityConfirmedAt)
                        put("lastSuccessfulConnectionAt", it.lastSuccessfulConnectionAt); put("lastSelectedAt", it.lastSelectedAt)
                    }
                    VehicleModuleType.TBOX -> tbox?.let {
                        put("serverDeviceId", it.serverDeviceId); put("moduleSn", it.moduleSn); put("imei", it.imei)
                        put("latitude", it.latitude); put("longitude", it.longitude); put("locationUpdatedAt", it.locationUpdatedAt)
                        put("hostProductCode", it.hostProductCode); put("hostModelCode", it.hostModelCode)
                        put("hostVersionHigh", it.hostVersionHigh); put("hostVersionLow", it.hostVersionLow)
                        put("hostModuleVersion", it.hostModuleVersion); put("hostFirmware", it.hostFirmware)
                        put("hostIdentityUpdatedAt", it.hostIdentityUpdatedAt)
                        put("statusUpdatedAt", it.statusUpdatedAt)
                        put("statusSource", it.statusSource)
                        put("poweredOn", it.poweredOn)
                        put("doorsLocked", it.doorsLocked)
                        put("tailgateOpen", it.tailgateOpen)
                    }
                    VehicleModuleType.INSTRUMENT -> snapshot.instruments.firstOrNull { it.moduleId == id }?.let {
                        put("deviceId", it.deviceId); put("wifiMac", it.wifiMac); put("bleMac", it.bleMac)
                        put("ip", it.ip); put("port", it.port); put("firmwareVersion", it.firmwareVersion); put("lastSeenAt", it.lastSeenAt)
                        put("modelCode", it.modelCode)
                    }
                }
            })
    }

    private fun parseSnapshot(accountId: String, array: JSONArray, previous: LocalVehicleSnapshot): CloudVehicleSnapshot {
        val now = System.currentTimeMillis()
        val vehicles = mutableListOf<VehicleEntity>()
        val modules = mutableListOf<VehicleModuleEntity>()
        val bikeLocks = mutableListOf<BikeLockDetailsEntity>()
        val tboxes = mutableListOf<TboxDetailsEntity>()
        val instruments = mutableListOf<InstrumentDetailsEntity>()
        val vehicleIds = hashSetOf<String>()
        val moduleIds = hashSetOf<String>()
        for (index in 0 until array.length()) {
            val value = array.getJSONObject(index)
            val vehicleId = value.optString("id").trim()
            require(vehicleId.isNotEmpty()) { "服务器返回的车辆缺少 id" }
            require(vehicleIds.add(vehicleId)) { "服务器返回了重复车辆 id" }
                val displayCode = value.optString("displayCode").trim()
            require(displayCode.isNotEmpty()) { "服务器返回的车辆缺少编号" }
            // The server snapshot replaces the local vehicle rows on every
            // sync. Preserve local-only usage metadata, otherwise the garage
            // loses "上次使用" and the next launch can no longer pick the
            // vehicle that was used last.
            val previousVehicle = previous.vehicles.firstOrNull {
                it.id == vehicleId || it.serverVehicleId == vehicleId
            }
            vehicles += VehicleEntity(
                id = vehicleId,
                accountId = accountId,
                displayCode = displayCode,
                displayName = value.optString("displayName").takeIf { it.isNotBlank() },
                profileKey = value.optString("profileKey").takeIf { it.isNotBlank() },
                createdAt = previousVehicle?.createdAt ?: now,
                updatedAt = value.optLong("updatedAt", now),
                lastUsedAt = previousVehicle?.lastUsedAt,
                serverVehicleId = vehicleId,
                syncState = "SYNCED",
                lastServerSyncAt = now,
            )
            val moduleArray = value.optJSONArray("modules") ?: JSONArray()
            for (moduleIndex in 0 until moduleArray.length()) {
                val module = moduleArray.getJSONObject(moduleIndex)
                val details = module.optJSONObject("details") ?: JSONObject()
                val moduleId = module.optString("id").trim()
                require(moduleId.isNotEmpty()) { "服务器返回的设备模块缺少 id" }
                require(moduleIds.add(moduleId)) { "服务器返回了重复设备模块 id" }
                val type = runCatching { VehicleModuleType.valueOf(module.optString("type").uppercase()) }
                    .getOrElse { throw IllegalArgumentException("服务器返回了未知设备模块类型") }
                val hardwareKey = VehicleIdentity.normalizeHardwareKey(module.optString("hardwareKey"))
                require(hardwareKey.isNotEmpty()) { "服务器返回的设备模块缺少硬件标识" }
                modules += VehicleModuleEntity(
                    id = moduleId,
                    vehicleId = vehicleId,
                    type = type,
                    hardwareKey = hardwareKey,
                    displayName = module.optString("displayName").takeIf { it.isNotBlank() },
                    modelCode = module.optString("modelCode").takeIf { it.isNotBlank() },
                    bindingState = BindingState.BOUND,
                    verifiedAt = null,
                    createdAt = now,
                    updatedAt = module.optLong("updatedAt", now),
                    serverModuleId = moduleId,
                    serverBindingState = module.optString("bindingState", "BOUND"),
                    syncState = "SYNCED",
                )
                when (type) {
                    VehicleModuleType.BIKE_LOCK -> bikeLocks += BikeLockDetailsEntity(
                        moduleId, details.optString("address", module.optString("address", module.getString("hardwareKey").substringAfter(":"))),
                        details.optString("profile", module.optString("profile", "UNSUPPORTED")),
                        details.optString("vehicleBrand").takeIf { it.isNotBlank() }, details.optIntOrNull("vehicleVersion"),
                        details.optIntOrNull("vehicleHostsUpVersion"), details.optString("vehiclePageKey").takeIf { it.isNotBlank() },
                        details.optString("vehicleImageAsset").takeIf { it.isNotBlank() }, details.optBoolean("systemBonded"),
                        details.optLongOrNull("identityConfirmedAt") ?: 0L, details.optLongOrNull("lastSuccessfulConnectionAt") ?: 0L,
                        details.optLongOrNull("lastSelectedAt") ?: 0L,
                        details.optString("vehicleModelCode", module.optString("vehicleModelCode")).takeIf { it.isNotBlank() },
                    )
                    VehicleModuleType.TBOX -> tboxes += TboxDetailsEntity(
                        moduleId, details.optString("serverDeviceId", module.optString("serverDeviceId")),
                        details.optString("moduleSn", module.optString("moduleSn")).takeIf { it.isNotBlank() },
                        details.optString("imei", module.optString("imei")).takeIf { it.isNotBlank() },
                        details.optDoubleOrNull("latitude") ?: module.optJSONObject("location")?.optDoubleOrNull("latitude"),
                        details.optDoubleOrNull("longitude") ?: module.optJSONObject("location")?.optDoubleOrNull("longitude"),
                        details.optTimestampOrNull("locationUpdatedAt") ?: module.optJSONObject("location")?.optTimestampOrNull("updatedAt"),
                        details.optString("hostProductCode", module.optString("hostProductCode")).takeIf { it.isNotBlank() },
                        details.optString("hostModelCode", module.optString("hostModelCode")).takeIf { it.isNotBlank() },
                        details.optIntOrNull("hostVersionHigh") ?: module.optIntOrNull("hostVersionHigh"),
                        details.optIntOrNull("hostVersionLow") ?: module.optIntOrNull("hostVersionLow"),
                        details.optIntOrNull("hostModuleVersion") ?: module.optIntOrNull("hostModuleVersion"),
                        details.optString("hostFirmware", module.optString("hostFirmware")).takeIf { it.isNotBlank() },
                        details.optTimestampOrNull("hostIdentityUpdatedAt") ?: module.optTimestampOrNull("hostIdentityUpdatedAt"),
                        details.optTimestampOrNull("statusUpdatedAt") ?: module.optTimestampOrNull("statusUpdatedAt"),
                        details.optString("statusSource", module.optString("statusSource")).takeIf { it.isNotBlank() },
                        details.optBooleanOrNull("poweredOn") ?: module.optBooleanOrNull("poweredOn"),
                        details.optBooleanOrNull("doorsLocked") ?: module.optBooleanOrNull("doorsLocked"),
                        details.optBooleanOrNull("tailgateOpen") ?: module.optBooleanOrNull("tailgateOpen"),                    )
                    VehicleModuleType.INSTRUMENT -> instruments += InstrumentDetailsEntity(
                        moduleId, details.optString("deviceId", module.optString("deviceId", module.getString("hardwareKey").substringAfter(":"))),
                        wifiMac = details.optString("wifiMac", module.optString("wifiMac")).takeIf { it.isNotBlank() },
                        bleMac = details.optString("bleMac", module.optString("bleMac")).takeIf { it.isNotBlank() },
                        ip = details.optString("ip").takeIf { it.isNotBlank() }, port = details.optIntOrNull("port"),
                        firmwareVersion = details.optIntOrNull("firmwareVersion"), lastSeenAt = details.optLongOrNull("lastSeenAt") ?: 0L,
                        modelCode = details.optString("modelCode", module.optString("modelCode")).takeIf { it.isNotBlank() },
                    )
                }
            }
        }
        return CloudVehicleSnapshot(vehicles, modules, bikeLocks, tboxes, instruments)
    }

    private fun JSONObject.optBooleanOrNull(key: String): Boolean? = if (!has(key) || isNull(key)) null else opt(key).let { value ->
        when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value.equals("true", true) || value == "1"
            else -> null
        }
    }

    private fun JSONObject.optIntOrNull(key: String): Int? = if (!has(key) || isNull(key)) null else optInt(key)
    private fun JSONObject.optLongOrNull(key: String): Long? = if (!has(key) || isNull(key)) null else optLong(key)
    private fun JSONObject.optDoubleOrNull(key: String): Double? = if (!has(key) || isNull(key)) null else optDouble(key).takeIf { it.isFinite() }
    private fun JSONObject.optTimestampOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return when (val value = opt(key)) {
            is Number -> value.toLong().let { if (it in 1..10_000_000_000L) it * 1000L else it }
            is String -> value.toLongOrNull()?.let { if (it in 1..10_000_000_000L) it * 1000L else it }
                ?: parseIsoTimestamp(value)
            else -> null
        }
    }

    private fun parseIsoTimestamp(value: String): Long? = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd HH:mm:ssXXX",
    ).firstNotNullOfOrNull { pattern ->
        runCatching {
            SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(value)?.time
        }.getOrNull()
    }
}

data class CloudModulePayload(
    val type: VehicleModuleType,
    val hardwareKey: String,
    val displayName: String?,
    val modelCode: String?,
    val moduleSn: String? = null,
    val imei: String? = null,
    val localId: String? = null,
    val serverModuleId: String? = null,
    val details: JSONObject? = null,
)

class CloudVehicleException(val code: String?, message: String) : IllegalStateException(message)

internal class CloudVehicleApi(private val context: Context) {
    private val client = GtHttpClient()

    fun sync(localVehicles: JSONArray): JSONArray =
        dataArray(request("POST", "/api/gt/app/vehicles/sync", JSONObject().put("vehicles", localVehicles)))

    fun list(): JSONArray = dataArray(request("GET", "/api/gt/app/vehicles"))

    fun create(firstModule: CloudModulePayload): JSONObject =
        dataObject(request("POST", "/api/gt/app/vehicles", JSONObject().put("module", firstModule.toJson())))

    fun attach(serverVehicleId: String, module: CloudModulePayload): JSONObject =
        dataObject(request("POST", "/api/gt/app/vehicles/$serverVehicleId/modules", module.toJson()))

    fun detach(serverVehicleId: String, serverModuleId: String) {
        request("DELETE", "/api/gt/app/vehicles/$serverVehicleId/modules/$serverModuleId")
    }

    fun delete(serverVehicleId: String) {
        request("DELETE", "/api/gt/app/vehicles/$serverVehicleId")
    }

    fun command(serverVehicleId: String, body: JSONObject): JSONObject =
        dataObject(request("POST", "/api/gt/app/vehicles/$serverVehicleId/commands", body))

    fun commandStatus(commandId: String): JSONObject =
        dataObject(request("GET", "/api/gt/app/commands/$commandId"))

    fun shadow(serverVehicleId: String): JSONObject =
        dataObject(request("GET", "/api/gt/app/vehicles/$serverVehicleId/shadow"))

    fun shadowIntent(serverVehicleId: String, body: JSONObject): JSONObject =
        dataObject(request("POST", "/api/gt/app/vehicles/$serverVehicleId/shadow/intent", body))

    private fun request(method: String, path: String, body: JSONObject? = null): JSONObject {
        val result = try {
            client.request(
                method = method,
                path = path,
                body = body,
                token = AccountStore.getRemoteToken(context),
                connectTimeoutMs = 8_000,
                readTimeoutMs = 12_000,
            )
        } catch (error: GtHttpException) {
            val code = if (error.code == "NOT_FOUND") "VEHICLE_NOT_FOUND" else error.code
            throw CloudVehicleException(code, error.message ?: "云端车辆请求失败")
        }
        val codeNumber = result.optInt("code", -1)
        val codeText = result.optString("code").trim()
        val ok = result.optBoolean("ok", false) || codeNumber == 0 || codeText == "0"
        if (!ok) {
            throw CloudVehicleException(
                result.optString("code").takeIf { it.isNotBlank() },
                result.optString("message").ifBlank { result.optString("error").ifBlank { "云端车辆请求失败" } },
            )
        }
        return result
    }

    private fun dataArray(result: JSONObject): JSONArray = when (val data = result.opt("data")) {
        is JSONArray -> data
        is JSONObject -> data.optJSONArray("vehicles") ?: JSONArray()
        else -> JSONArray()
    }

    private fun dataObject(result: JSONObject): JSONObject =
        result.optJSONObject("data") ?: throw CloudVehicleException(null, "服务器未返回车辆数据")

    private fun CloudModulePayload.toJson() = JSONObject()
        .put("type", type.name)
        .put("hardwareKey", hardwareKey)
        .put("displayName", displayName)
        .put("modelCode", modelCode)
        .put("moduleSn", moduleSn)
        .put("imei", imei)
        .put("localId", localId)
        .put("serverModuleId", serverModuleId)
        .put("details", details ?: JSONObject())
}
