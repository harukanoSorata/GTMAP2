package com.gtapp.gtmap.vehicle.data

import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import org.json.JSONObject

/** Centralizes account-scoped vehicle container mutations with offline replay. */
class VehicleSyncCoordinator(
    private val repository: RoomVehicleRepository,
    private val cloudRepository: CloudVehicleRepository?,
) {
    suspend fun renameVehicle(accountScope: String, vehicleId: String, displayName: String?) {
        val scope = VehicleIdentity.requireAccountId(accountScope)
        val vehicle = repository.vehicleForId(vehicleId)
            ?: throw VehicleBindingException("未找到当前车辆")
        check(vehicle.accountId == scope) { "车辆不属于当前账号" }
        repository.renameVehicle(vehicleId, displayName)
        repository.enqueueVehicleMutation(
            accountId = scope,
            entityType = "VEHICLE",
            entityId = vehicleId,
            serverEntityId = vehicle.serverVehicleId,
            operation = "RENAME",
            payloadJson = JSONObject().put("displayName", displayName).toString(),
        )
        if (scope != VehicleIdentity.GUEST_ACCOUNT_ID) {
            cloudRepository?.sync(scope)
        }
    }

    suspend fun deleteVehicle(accountScope: String, vehicleId: String) {
        val scope = VehicleIdentity.requireAccountId(accountScope)
        val vehicle = repository.vehicleForId(vehicleId) ?: return
        check(vehicle.accountId == scope) { "车辆不属于当前账号" }
        repository.enqueueVehicleMutation(
            accountId = scope,
            entityType = "VEHICLE",
            entityId = vehicleId,
            serverEntityId = vehicle.serverVehicleId,
            operation = "DELETE",
        )
        repository.deleteVehicle(vehicleId)
        if (scope != VehicleIdentity.GUEST_ACCOUNT_ID) {
            cloudRepository?.sync(scope)
        }
    }
}
