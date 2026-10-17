package com.gtapp.gtmap.vehicle

import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import org.junit.Assert.assertEquals
import org.junit.Test

class VehicleIdentityTest {
    @Test fun `display codes are stable and padded`() {
        assertEquals("A01", VehicleIdentity.displayCodeForOrdinal(1))
        assertEquals("A02", VehicleIdentity.displayCodeForOrdinal(2))
        assertEquals("A10", VehicleIdentity.displayCodeForOrdinal(10))
        assertEquals("A100", VehicleIdentity.displayCodeForOrdinal(100))
    }

    @Test fun `hardware keys are normalized without changing identity`() {
        assertEquals("AA:BB:CC", VehicleIdentity.normalizeHardwareKey(" aa:bb:cc "))
        assertEquals("guest", VehicleIdentity.requireAccountId(" guest "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `blank account ids are rejected`() {
        VehicleIdentity.requireAccountId("  ")
    }
}
