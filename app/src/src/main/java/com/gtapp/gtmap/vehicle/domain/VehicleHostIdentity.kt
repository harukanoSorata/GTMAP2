package com.gtapp.gtmap.vehicle.domain

import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.tbox.connection.internal.TboxDevice

/**
 * Host identity fields shared by TBOX and the BLE bike lock. Both talk to the
 * same BCM host, so a vehicle container should reject a second device when the
 * known fields disagree with the first device already in the container.
 */
data class VehicleHostIdentity(
    val brand: String? = null,
    val modelCode: String? = null,
    val versionHigh: Int? = null,
    val versionLow: Int? = null,
    val moduleVersion: Int? = null,
) {
    val isKnown: Boolean
        get() = listOfNotNull(brand, modelCode, versionHigh, versionLow, moduleVersion).isNotEmpty()

    fun conflictsWith(other: VehicleHostIdentity): Boolean {
        if (!isKnown || !other.isKnown) return false
        return listOf(
            brand?.takeIf { it.isNotBlank() } to other.brand?.takeIf { it.isNotBlank() },
            modelCode?.takeIf { it.isNotBlank() } to other.modelCode?.takeIf { it.isNotBlank() },
            versionHigh to other.versionHigh,
            versionLow to other.versionLow,
            moduleVersion to other.moduleVersion,
        ).any { (left, right) ->
            left != null && right != null && left != right
        }
    }

    companion object {
        fun fromBikeLock(device: BikeLockSavedDevice): VehicleHostIdentity = VehicleHostIdentity(
            brand = device.vehicleBrand,
            modelCode = device.vehicleModelCode,
            versionHigh = device.vehicleVersion,
            versionLow = null,
            moduleVersion = device.vehicleHostsUpVersion,
        )

        fun fromTbox(device: TboxDevice): VehicleHostIdentity = VehicleHostIdentity(
            brand = device.hostProductCode,
            modelCode = device.hostModelCode,
            versionHigh = device.hostVersionHigh,
            versionLow = device.hostVersionLow,
            moduleVersion = device.hostModuleVersion,
        )
    }
}
