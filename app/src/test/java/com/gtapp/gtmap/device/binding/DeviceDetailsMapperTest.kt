package com.gtapp.gtmap.device.binding

import com.gtapp.gtmap.device.bikelock.connection.BikeLockProfile
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.bikelock.binding.BikeLockDetailsMapper
import com.gtapp.gtmap.device.core.DeviceType
import com.gtapp.gtmap.device.instrument.binding.InstrumentDetailsMapper
import com.gtapp.gtmap.device.tbox.binding.TboxDetailsMapper
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.device.tbox.connection.internal.TboxDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DeviceDetailsMapperTest {
    @Test
    fun bike_lock_identity_uses_normalized_address_and_keeps_protocol_version_out_of_firmware() {
        val identity = BikeLockDetailsMapper.toIdentity(
            BikeLockSavedDevice(
                address = "  aa:bb:cc:dd:ee:ff ",
                name = "DEV-01",
                profile = BikeLockProfile.STATIC,
                vehicleModelCode = "DW01",
                vehicleVersion = 1,
            )
        )

        assertEquals(DeviceType.BIKE_LOCK, identity.type)
        assertEquals("BIKE_LOCK:AA:BB:CC:DD:EE:FF", identity.hardwareKey)
        assertEquals("AA:BB:CC:DD:EE:FF", identity.macAddress)
        assertEquals("DW01", identity.modelCode)
        assertNull(identity.firmwareVersion)
    }

    @Test
    fun tbox_id_has_priority_over_serial_number() {
        val identity = TboxDetailsMapper.toIdentity(
            TboxDevice(" id-7 ", " mpn25lj0p0643170p ", "TBOX")
        )

        assertEquals("TBOX_ID:ID-7", identity.hardwareKey)
        assertEquals("MPN25LJ0P0643170P", identity.serialNumber)
    }

    @Test
    fun tbox_serial_number_is_used_when_server_id_is_missing() {
        val identity = TboxDetailsMapper.toIdentity(
            TboxDevice("", " mpn25lj0p0643170p ", "TBOX")
        )

        assertEquals("TBOX_SN:MPN25LJ0P0643170P", identity.hardwareKey)
    }

    @Test
    fun tbox_without_stable_identifier_is_rejected() {
        assertThrows(IllegalStateException::class.java) {
            TboxDetailsMapper.toIdentity(TboxDevice("", "", ""))
        }
    }

    @Test
    fun instrument_identity_matches_vehicle_binding_key() {
        val identity = InstrumentDetailsMapper.toIdentity(
            RememberedInstrumentDevice(
                deviceId = "  gtstream_ab1234 ",
                wifiMac = "wifi",
                bleMac = "aa:bb:cc:dd:ee:ff",
                ip = "192.168.1.2",
                port = 37021,
                lastSeenAtMillis = 1L,
            )
        )

        assertEquals("INSTRUMENT:GTSTREAM_AB1234", identity.hardwareKey)
        assertEquals(DeviceType.INSTRUMENT, identity.type)
    }
}
