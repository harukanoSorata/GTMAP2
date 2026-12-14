/**
 * TBOX 连接、状态与命令协调器。
 *
 * 边界：TBOX 设备域；禁止与车锁/仪表共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.tbox.connection.internal

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.gtapp.gtmap.SettingsStore
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/*
 * Device isolation note:
 * Bike-lock/instrument/TBOX implementations must stay independent. Shared code is
 * limited to the generic contracts in device/core; do not merge device-specific
 * protocol, adapter or state-machine logic across the three families.
 */


enum class TboxStatus { Idle, Loading, Querying, Online, Offline, CommandPending, Error }

data class TboxUiState(
    val devices: List<TboxDevice> = emptyList(),
    val status: TboxStatus = TboxStatus.Idle,
    val lastCommand: TboxCommandResult? = null,
    val error: String? = null,
    val doorsLocked: Boolean? = null,
    val poweredOn: Boolean? = null,
    val tailgateOpen: Boolean? = null,
    val statusUpdatedAt: Long? = null,
    val bootId: String? = null,
    val stateSeq: Long? = null,
    val appliedControls: Map<String, TboxControlSeq> = emptyMap(),
    val syncFence: Long? = null,
    val syncControl: String? = null,
    val communicationLogs: List<String> = emptyList(),
    val isLocationRefreshing: Boolean = false,
)

