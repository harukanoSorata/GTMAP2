package com.gtapp.gtmap.vehicle.cloud

import android.content.Context
import com.gtapp.gtmap.data.settings.AccountStore
import com.gtapp.gtmap.core.net.GtHttpClient
import com.gtapp.gtmap.core.net.GtHttpException
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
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
