/**
 * TBOX HTTP API。
 *
 * 边界：TBOX 设备域；禁止与车锁/仪表共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.tbox.connection.internal

import android.content.Context
import com.gtapp.gtmap.data.settings.AccountStore
import com.gtapp.gtmap.core.net.GtHttpClient
import com.gtapp.gtmap.core.net.GtHttpException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

class TboxApiException(val code: String?, message: String) : IllegalStateException(message)

/** App-facing GT API. It never exposes ThingsPanel credentials to the client. */
object TboxApi {
    private val client = GtHttpClient()

    private fun request(context: Context, method: String, path: String, body: JSONObject? = null): JSONObject {
        return try {
            client.request(
                method = method,
                path = path,
                body = body,
                token = AccountStore.getRemoteToken(context),
                connectTimeoutMs = 8_000,
                readTimeoutMs = 12_000,
                notFoundCode = "TBOX_NOT_FOUND",
            )
        } catch (error: GtHttpException) {
            throw TboxApiException(error.code, error.message ?: "4G/GPS 模块 请求失败")
        }
    }

    fun list(context: Context): List<TboxDevice> {
        val result = request(context, "GET", "/api/gt/app/devices")
        ensureSuccess(result, "设备列表加载失败")
        val data = result.optJSONArray("data") ?: result.optJSONObject("data")?.optJSONArray("devices") ?: return emptyList()
        return buildList { for (i in 0 until data.length()) {
            val item = data.getJSONObject(i)
            val sn = item.optString("moduleSn", item.optString("module_sn"))
            val imei = item.optString("moduleImei", item.optString("module_imei", item.optString("imei")))
            if (sn.isNotBlank() || imei.isNotBlank()) add(parseDevice(item))
        } }
    }

    fun bind(context: Context, imei: String): TboxDevice {
        val result = request(context, "POST", "/api/gt/app/tbox/bind", JSONObject()
            .put("imei", imei.trim()).put("moduleImei", imei.trim()))
        ensureSuccess(result, "绑定失败")
        val device = parseDevice(result.optJSONObject("data") ?: error("服务器未返回设备"))
        require(device.id.isNotBlank()) { "服务器未返回 4G/GPS 模块 标识" }
        return device.copy(imei = device.imei.ifBlank { imei.trim() })
    }

    fun unbind(context: Context, deviceId: String) {
        val result = request(context, "DELETE", "/api/gt/app/tbox/$deviceId/binding")
        ensureSuccess(result, "解绑失败")
    }

    /**
     * Reads the server-side TBOX snapshot. The endpoint combines the last
     * persisted valid location with currently available telemetry.
     */
    fun detail(context: Context, deviceId: String): TboxDevice {
        val result = request(context, "GET", "/api/gt/app/devices/$deviceId/detail")
        ensureSuccess(result, "位置加载失败")
        return parseDevice(result.optJSONObject("data") ?: error("服务器未返回 4G/GPS 模块 详情"))
    }

    fun command(context: Context, deviceId: String, method: String, params: JSONObject = JSONObject()): TboxCommandResult {
        val result = request(context, "POST", "/api/gt/app/devices/$deviceId/commands", JSONObject()
            .put("method", method)
            .put("params", params)
            .put("clientRequestId", UUID.randomUUID().toString()))
        ensureSuccess(result, "命令下发失败")
        val data = result.optJSONObject("data") ?: JSONObject()
        val commandId = data.optString("commandId").ifBlank { result.optString("commandId") }
        return TboxCommandResult(commandId, data.optString("status", "submitted"), data.optString("message", "命令已下发"))
    }

    fun commandStatus(context: Context, commandId: String): TboxCommandResult {
        val result = request(context, "GET", "/api/gt/app/commands/$commandId")
        ensureSuccess(result, "命令状态查询失败")
        val data = result.optJSONObject("data") ?: JSONObject()
        return TboxCommandResult(commandId, data.optString("status"), data.optString("message"), data.optString("deviceTime").takeIf { it.isNotBlank() }, data)
    }

    private fun ensureSuccess(result: JSONObject, fallback: String) {
        val code = result.optString("code").trim().takeIf { it.isNotBlank() }
        val ok = result.optBoolean("ok", false) ||
            result.optInt("code", Int.MIN_VALUE) in setOf(0, 200) ||
            code == "0" ||
            result.optString("status").lowercase() in setOf("ok", "success", "succeeded")
        if (!ok) {
            throw TboxApiException(code, result.optString("message").ifBlank { result.optString("error").ifBlank { fallback } })
        }
    }