internal object TboxCoordinator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(TboxUiState())
    // The device has one MQTT command stream. Serialize APP submissions so a
    // reconnect cannot release a burst of stale commands at once.
    private val commandMutex = Mutex()
    // A binding response is authoritative for the operation that initiated it.
    // Serializing binds also prevents one request from overwriting another's UI state.
    private val bindingMutex = Mutex()
    val state: StateFlow<TboxUiState> = mutableState.asStateFlow()
    private var context: Context? = null
    @Volatile private var accountGeneration: Long = 0L
    @Volatile private var deviceListGeneration: Long = 0L

    fun initialize(value: Context) {
        if (context != null) return
        context = value.applicationContext
        mutableState.value = TboxUiState()
        val hasToken = !SettingsStore.getRemoteToken(context!!).isNullOrBlank()
        android.util.Log.i("TBOXDBG", "initialize tokenPresent=$hasToken")
        if (hasToken) refresh()
    }

    fun refresh(): Job {
        val ctx = context ?: run {
            android.util.Log.w("TBOXDBG", "refresh skipped: context=null")
            return Job().apply { complete() }
        }
        if (SettingsStore.getRemoteToken(ctx).isNullOrBlank()) {
            android.util.Log.w("TBOXDBG", "refresh skipped: token blank")
            mutableState.value = TboxUiState()
            return Job().apply { complete() }
        }
        val requestGeneration = accountGeneration
        val requestListGeneration = deviceListGeneration
        return scope.launch(Dispatchers.IO) {
            runCatching { TboxApi.list(ctx) }.onSuccess { devices ->
                android.util.Log.i("TBOXDBG", "list ok n=${devices.size} power=${devices.firstOrNull()?.poweredOn} lock=${devices.firstOrNull()?.doorsLocked}")
                if (requestGeneration != accountGeneration || requestListGeneration != deviceListGeneration) return@onSuccess
                mutableState.value = uiStateFromDevices(devices)
            }.onFailure { error ->
                android.util.Log.e("TBOXDBG", "list failed: ${error.message}", error)
                if (requestGeneration == accountGeneration) {
                    mutableState.value = mutableState.value.copy(status = TboxStatus.Error, error = error.message ?: "4G/GPS 模块 加载失败")
                }
            }
        }
    }

    /** Clears the previous account's in-memory devices before loading the new account. */
    fun resetForAccount() {
        accountGeneration += 1L
        deviceListGeneration += 1L
        mutableState.value = TboxUiState()
        context?.let { if (!SettingsStore.getRemoteToken(it).isNullOrBlank()) refresh() }
    }

    fun bind(imei: String) {
        if (context == null) return
        scope.launch { bindAwait(imei) }
    }

    /**
     * Binds one IMEI and returns that request's result directly.
     *
     * Callers must not infer success from a later list refresh: refreshes may be
     * delayed or may have started before this binding was committed.
     */
    suspend fun bindAwait(imei: String): Result<TboxDevice> {
        val ctx = context ?: return Result.failure(IllegalStateException("4G/GPS 模块 尚未初始化"))
        val requestGeneration = accountGeneration
        deviceListGeneration += 1L
        mutableState.value = mutableState.value.copy(status = TboxStatus.Loading, error = null)

        return withContext(Dispatchers.IO) {
            bindingMutex.withLock {
                val result = runCatching { TboxApi.bind(ctx, imei) }
                if (requestGeneration != accountGeneration) {
                    return@withLock Result.failure(IllegalStateException("账号已切换，4G/GPS 模块 绑定已取消"))
                }
                result.onSuccess { device ->
                    val devices = (mutableState.value.devices.filterNot { it.id == device.id } + device)
                    mutableState.value = mutableState.value.copy(
                        devices = devices,
                        status = if (device.online) TboxStatus.Online else TboxStatus.Offline,
                        error = null,
                    )
                    refresh()
                }.onFailure { error ->
                    mutableState.value = mutableState.value.copy(
                        status = TboxStatus.Error,
                        error = error.message ?: "绑定失败",
                    )
                }
                result
            }
        }
    }

    fun unbind(deviceId: String) {
        val ctx = context ?: return
        scope.launch(Dispatchers.IO) {
            runCatching { TboxApi.unbind(ctx, deviceId) }
                .onSuccess {
                    deviceListGeneration += 1L
                    refresh()
                }
                .onFailure { error ->
                    mutableState.value = mutableState.value.copy(status = TboxStatus.Error, error = error.message ?: "解绑失败")
                }
        }
    }

    /** Sends a command to an explicit server device. The legacy send() remains for old screens. */
    fun sendToDevice(deviceId: String, method: String, params: org.json.JSONObject = org.json.JSONObject()): Job {
        val ctx = context ?: return Job().apply { complete() }
        val device = mutableState.value.devices.firstOrNull { it.id == deviceId }
            ?: return Job().apply { complete() }
        return scope.launch(Dispatchers.IO) {
            sendToDeviceAwait(device.id, method, params)
        }
    }

    /** Executes a command and completes only after the server/device reply. */
    suspend fun sendToDeviceAwait(
        deviceId: String,
        method: String,
        params: org.json.JSONObject = org.json.JSONObject(),
    ): Result<TboxCommandResult> = runCatching {
        val ctx = context ?: error("4G/GPS 模块 尚未初始化")
        val device = mutableState.value.devices.firstOrNull { it.id == deviceId }
        commandMutex.withLock {
            val result = runCatching {
                    val submitted = TboxApi.command(ctx, deviceId, method, params)
                    require(submitted.commandId.isNotBlank()) { "服务器未返回命令编号" }
                    updateForDevice(deviceId) { it.copy(
                        status = TboxStatus.CommandPending,
                        lastCommand = submitted,
                        error = null,
                        communicationLogs = (mutableState.value.communicationLogs + "${params.optString("action").ifBlank { method }}: 命令已发送，等待回执").takeLast(40)
                    ) }
                    var result = submitted
                    for (attempt in 0 until 10) {
                        delay(200L)
                        result = TboxApi.commandStatus(ctx, submitted.commandId)
                        if (result.status.lowercase() in TERMINAL_STATUSES) break
                    }
                    result
                }.onSuccess { result ->
                    val action = params.optString("action").ifBlank { method }
                    val data = result.data
                    val success = result.status.lowercase() in SUCCESS_STATUSES
                    val next = mutableState.value.copy(
                        status = if (success) TboxStatus.Online else TboxStatus.Error,
                        lastCommand = result,
                        error = if (success) null else result.message.ifBlank { "4G/GPS 模块 命令未成功" },
                        communicationLogs = (mutableState.value.communicationLogs + "$action: ${if (success) "收到执行回执" else "回执失败（${result.message.ifBlank { result.status }}）"}").takeLast(40)
                    )
                    updateForDevice(deviceId) { applyVehicleState(next, action, data) }
                }.onFailure { error -> updateForDevice(deviceId) { it.copy(status = TboxStatus.Error, error = error.message ?: "命令下发失败") } }
            result.getOrThrow()
        }
    }

    /** Location query scoped to one vehicle's TBOX module. */
    fun refreshLocationForDevice(deviceId: String): Job {
        if (context == null || mutableState.value.devices.none { it.id == deviceId }) {
            return Job().apply { complete() }
        }
        return scope.launch(Dispatchers.IO) {
            refreshLocationForDeviceAwait(deviceId)
        }
    }

    /**
     * Reads the location currently held by the server. A device query is only
     * issued when the server has no valid position yet, so a normal refresh
     * does not unnecessarily wait for an MQTT round trip.
     */
    suspend fun refreshLocationForDeviceAwait(deviceId: String): Result<TboxDevice> {
        fun publish(updated: TboxDevice) {
            val devices = mutableState.value.devices
            val next = if (devices.any { it.id.equals(updated.id, ignoreCase = true) }) {
                devices.map { if (it.id.equals(updated.id, ignoreCase = true)) updated else it }
            } else {
                // A vehicle container can know the TBOX before the legacy
                // account-wide device list has loaded. Publish the fresh
                // server snapshot so the UI can bind it by IMEI/SN/id.
                devices + updated
            }
            mutableState.value = mutableState.value.copy(devices = next, error = null)
        }
        return runCatching {
            val ctx = context ?: error("4G/GPS 模块 尚未初始化")
            val device = mutableState.value.devices.firstOrNull { it.id == deviceId }
            mutableState.value = mutableState.value.copy(isLocationRefreshing = true, error = null)
            val serverDevice = withContext(Dispatchers.IO) { TboxApi.detail(ctx, deviceId) }
            if (serverDevice.latitude != null && serverDevice.longitude != null) {
                val updated = (device ?: serverDevice).copy(
                    online = serverDevice.online,
                    lastMessageAt = serverDevice.lastMessageAt ?: device?.lastMessageAt,
                    latitude = serverDevice.latitude,
                    longitude = serverDevice.longitude,
                    // A client receive time is not a device measurement time.
                    // Preserve the previous timestamp when the server has no
                    // authoritative timestamp yet.
                    locationUpdatedAt = serverDevice.locationUpdatedAt ?: device?.locationUpdatedAt,
                )
                publish(updated)
                return@runCatching updated
            }
            val result = withContext(Dispatchers.IO) {
                val submitted = TboxApi.command(ctx, deviceId, "getLocation")
                require(submitted.commandId.isNotBlank()) { "服务器未返回位置查询编号" }
                var result = submitted
                for (attempt in 0 until 10) {
                    delay(250L)
                    result = TboxApi.commandStatus(ctx, submitted.commandId)
                    if (result.status.lowercase() in setOf("success", "succeeded", "completed", "failed", "timeout")) break
                }
                result
            }
            val location = result.data?.optJSONObject("location") ?: result.data
            val latitude = location?.doubleValue("latitude") ?: location?.doubleValue("lat")
            val longitude = location?.doubleValue("longitude") ?: location?.doubleValue("lng") ?: location?.doubleValue("lon")
            val updatedAt = parseTimestamp(
                result.data?.opt("updatedAt")
                    ?: result.data?.optJSONObject("location")?.opt("updatedAt")
            )
            if (latitude != null && longitude != null) {
                val updated = (device ?: serverDevice).copy(
                    latitude = latitude,
                    longitude = longitude,
                    locationUpdatedAt = updatedAt ?: device?.locationUpdatedAt ?: serverDevice.locationUpdatedAt,
                )
                publish(updated)
                mutableState.value = mutableState.value.copy(lastCommand = result)
                return@runCatching updated
            }

            // The device ack only updates the server's device asset; the
            // command-status payload itself does not carry latitude/longitude.
            // Re-read the device detail after the ack so the server-persisted
            // location is not lost.
            val refreshed = withContext(Dispatchers.IO) {
                repeat(5) {
                    val candidate = runCatching { TboxApi.detail(ctx, deviceId) }.getOrNull()
                    if (candidate?.latitude != null && candidate.longitude != null) {
                        return@withContext candidate
                    }
                    delay(200L)
                }
                null
            }
            val refreshedDevice = refreshed ?: error("4G/GPS 模块 未返回有效位置")
            val updated = (device ?: refreshedDevice).copy(
                latitude = refreshedDevice.latitude,
                longitude = refreshedDevice.longitude,
                locationUpdatedAt = refreshedDevice.locationUpdatedAt
                    ?: device?.locationUpdatedAt
                    ?: serverDevice.locationUpdatedAt,
            )
            publish(updated)
            mutableState.value = mutableState.value.copy(lastCommand = result)
            updated
        }.onFailure { error ->
            updateForDevice(deviceId) { it.copy(error = error.message ?: "位置查询失败") }
        }.also {
            mutableState.value = mutableState.value.copy(isLocationRefreshing = false)
        }
    }

    /** Explicit vehicle-targeted operations must not overwrite another active vehicle's UI state. */
    /** Applies a device command/query response to the device's state + identity. */
    fun applyResponse(deviceId: String, response: org.json.JSONObject) {
        val payload = response.optJSONObject("data") ?: response
        updateVehicleState(deviceId, payload)
        val parsed = payload.optJSONObject("parsedHostReport") ?: return
        val model = parsed.optString("modelCode").takeIf { it.isNotBlank() && it != "null" }
        val product = parsed.optString("productCode").takeIf { it.isNotBlank() && it != "null" }
        val high = if (parsed.has("hostVersionHigh") && !parsed.isNull("hostVersionHigh")) parsed.optInt("hostVersionHigh") else null
        val low = if (parsed.has("hostVersionLow") && !parsed.isNull("hostVersionLow")) parsed.optInt("hostVersionLow") else null
        if (model == null && product == null && high == null && low == null) return
        val next = mutableState.value.devices.map { device ->
            if (!device.id.equals(deviceId, ignoreCase = true)) device
            else device.copy(
                hostModelCode = model ?: device.hostModelCode,
                hostProductCode = product ?: device.hostProductCode,
                hostVersionHigh = high ?: device.hostVersionHigh,
                hostVersionLow = low ?: device.hostVersionLow,
            )
        }
        mutableState.value = mutableState.value.copy(devices = next)
    }

    /**
     * Applies a server-pushed device status snapshot. Stale pushes (older than
     * the currently displayed statusUpdatedAt) are ignored.
     */
    fun applyStatusPush(deviceId: String, status: org.json.JSONObject, statusUpdatedAtMs: Long?) {
        val current = mutableState.value.devices.firstOrNull { it.id.equals(deviceId, ignoreCase = true) } ?: return
        val incoming = statusUpdatedAtMs ?: status.optLong("statusUpdatedAt").takeIf { it > 0L }
        if (incoming != null && current.statusUpdatedAt != null && incoming <= current.statusUpdatedAt) {
            android.util.Log.i("TBOXDBG", "push stale incoming=$incoming current=${current.statusUpdatedAt}")
            return
        }
        val incomingBootId = status.optString("bootId").takeIf { it.isNotBlank() }
        val incomingStateSeq = status.optLong("stateSeq").takeIf { it > 0L }
        val incomingApplied = parseAppliedControls(status.optJSONObject("applied"))
        val incomingSyncFence = status.optLong("syncFence", 0L).takeIf { it > 0L }
        val incomingSyncControl = status.optString("syncControl").takeIf { it.isNotBlank() }
        if (incomingBootId != null && incomingStateSeq != null &&
            incomingBootId == current.bootId && current.stateSeq != null &&
            incomingStateSeq <= current.stateSeq
        ) {
            android.util.Log.i("TBOXDBG", "push stale seq=$incomingStateSeq current=${current.stateSeq}")
            return
        }
        val powered = status.boolOrNull("powerOn") ?: status.boolOrNull("poweredOn") ?: current.poweredOn
        val locked = status.boolOrNull("doorsLocked") ?: status.boolOrNull("locked")
            ?: status.boolOrNull("lockOpened")?.let { !it } ?: current.doorsLocked
        val next = mutableState.value.devices.map { device ->
            if (!device.id.equals(deviceId, ignoreCase = true)) device
            else device.copy(
                poweredOn = powered,
                doorsLocked = locked,
                tailgateOpen = status.boolOrNull("tailgateOpen") ?: device.tailgateOpen,
                statusUpdatedAt = incoming ?: device.statusUpdatedAt,
                bootId = incomingBootId ?: device.bootId,
                stateSeq = incomingStateSeq ?: device.stateSeq,
                appliedControls = if (incomingApplied.isNotEmpty()) incomingApplied else device.appliedControls,
                syncFence = incomingSyncFence ?: device.syncFence,
                syncControl = incomingSyncControl ?: device.syncControl,
            )
        }
        mutableState.value = uiStateFromDevices(next)
        android.util.Log.i("TBOXDBG", "push applied device=$deviceId power=$powered lock=$locked ts=$incoming")
    }

    private fun org.json.JSONObject.boolOrNull(key: String): Boolean? {
        val roots = listOf(this, optJSONObject("state"), optJSONObject("parsedHostReport"))
        for (root in roots) {
            if (root == null || !root.has(key) || root.isNull(key)) continue
            return when (val value = root.opt(key)) {
                is Boolean -> value
                is Number -> value.toInt() != 0
                is String -> value.equals("true", true) || value == "1"
                else -> null
            }
        }
        return null
    }

    fun updateVehicleState(deviceId: String, data: org.json.JSONObject) {
        updateForDevice(deviceId) {
            applyVehicleState(it, "queryhoststatus", data).copy(status = TboxStatus.Online, error = null)
        }
    }

    private fun updateForDevice(deviceId: String, transform: (TboxUiState) -> TboxUiState) {
        if (mutableState.value.devices.any { it.id.equals(deviceId, ignoreCase = true) }) {
            mutableState.value = transform(mutableState.value)
        }
    }

    private fun org.json.JSONObject.doubleValue(key: String): Double? = if (has(key) && !isNull(key)) optDouble(key).takeIf { it.isFinite() } else null

    private fun parseTimestamp(value: Any?): Long? {
        when (value) {
            is Number -> return value.toLong().let { if (kotlin.math.abs(it) < 100_000_000_000L) it * 1000L else it }
            is String -> {
                val text = value.trim()
                if (text.isEmpty()) return null
                text.toLongOrNull()?.let { return if (kotlin.math.abs(it) < 100_000_000_000L) it * 1000L else it }
                val patterns = listOf(
                    "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                    "yyyy-MM-dd'T'HH:mm:ssXXX",
                    "yyyy-MM-dd HH:mm:ssXXX",
                )
                for (pattern in patterns) {
                    val parsed = runCatching {
                        SimpleDateFormat(pattern, Locale.US).apply {
                            isLenient = false
                            timeZone = TimeZone.getTimeZone("UTC")
                        }.parse(text)?.time
                    }.getOrNull()
                    if (parsed != null) return parsed
                }
            }
        }
        return null
    }

        private fun uiStateFromDevices(devices: List<TboxDevice>): TboxUiState {
        val latest = devices.filter { it.statusUpdatedAt != null }
            .maxByOrNull { it.statusUpdatedAt ?: 0L }
            ?: devices.lastOrNull()
        return TboxUiState(
            devices = devices,
            status = if (devices.any(TboxDevice::online)) TboxStatus.Online else TboxStatus.Offline,
            doorsLocked = latest?.doorsLocked,
            poweredOn = latest?.poweredOn,
            tailgateOpen = latest?.tailgateOpen,
            statusUpdatedAt = latest?.statusUpdatedAt,
            bootId = latest?.bootId,
            stateSeq = latest?.stateSeq,
            appliedControls = latest?.appliedControls ?: emptyMap(),
            syncFence = latest?.syncFence,
            syncControl = latest?.syncControl,
        )
    }

    private fun applyVehicleState(state: TboxUiState, action: String, data: org.json.JSONObject?): TboxUiState {
        // parsedHostReport only carries host identity (model/version); the real
        // vehicle flags live in state/vehicleState. Mixing them made every
        // query response look like "no state change".
        val source = data?.optJSONObject("state")
            ?: data?.optJSONObject("vehicleState")
            ?: data?.optJSONObject("parsedHostReport")
            ?: data
        val incomingBootId = data?.optString("bootId")?.takeIf { it.isNotBlank() }
        val incomingStateSeq = data?.optLong("stateSeq")?.takeIf { it > 0L }
        val incomingApplied = parseAppliedControls(data?.optJSONObject("applied"))
        val incomingSyncFence = data?.optLong("syncFence", 0L)?.takeIf { it > 0L }
        val incomingSyncControl = data?.optString("syncControl")?.takeIf { it.isNotBlank() }
        val incomingTime = data?.opt("statusUpdatedAt")?.let(::parseTimestamp)
            ?: data?.opt("updatedAt")?.let(::parseTimestamp)
        if (incomingTime != null && state.statusUpdatedAt != null && incomingTime < state.statusUpdatedAt!!) {
            return state
        }
        var next = state
        source?.optBooleanValue("doorsLocked")?.let { next = next.copy(doorsLocked = it) }
        source?.optBooleanValue("locked")?.let { next = next.copy(doorsLocked = it) }
        source?.optBooleanValue("lockOpened")?.let { next = next.copy(doorsLocked = !it) }
        source?.optBooleanValue("poweredOn")?.let { next = next.copy(poweredOn = it) }
        source?.optBooleanValue("powerOn")?.let { next = next.copy(poweredOn = it) }
        source?.optBooleanValue("tailgateOpen")?.let { next = next.copy(tailgateOpen = it) }
        if (incomingBootId != null || incomingStateSeq != null || incomingApplied.isNotEmpty()) {
            next = next.copy(
                bootId = incomingBootId ?: state.bootId,
                stateSeq = incomingStateSeq ?: state.stateSeq,
                appliedControls = if (incomingApplied.isNotEmpty()) incomingApplied else state.appliedControls,
                syncFence = incomingSyncFence ?: state.syncFence,
                syncControl = incomingSyncControl ?: state.syncControl,
            )
        }
        if (next.poweredOn != state.poweredOn || next.doorsLocked != state.doorsLocked || next.tailgateOpen != state.tailgateOpen) {
            next = next.copy(statusUpdatedAt = incomingTime ?: System.currentTimeMillis())
        }
        return when (action.lowercase()) {
            "lock" -> next.copy(doorsLocked = true, statusUpdatedAt = System.currentTimeMillis())
            "unlock" -> next.copy(doorsLocked = false, statusUpdatedAt = System.currentTimeMillis())
            "poweron" -> next.copy(poweredOn = true, statusUpdatedAt = System.currentTimeMillis())
            "poweroff" -> next.copy(poweredOn = false, statusUpdatedAt = System.currentTimeMillis())
            "opentrunk" -> next.copy(tailgateOpen = true, statusUpdatedAt = System.currentTimeMillis())
            else -> next
        }
    }
