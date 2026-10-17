package com.gtapp.gtmap.device.bikelock.connection.internal

import android.content.Context
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.vehicle.data.legacy.LegacyBikeLockReader

/**
 * Process-local device cache used by the GATT state machine.
 *
 * Legacy preferences are read once as migration input. Mutations deliberately
 * stay in memory; authoritative module details belong to Room/cloud through
 * the binding adapters.
 */
internal class BikeLockSessionDeviceCache(context: Context) {
    private val devices = LegacyBikeLockReader(context.applicationContext)
        .read()
        .toMutableList()

    @Synchronized
    fun load(): List<BikeLockSavedDevice> = devices.toList()

    @Synchronized
    fun save(device: BikeLockSavedDevice) {
        val index = devices.indexOfFirst { it.address.equals(device.address, ignoreCase = true) }
        if (index >= 0) devices[index] = device else devices += device
    }

    @Synchronized
    fun remove(address: String) {
        devices.removeAll { it.address.equals(address, ignoreCase = true) }
    }
}
