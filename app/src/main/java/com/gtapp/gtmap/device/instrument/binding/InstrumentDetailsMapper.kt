package com.gtapp.gtmap.device.instrument.binding

import com.gtapp.gtmap.device.core.DeviceIdentity
import com.gtapp.gtmap.device.core.DeviceType
import com.gtapp.gtmap.device.instrument.domain.InstrumentIdentitySnapshot
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import java.util.Locale

/** Maps remembered instrument data to a static identity for vehicle binding. */
object InstrumentDetailsMapper {
    fun toIdentity(device: RememberedInstrumentDevice): DeviceIdentity {
        val deviceId = device.deviceId.trim().uppercase(Locale.ROOT)
        require(deviceId.isNotBlank()) { "instrument device id must not be blank" }
        return DeviceIdentity(
            type = DeviceType.INSTRUMENT,
            hardwareKey = "INSTRUMENT:$deviceId",
            displayName = device.deviceId.trim(),
            macAddress = device.bleMac,
        ).normalized()
    }

    fun toSnapshot(device: RememberedInstrumentDevice): InstrumentIdentitySnapshot =
        InstrumentIdentitySnapshot(
            identity = toIdentity(device),
            wifiMac = device.wifiMac,
            bleMac = device.bleMac,
            ip = device.ip,
            port = device.port,
            lastSeenAtMillis = device.lastSeenAtMillis,
        )
}
