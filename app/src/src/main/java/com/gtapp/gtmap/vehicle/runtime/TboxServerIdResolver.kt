package com.gtapp.gtmap.vehicle.runtime

import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import com.gtapp.gtmap.vehicle.domain.VehicleAggregate
import com.gtapp.gtmap.vehicle.domain.VehicleModule
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.domain.VehicleRepository
import kotlinx.coroutines.flow.firstOrNull

data class ResolvedTboxServerIds(
    val serverVehicleId: String,
    val serverModuleId: String,
)

/**
 * Resolves server-backed IDs for a selected vehicle's TBOX module. When the
 * local snapshot is still local-only, this performs one reconciliation sync and
 * then refuses to fall back to local UUIDs.
 */
suspend fun resolveServerTboxIds(
    repository: VehicleRepository,
    cloudRepository: CloudVehicleRepository,
    accountId: String,
    vehicleId: String,
): Result<ResolvedTboxServerIds> = runCatching {
    var aggregate = repository.observeVehicle(vehicleId).firstOrNull()
        ?: throw VehicleTargetException("车辆不存在")
    var module = aggregate.modules.firstOrNull { it.type == VehicleModuleType.TBOX }
        ?: throw VehicleTargetException("当前车辆未绑定 TBOX")
    if (aggregate.vehicle.serverVehicleId.isNullOrBlank() || module.serverModuleId.isNullOrBlank()) {
        val syncResult = cloudRepository.sync(accountId)
        check(syncResult.isSuccess) { syncResult.exceptionOrNull()?.message ?: "TBOX 云端同步失败" }
        aggregate = repository.observeVehicle(vehicleId).firstOrNull()
            ?: throw VehicleTargetException("车辆不存在")
        module = aggregate.modules.firstOrNull { it.type == VehicleModuleType.TBOX }
            ?: throw VehicleTargetException("当前车辆未绑定 TBOX")
    }
    val serverVehicleId = aggregate.vehicle.serverVehicleId?.takeIf { it.isNotBlank() }
    val serverModuleId = module.serverModuleId?.takeIf { it.isNotBlank() }
    if (serverVehicleId == null || serverModuleId == null) {
        throw VehicleTargetException("TBOX 云端未同步，请重新扫码绑定")
    }
    ResolvedTboxServerIds(serverVehicleId, serverModuleId)
}