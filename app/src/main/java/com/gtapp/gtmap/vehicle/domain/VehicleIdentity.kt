package com.gtapp.gtmap.vehicle.domain



/** Rules shared by the local vehicle database and legacy migration. */
object VehicleIdentity {
    const val GUEST_ACCOUNT_ID = "guest"

    fun requireAccountId(accountId: String): String = accountId.trim().takeIf { it.isNotEmpty() }
        ?: throw IllegalArgumentException("accountId must not be blank")

    fun displayCodeForOrdinal(ordinal: Int): String {
        require(ordinal > 0) { "ordinal must be positive" }
        return "A${ordinal.toString().padStart(2, '0')}"
    }

    fun normalizeHardwareKey(value: String): String = value.trim().uppercase()
}

sealed interface AddDeviceContext {
    data object CreateVehicle : AddDeviceContext
    data class AttachToVehicle(val vehicleId: String) : AddDeviceContext
}
