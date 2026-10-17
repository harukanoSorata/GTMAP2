package com.gtapp.gtmap.device.core

/** Explicit target for a connection; no product may resolve a global active device here. */
data class DeviceConnectionTarget(
    val identity: DeviceIdentity,
    val accountId: String? = null,
    val vehicleId: String? = null,
    val moduleId: String? = null,
    val allowReconnect: Boolean = true,
) {
    init {
        accountId?.let { require(it.isNotBlank()) { "accountId must not be blank" } }
        vehicleId?.let { require(it.isNotBlank()) { "vehicleId must not be blank" } }
        moduleId?.let { require(it.isNotBlank()) { "moduleId must not be blank" } }
    }

    fun requireVehicleScope(): DeviceConnectionTarget {
        require(!vehicleId.isNullOrBlank()) { "vehicleId is required for a vehicle-scoped connection" }
        require(!moduleId.isNullOrBlank()) { "moduleId is required for a vehicle-scoped connection" }
        return this
    }

    fun normalized(): DeviceConnectionTarget = copy(
        identity = identity.normalized(),
        accountId = accountId?.trim()?.takeIf { it.isNotEmpty() },
        vehicleId = vehicleId?.trim()?.takeIf { it.isNotEmpty() },
        moduleId = moduleId?.trim()?.takeIf { it.isNotEmpty() },
    )
}
