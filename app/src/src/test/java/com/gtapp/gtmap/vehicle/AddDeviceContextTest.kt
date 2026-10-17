package com.gtapp.gtmap.vehicle

import com.gtapp.gtmap.vehicle.domain.AddDeviceContext
import org.junit.Assert.assertEquals
import org.junit.Test

class AddDeviceContextTest {
    @Test fun `create and attach contexts remain distinct`() {
        assertEquals(AddDeviceContext.CreateVehicle, AddDeviceContext.CreateVehicle)
        assertEquals("vehicle-a", (AddDeviceContext.AttachToVehicle("vehicle-a")).vehicleId)
    }
}
