package com.gtapp.gtmap.device.core

sealed interface DeviceBindingResult {
    data class Bound(
        val record: DeviceBindingRecord,
    ) : DeviceBindingResult

    data class AlreadyBound(
        val record: DeviceBindingRecord,
    ) : DeviceBindingResult

    data class Conflict(
        val identity: DeviceIdentity,
        val owningVehicleId: String? = null,
        val owningVehicleCode: String? = null,
        val error: DeviceError,
    ) : DeviceBindingResult

    data class Failed(
        val identity: DeviceIdentity?,
        val error: DeviceError,
    ) : DeviceBindingResult

    data object Cancelled : DeviceBindingResult
}
