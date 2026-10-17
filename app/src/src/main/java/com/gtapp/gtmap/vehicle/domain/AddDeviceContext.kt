package com.gtapp.gtmap.vehicle.domain

sealed interface AddDeviceContext {
    data object CreateVehicle : AddDeviceContext
    data class AttachToVehicle(val vehicleId: String) : AddDeviceContext
}