    private fun parseDevice(item: JSONObject): TboxDevice {
        val sn = item.optString("moduleSn", item.optString("module_sn"))
        val imei = item.optString("moduleImei", item.optString("module_imei", item.optString("imei")))
        val location = item.optJSONObject("location") ?: item.optJSONObject("lastLocation")
        val latitude = item.doubleValue("latitude") ?: item.doubleValue("lat") ?: location?.doubleValue("latitude") ?: location?.doubleValue("lat")
        val longitude = item.doubleValue("longitude") ?: item.doubleValue("lng") ?: item.doubleValue("lon") ?: location?.doubleValue("longitude") ?: location?.doubleValue("lng") ?: location?.doubleValue("lon")
        return TboxDevice(
            id = item.optString("id"),
            moduleSn = sn,
            imei = imei,
            displayName = item.optString("displayName", item.optString("display_name", sn.ifBlank { imei })),
            online = item.optBoolean("online", item.optBoolean("platform_online")),
            lastMessageAt = item.optString("lastMessageAt", item.optString("last_message_at")).takeIf { it.isNotBlank() },
            latitude = latitude,
            longitude = longitude,
            locationUpdatedAt = parseTimestamp(
                item.opt("locationUpdatedAt") ?: item.opt("updatedAt") ?: location?.opt("updatedAt")
            ).takeIf { latitude != null && longitude != null },
            modelCode = item.optString("modelCode", item.optString("model_code")).takeIf { it.isNotBlank() },
            hostProductCode = item.optString("hostProductCode", item.optString("host_product_code")).takeIf { it.isNotBlank() },
            hostModelCode = item.optString("hostModelCode", item.optString("host_model_code")).takeIf { it.isNotBlank() },
            hostVersionHigh = item.intValue("hostVersionHigh") ?: item.intValue("host_version_high"),
            hostVersionLow = item.intValue("hostVersionLow") ?: item.intValue("host_version_low"),
            hostModuleVersion = item.intValue("hostModuleVersion") ?: item.intValue("host_module_version"),
            hostFirmware = item.optString("hostFirmware", item.optString("host_firmware")).takeIf { it.isNotBlank() },
            hostIdentityUpdatedAt = parseTimestamp(item.opt("hostIdentityUpdatedAt") ?: item.opt("host_identity_updated_at")),
            statusUpdatedAt = parseTimestamp(statusObject(item).opt("statusUpdatedAt") ?: statusObject(item).opt("updatedAt") ?: item.opt("statusUpdatedAt")),
            statusSource = statusObject(item).optString("statusSource").takeIf { it.isNotBlank() } ?: item.optString("statusSource").takeIf { it.isNotBlank() },
            bootId = statusObject(item).optString("bootId").takeIf { it.isNotBlank() } ?: item.optString("bootId").takeIf { it.isNotBlank() },
            stateSeq = statusObject(item).optLong("stateSeq").takeIf { it > 0L } ?: item.optLong("stateSeq").takeIf { it > 0L },
            appliedControls = parseAppliedControls(statusObject(item).optJSONObject("applied") ?: item.optJSONObject("applied")),
            syncFence = (statusObject(item).optLong("syncFence", 0L) ?: item.optLong("syncFence", 0L)).takeIf { it > 0L },
            syncControl = statusObject(item).optString("syncControl").takeIf { it.isNotBlank() }
                ?: item.optString("syncControl").takeIf { it.isNotBlank() },
            poweredOn = statusObject(item).booleanOrNull("powerOn") ?: statusObject(item).booleanOrNull("poweredOn"),
            doorsLocked = statusObject(item).booleanOrNull("doorsLocked") ?: statusObject(item).booleanOrNull("locked") ?: statusObject(item).booleanOrNull("lockOpened")?.let { !it },
            tailgateOpen = statusObject(item).booleanOrNull("tailgateOpen"),
        )
    }

    private fun statusObject(item: JSONObject): JSONObject {
        val direct = item.optJSONObject("deviceStatus")
            ?: item.optJSONObject("hostState")
            ?: item.optJSONObject("state")
            ?: return JSONObject()
        return direct
    }

    private fun JSONObject.booleanOrNull(key: String): Boolean? {
        // Order matters: vehicle flags live at the payload top level or in the
        // nested "state" object; parsedHostReport only carries identity/settings.
        // The old implementation read parsedHostReport first and therefore
        // dropped every power/lock update coming from hostStateChange.
        val candidates = listOf(
            this,
            optJSONObject("state"),
            optJSONObject("deviceStatus"),
            optJSONObject("parsedHostReport"),
        )
        for (root in candidates) {
            if (root == null) continue
            val value = root.opt(key)
            if (value == null || value === JSONObject.NULL) continue
            return when (value) {
                is Boolean -> value
                is Number -> value.toInt() != 0
                is String -> value.equals("true", true) || value == "1"
                else -> null
            }
        }
        return null
    }

    private fun JSONObject.intValue(key: String): Int? = if (has(key) && !isNull(key)) optInt(key).takeIf { it != 0 || optString(key) == "0" } else null

    private fun JSONObject.doubleValue(key: String): Double? = if (has(key) && !isNull(key)) optDouble(key).takeIf { it.isFinite() } else null

    private fun parseTimestamp(value: Any?): Long? = when (value) {
        is Number -> value.toLong().let { if (it in 1..10_000_000_000L) it * 1000L else it }
        is String -> value.toLongOrNull()?.let { if (it in 1..10_000_000_000L) it * 1000L else it }
            ?: listOf("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd HH:mm:ssXXX")
                .firstNotNullOfOrNull { pattern ->
                    runCatching {
                        SimpleDateFormat(pattern, Locale.US).apply {
                            isLenient = false
                            timeZone = TimeZone.getTimeZone("UTC")
                        }.parse(value)?.time
                    }.getOrNull()
                }
        else -> null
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

}
