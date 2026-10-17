package com.gtapp.gtmap.vehicle.runtime

import com.gtapp.gtmap.vehicle.domain.VehicleAggregate
import com.gtapp.gtmap.vehicle.domain.VehicleModule
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.domain.VehicleRepository
import kotlinx.coroutines.flow.firstOrNull

class VehicleTargetException(message: String) : IllegalStateException(message)

data class VehicleCoordinatorTarget(
    val vehicleId: String,
    val module: VehicleModule,
)

/** Validates coordinator targets before delegating to existing BLE/TBOX/instrument code. */
class VehicleCoordinatorTargetResolver(private val repository: VehicleRepository) {
    suspend fun requireModule(
        vehicleId: String,
        moduleId: String,
        type: VehicleModuleType,
    ): VehicleCoordinatorTarget {
        val aggregate = repository.loadAggregateOnce(vehicleId)
            ?: throw VehicleTargetException("vehicle does not exist")
        val module = aggregate.modules.firstOrNull { it.id == moduleId }
            ?: throw VehicleTargetException("module does not belong to vehicle")
        if (module.type != type) throw VehicleTargetException("module type does not match coordinator")
        return VehicleCoordinatorTarget(vehicleId, module)
    }

    suspend fun requireModule(
        accountId: String,
        vehicleId: String,
        moduleId: String,
        type: VehicleModuleType,
    ): VehicleCoordinatorTarget {
        val aggregate = repository.loadAggregateOnce(vehicleId)
            ?: throw VehicleTargetException("车辆不存在")
        if (aggregate.vehicle.accountId != accountId.trim()) {
            throw VehicleTargetException("车辆不属于当前账号")
        }
        val module = aggregate.modules.firstOrNull { it.id == moduleId }
            ?: throw VehicleTargetException("模块不属于当前车辆")
        if (module.type != type) throw VehicleTargetException("模块类型不匹配")
        return VehicleCoordinatorTarget(vehicleId, module)
    }

    suspend fun findModule(vehicleId: String, type: VehicleModuleType): VehicleCoordinatorTarget? {
        val aggregate = repository.loadAggregateOnce(vehicleId) ?: return null
        return aggregate.modules.firstOrNull { it.type == type }?.let {
            VehicleCoordinatorTarget(vehicleId, it)
        }
    }

    suspend fun requireAnyModule(vehicleId: String, type: VehicleModuleType): VehicleCoordinatorTarget =
        findModule(vehicleId, type) ?: throw VehicleTargetException("当前车辆未绑定${type.displayName()}")

    suspend fun requireAnyModule(accountId: String, vehicleId: String, type: VehicleModuleType): VehicleCoordinatorTarget {
        val aggregate = repository.loadAggregateOnce(vehicleId)
            ?: throw VehicleTargetException("车辆不存在")
        if (aggregate.vehicle.accountId != accountId.trim()) {
            throw VehicleTargetException("车辆不属于当前账号")
        }
        return aggregate.modules.firstOrNull { it.type == type }?.let {
            VehicleCoordinatorTarget(vehicleId, it)
        } ?: throw VehicleTargetException("当前车辆未绑定${type.displayName()}")
    }

    private fun VehicleModuleType.displayName(): String = when (this) {
        VehicleModuleType.BIKE_LOCK -> "蓝牙车锁"
        VehicleModuleType.TBOX -> "TBOX"
        VehicleModuleType.INSTRUMENT -> "投屏仪表"
    }

    private suspend fun VehicleRepository.loadAggregateOnce(vehicleId: String): VehicleAggregate? =
        observeVehicle(vehicleId).firstOrNull()
}
