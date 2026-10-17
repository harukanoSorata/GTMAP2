package com.gtapp.gtmap.device.instrument.connection.internal

import android.content.Context
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.vehicle.data.legacy.LegacyInstrumentReader

/**
 * In-memory instrument recovery cache. It imports legacy preferences once and
 * never writes them; persisted ownership is handled by the vehicle binding
 * layer.
 */
internal object InstrumentSessionDeviceCache {
    private var initialized = false
    private val devices = mutableListOf<RememberedInstrumentDevice>()

    @Synchronized
    fun load(context: Context): List<RememberedInstrumentDevice> {
        if (!initialized) {
            devices += LegacyInstrumentReader(context.applicationContext).read().map { record ->
                RememberedInstrumentDevice(
                    deviceId = record.deviceId,
                    wifiMac = record.wifiMac,
                    bleMac = record.bleMac,
                    ip = record.ip,
                    port = record.port,
                    lastSeenAtMillis = record.lastSeenAtMillis,
                )
            }
            initialized = true
        }
        return devices.toList()
    }

    @Synchronized
    fun upsert(context: Context, device: RememberedInstrumentDevice): List<RememberedInstrumentDevice> {
        load(context)
        devices.removeAll { it.deviceId.equals(device.deviceId, ignoreCase = true) }
        devices.add(0, device)
        return devices.take(6)
    }

    @Synchronized
    fun remove(context: Context, deviceId: String): List<RememberedInstrumentDevice> {
        load(context)
        devices.removeAll { it.deviceId.equals(deviceId, ignoreCase = true) }
        return devices.toList()
    }
}