private fun parseAppliedControls(value: org.json.JSONObject?): Map<String, TboxControlSeq> {
    if (value == null) return emptyMap()
    val out = mutableMapOf<String, TboxControlSeq>()
    val keys = value.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        val item = value.optJSONObject(key) ?: continue
        val seq = item.optLong("seq", 0L)
        if (seq > 0L) out[key] = TboxControlSeq(seq)
    }
    return out
}

private fun org.json.JSONObject.optBooleanValue(key: String): Boolean? =
        if (!has(key) || isNull(key)) null else when (val value = opt(key)) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value.equals("true", true) || value == "1"
            else -> null
        }

    private val TERMINAL_STATUSES = setOf("success", "succeeded", "completed", "accepted", "failed", "timeout", "error")
    private val SUCCESS_STATUSES = setOf("success", "succeeded", "completed", "accepted")
}


data class TboxDevice(
    val id: String,
    val moduleSn: String,
    val displayName: String,
    val online: Boolean = false,
    val lastMessageAt: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationUpdatedAt: Long? = null,
    val modelCode: String? = null,
    /** Hardware identity used for server binding; SN remains metadata only. */
    val imei: String = "",
    val hostProductCode: String? = null,
    val hostModelCode: String? = null,
    val hostVersionHigh: Int? = null,
    val hostVersionLow: Int? = null,
    val hostModuleVersion: Int? = null,
    val hostFirmware: String? = null,
    val hostIdentityUpdatedAt: Long? = null,
    val statusUpdatedAt: Long? = null,
    val statusSource: String? = null,
    val poweredOn: Boolean? = null,
    val doorsLocked: Boolean? = null,
    val tailgateOpen: Boolean? = null,
    val bootId: String? = null,
    val stateSeq: Long? = null,
    val appliedControls: Map<String, TboxControlSeq> = emptyMap(),
    val syncFence: Long? = null,
    val syncControl: String? = null,
)

data class TboxControlSeq(
    val seq: Long = 0L,
)

data class TboxCommandResult(
    val commandId: String,
    val status: String,
    val message: String = "",
    val deviceTime: String? = null,
    val data: org.json.JSONObject? = null
)

