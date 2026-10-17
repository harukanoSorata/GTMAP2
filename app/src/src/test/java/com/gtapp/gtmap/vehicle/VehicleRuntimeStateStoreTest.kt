package com.gtapp.gtmap.vehicle

import com.gtapp.gtmap.vehicle.runtime.ModuleRuntimeState
import com.gtapp.gtmap.vehicle.runtime.VehicleRuntimeStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VehicleRuntimeStateStoreTest {
    @Test
    fun states_are_isolated_by_vehicle_id() {
        val store = VehicleRuntimeStateStore()
        store.update("A01") { it.copy(doorsLocked = true) }
        store.update("A02") { it.copy(doorsLocked = false) }

        assertEquals(true, store.state.value["A01"]?.doorsLocked)
        assertEquals(false, store.state.value["A02"]?.doorsLocked)
    }

    @Test
    fun clearing_one_vehicle_does_not_clear_another() {
        val store = VehicleRuntimeStateStore()
        store.update("A01") { it.copy(moduleStates = mapOf("lock" to ModuleRuntimeState(connected = true))) }
        store.update("A02") { it.copy(poweredOn = true) }

        store.clearVehicle("A01")

        assertNull(store.state.value["A01"])
        assertEquals(true, store.state.value["A02"]?.poweredOn)
    }
}
