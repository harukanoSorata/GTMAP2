package com.gtapp.gtmap.device.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCoreContractTest {
    @Test
    fun identity_normalizes_static_identifiers_without_touching_type() {
        val identity = DeviceIdentity(
            type = DeviceType.TBOX,
            hardwareKey = "  tbox_id:abc-01 ",
            displayName = "  Test TBOX ",
            modelCode = " DW01 ",
            serialNumber = "  mpn123 ",
            imei = "  imei-1 ",
            macAddress = "aa:bb:cc:dd:ee:ff",
        ).normalized()

        assertEquals(DeviceType.TBOX, identity.type)
        assertEquals("TBOX_ID:ABC-01", identity.hardwareKey)
        assertEquals("Test TBOX", identity.displayName)
        assertEquals("DW01", identity.modelCode)
        assertEquals("mpn123", identity.serialNumber)
        assertEquals("AA:BB:CC:DD:EE:FF", identity.macAddress)
    }

    @Test
    fun connection_target_requires_vehicle_scope_only_when_requested() {
        val target = DeviceConnectionTarget(
            identity = DeviceIdentity(DeviceType.BIKE_LOCK, "BIKE_LOCK:AA"),
            accountId = "remote:user",
            vehicleId = "vehicle-1",
            moduleId = "module-1",
        )

        assertTrue(target.requireVehicleScope() === target)
    }

    @Test
    fun wire_device_type_rejects_unknown_values() {
        assertEquals(DeviceType.INSTRUMENT, DeviceType.fromWireName(" instrument "))
        assertEquals(null, DeviceType.fromWireName("other"))
    }
}
