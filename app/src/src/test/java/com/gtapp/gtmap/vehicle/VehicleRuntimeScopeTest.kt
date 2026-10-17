package com.gtapp.gtmap.vehicle

import com.gtapp.gtmap.vehicle.runtime.VehicleSessionScope
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleRuntimeScopeTest {
    @Test
    fun switchingVehicleInvalidatesPreviousTasks() {
        val scope = VehicleSessionScope()
        scope.selectVehicle("vehicle-a")
        val task = scope.beginVehicleTask()
        assertTrue(scope.isCurrent(task, "vehicle-a"))

        scope.selectVehicle("vehicle-b")
        assertFalse(scope.isCurrent(task, "vehicle-a"))
        assertTrue(scope.isCurrent(scope.beginVehicleTask(), "vehicle-b"))
        scope.cancel()
    }

    @Test
    fun switchingAccountClearsSelectedVehicleAndRuntimeState() {
        val scope = VehicleSessionScope()
        scope.selectVehicle("vehicle-a")
        scope.runtimeState.update("vehicle-a") { it.copy(poweredOn = true) }
        scope.switchAccount("remote:other")
        assertTrue(scope.selectedVehicleId.value == null)
        assertTrue(scope.runtimeState.state.value.isEmpty())
        scope.cancel()
    }
}
