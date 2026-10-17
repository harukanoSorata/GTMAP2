package com.gtapp.gtmap.vehicle.runtime

import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.domain.VehicleRepository

/** Small target-aware facades. Protocol/session behavior remains in the existing coordinators. */
class BikeLockModuleRuntimeAdapter(
    private val repository: VehicleRepository,
) {
    suspend fun resolve(vehicleId: String): VehicleCoordinatorTarget =
        VehicleCoordinatorTargetResolver(repository).requireAnyModule(vehicleId, VehicleModuleType.BIKE_LOCK)

    suspend fun resolve(accountId: String, vehicleId: String): VehicleCoordinatorTarget =
        VehicleCoordinatorTargetResolver(repository).requireAnyModule(accountId, vehicleId, VehicleModuleType.BIKE_LOCK)

    suspend fun isTarget(vehicleId: String, address: String): Boolean {
        val target = resolve(vehicleId)
        return target.module.hardwareKey == "BIKE_LOCK:${address.trim().uppercase()}"
    }
}

class InstrumentModuleRuntimeAdapter(private val repository: VehicleRepository) {
    suspend fun resolve(vehicleId: String): VehicleCoordinatorTarget =
        VehicleCoordinatorTargetResolver(repository).requireAnyModule(vehicleId, VehicleModuleType.INSTRUMENT)

    suspend fun resolve(accountId: String, vehicleId: String): VehicleCoordinatorTarget =
        VehicleCoordinatorTargetResolver(repository).requireAnyModule(accountId, vehicleId, VehicleModuleType.INSTRUMENT)
}
