package com.gtapp.gtmap.vehicle.runtime.bcm

import com.gtapp.gtmap.vehicle.runtime.VehicleAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BcmControlStateMachineTest {
    @Test
    fun newSessionDefaultsToLockedAndPoweredOff() {
        val machine = BcmControlStateMachine("A01")
        machine.startSession()
        assertEquals(BcmLockState.LOCKED, machine.state.value.lockState)
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)
        assertEquals(BcmStateConfidence.DEFAULTED, machine.state.value.lockConfidence)
    }

    @Test
    fun actionChangesStateOnlyAfterMatchingAck() {
        val machine = BcmControlStateMachine("A01")
        val generation = machine.startSession()
        val requestId = "request-1"
        machine.dispatch(BcmControlEvent.ActionStarted("A01", generation, VehicleAction.Unlock, BcmControlChannel.BLE, requestId))
        assertEquals(BcmLockState.LOCKED, machine.state.value.lockState)
        assertTrue(machine.dispatch(BcmControlEvent.ActionAcknowledged("A01", generation, VehicleAction.Unlock, BcmControlChannel.BLE, requestId)))
        assertEquals(BcmLockState.UNLOCKED, machine.state.value.lockState)
        assertEquals(BcmStateConfidence.CONFIRMED, machine.state.value.lockConfidence)
    }

    @Test
    fun staleGenerationIsIgnored() {
        val machine = BcmControlStateMachine("A01")
        val oldGeneration = machine.startSession()
        machine.startSession()
        assertFalse(machine.dispatch(BcmControlEvent.StatusQuerySucceeded("A01", oldGeneration, BcmControlChannel.TBOX, false, true)))
        assertEquals(BcmLockState.LOCKED, machine.state.value.lockState)
    }

    @Test
    fun unsupportedQueryResetsToSafeDefaults() {
        val machine = BcmControlStateMachine("A01")
        val generation = machine.startSession()
        val requestId = "request-2"
        machine.dispatch(BcmControlEvent.ActionStarted("A01", generation, VehicleAction.Unlock, BcmControlChannel.BLE, requestId))
        machine.dispatch(BcmControlEvent.ActionAcknowledged("A01", generation, VehicleAction.Unlock, BcmControlChannel.BLE, requestId))
        machine.dispatch(BcmControlEvent.QueryUnsupported("A01", generation))
        assertEquals(BcmLockState.LOCKED, machine.state.value.lockState)
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)
        assertEquals(BcmStateConfidence.DEFAULTED, machine.state.value.lockConfidence)
    }

    @Test
    fun channelSelectionStaysOnTheSameVehicle() {
        assertEquals(
            BcmControlChannel.BLE,
            BcmControlChannelSelector.select(VehicleAction.Unlock, true, true, true),
        )
        assertEquals(
            BcmControlChannel.TBOX,
            BcmControlChannelSelector.select(VehicleAction.Unlock, true, false, true),
        )
        assertEquals(
            BcmControlChannel.BLE,
            BcmControlChannelSelector.select(VehicleAction.Unlock, true, false, false),
        )
        assertEquals(
            BcmControlChannel.NONE,
            BcmControlChannelSelector.select(VehicleAction.Unlock, false, false, false),
        )
    }

    @Test
    fun eventAfterVehicleTeardownDoesNotRecreateState() {
        val store = BcmControlStateStore()
        val generation = store.startSession("A01")
        store.clearVehicle("A01")

        assertFalse(
            store.dispatch(
                BcmControlEvent.StatusQuerySucceeded(
                    vehicleId = "A01",
                    generation = generation,
                    channel = BcmControlChannel.BLE,
                    locked = false,
                    poweredOn = true,
                )
            )
        )
        assertTrue(store.states.value.isEmpty())
    }
}
