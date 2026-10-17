package com.gtapp.gtmap.device.tbox.connection.internal

import android.content.Context
import com.gtapp.gtmap.BuildConfig
import com.gtapp.gtmap.SettingsStore
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

class TboxApiException(val code: String?, message: String) : IllegalStateException(message)

/** App-facing GT API. It never exposes ThingsPanel credentials to the client. */
object TboxApi {
    private fun request(context: Context, method: String, path: String, body: JSONObject? = null): JSONObject {
        val connection = (URL(BuildConfig.GT_API_BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 8000; readTimeout = 12000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer ${SettingsStore.getRemoteToken(context)}")
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json; charset=utf-8") }
        }
        try {
            body?.let { connection.outputStream.use { output -> output.write(it.toString().toByteArray(Charsets.UTF_8)) } }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() } }.orEmpty()
            if (text.isBlank()) {
                val code = when (status) { 401 -> "TOKEN_EXPIRED"; 403 -> "AUTH_REQUIRED"; 404 -> "TBOX_NOT_FOUND"; in 500..599 -> "SERVER_UNAVAILABLE"; else -> "EMPTY_RESPONSE" }
                throw TboxApiException(code, "服务器返回空响应（HTTP $status）")
            }
            val result = runCatching { JSONObject(text) }.getOrElse { throw TboxApiException("INVALID_RESPONSE", "服务器返回了无效响应") }
            if (status == 401) throw TboxApiException("TOKEN_EXPIRED", "登录凭证已失效")
            if (status == 403) throw TboxApiException("AUTH_REQUIRED", "当前账号无权访问")
            if (status == 404) throw TboxApiException("TBOX_NOT_FOUND", "TBOX 不存在或未绑定")
            return result
        } finally { connection.disconnect() }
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
        require(device.id.isNotBlank()) { "服务器未返回 TBOX 标识" }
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
        return parseDevice(result.optJSONObject("data") ?: error("服务器未返回 TBOX 详情"))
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
        val root = optJSONObject("parsedHostReport") ?: this
        val value = root.opt(key)
        if (value == null || value === JSONObject.NULL) return null
        return when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value.equals("true", true) || value == "1"
            else -> null
        }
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
}
