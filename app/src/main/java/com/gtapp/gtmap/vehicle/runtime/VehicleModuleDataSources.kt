package com.gtapp.gtmap.vehicle.runtime

import com.gtapp.gtmap.vehicle.domain.VehicleModuleType

/** Read-only bridge contracts for the existing coordinators. Implementations come in phase two. */
data class VehicleModuleSnapshot(
    val type: VehicleModuleType,
    val hardwareKey: String,
    val displayName: String? = null,
    val modelCode: String? = null,
)

interface BikeLockModuleDataSource {
    suspend fun readSavedModules(): List<VehicleModuleSnapshot>
}

interface TboxModuleDataSource {
    suspend fun readSavedModules(): List<VehicleModuleSnapshot>
}

interface InstrumentModuleDataSource {
    suspend fun readSavedModules(): List<VehicleModuleSnapshot>
}
