package com.gtapp.gtmap.vehicle.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VehicleLocation(val latitude: Double, val longitude: Double, val receivedAt: Long)

data class ModuleRuntimeState(
    val connected: Boolean = false,
    val online: Boolean = false,
    val lastError: String? = null,
    val receivedAt: Long? = null,
)

data class VehicleRuntimeState(
    val vehicleId: String,
    val moduleStates: Map<String, ModuleRuntimeState> = emptyMap(),
    val doorsLocked: Boolean? = null,
    val poweredOn: Boolean? = null,
    val tailgateOpen: Boolean? = null,
    val location: VehicleLocation? = null,
    val receivedAt: Long? = null,
)

/** In-memory runtime state keyed by vehicle. Nothing from this class is persisted. */
class VehicleRuntimeStateStore {
    private val states = MutableStateFlow<Map<String, VehicleRuntimeState>>(emptyMap())
    val state: StateFlow<Map<String, VehicleRuntimeState>> = states.asStateFlow()

    fun update(vehicleId: String, transform: (VehicleRuntimeState) -> VehicleRuntimeState) {
        val current = states.value[vehicleId] ?: VehicleRuntimeState(vehicleId)
        states.value = states.value + (vehicleId to transform(current))
    }

    fun clearVehicle(vehicleId: String) {
        states.value = states.value - vehicleId
    }

    fun clear() {
        states.value = emptyMap()
    }
}
