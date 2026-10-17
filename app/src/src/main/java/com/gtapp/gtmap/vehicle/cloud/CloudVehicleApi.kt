package com.gtapp.gtmap.vehicle.cloud

import android.content.Context
import com.gtapp.gtmap.BuildConfig
import com.gtapp.gtmap.SettingsStore
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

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

    private fun request(method: String, path: String, body: JSONObject? = null): JSONObject {
        val connection = (URL(BuildConfig.GT_API_BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer ${SettingsStore.getRemoteToken(context)}")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            body?.let { value ->
                connection.outputStream.use { it.write(value.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() } }.orEmpty()
            if (text.isBlank()) {
                val code = when (status) {
                    401 -> "TOKEN_EXPIRED"
                    403 -> "AUTH_REQUIRED"
                    404 -> "VEHICLE_NOT_FOUND"
                    in 500..599 -> "SERVER_UNAVAILABLE"
                    else -> "EMPTY_RESPONSE"
                }
                throw CloudVehicleException(code, "服务器返回空响应（HTTP $status）")
            }
            val result = runCatching { JSONObject(text) }.getOrElse {
                throw CloudVehicleException(if (status in 500..599) "SERVER_UNAVAILABLE" else "INVALID_RESPONSE", "服务器返回了无效响应")
            }
            if (status == 401) throw CloudVehicleException("TOKEN_EXPIRED", "登录凭证已失效")
            if (status == 403) throw CloudVehicleException("AUTH_REQUIRED", "当前账号无权访问")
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
        } finally {
            connection.disconnect()
        }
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
