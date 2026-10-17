package com.gtapp.gtmap.device.tbox.connection

import com.gtapp.gtmap.device.tbox.connection.internal.TboxCoordinator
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

/** Routes TBOX operations through a module owned by the selected vehicle. */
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
            val deviceId = runCatching { resolveDeviceId(target) }.getOrNull()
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
                    final.optString("message").ifBlank { "TBOX 位置查询失败" }
                }
            }
            cloudRepository.sync(accountId)
            deviceId?.let { TboxCoordinator.refreshLocationForDeviceAwait(it).getOrThrow() }
        }

    suspend fun queryIdentity(accountId: String, vehicleId: String): Result<String> = query(accountId, vehicleId, "queryDeviceIdentity")

    suspend fun queryHostStatus(accountId: String, vehicleId: String): Result<String> = query(accountId, vehicleId, "queryHostStatus")

    suspend fun queryHostSettings(accountId: String, vehicleId: String): Result<String> = query(accountId, vehicleId, "queryHostSettings")

    suspend fun queryHostFirmware(accountId: String, vehicleId: String): Result<String> = query(accountId, vehicleId, "queryHostFirmware")

    suspend fun queryTpms(accountId: String, vehicleId: String): Result<String> = query(accountId, vehicleId, "queryTpms")

    suspend fun setHostSetting(accountId: String, vehicleId: String, command: Int, value: Int): Result<Unit> = runCatching {
        val method = when (command) {
            0x31 -> "setShakeLevel"
            0x32 -> "setAutoSensingLevel"
            0x33 -> "setAlarm"
            0x36 -> "setAutoLock"
            0x37 -> "setLeavePowerOff"
            0x38 -> "setVibrationScan"
            else -> error("当前 TBOX 设置项暂不支持")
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
        val attempts = if (method.startsWith("query", ignoreCase = true)) 40 else 10
        val final = commandId?.let { cloudRepository.awaitCommand(it, attempts) } ?: submitted
        val status = final.optString("status", "submitted").lowercase()
        check(status in setOf("success", "succeeded", "completed")) {
            final.optString("message").ifBlank { "TBOX 命令未成功（$status）" }
        }
        return final
    }

    private suspend fun resolveDeviceId(target: VehicleCoordinatorTarget): String {
        repository.tboxServerDeviceId(target.module.id)?.let { return it }
        target.module.hardwareKey.substringAfter("TBOX_ID:", "").takeIf { it.isNotBlank() }?.let { return it }
        val hardwareKey = target.module.hardwareKey
        val imei = hardwareKey.substringAfter("TBOX_IMEI:", "").takeIf { it.isNotBlank() }
        val sn = hardwareKey.substringAfter("TBOX_SN:", "").takeIf { it.isNotBlank() }
        if (imei == null && sn == null) throw VehicleTargetException("当前车辆的 TBOX 缺少服务器设备标识")
        fun findLoaded(): String? = TboxCoordinator.state.value.devices.firstOrNull { device ->
            (imei != null && device.imei == imei) ||
                (sn != null && device.moduleSn.equals(sn, ignoreCase = true))
        }?.id
        findLoaded()?.let { return it }
        withTimeoutOrNull(5_000L) { TboxCoordinator.refresh().join() }
        return findLoaded() ?: throw VehicleTargetException("当前车辆的 TBOX 尚未加载")
    }
}
