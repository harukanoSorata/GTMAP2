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
    fun pendingPowerActionIgnoresContradictingStatusUntilAck() {
        val machine = BcmControlStateMachine("A01")
        val generation = machine.startSession()
        val onRequest = "power-on"
        machine.dispatch(BcmControlEvent.ActionStarted("A01", generation, VehicleAction.PowerOn, BcmControlChannel.TBOX, onRequest))
        machine.dispatch(
            BcmControlEvent.ActionAcknowledged(
                "A01", generation, VehicleAction.PowerOn, BcmControlChannel.TBOX, onRequest, receivedAt = 1_000L,
            )
        )
        assertEquals(BcmPowerState.POWERED_ON, machine.state.value.powerState)

        val offRequest = "power-off"
        machine.dispatch(BcmControlEvent.ActionStarted("A01", generation, VehicleAction.PowerOff, BcmControlChannel.TBOX, offRequest))
        // 回包在 ACK 前到达：仍是旧的上电状态，不能覆盖最新下电意图。
        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, null, true, receivedAt = 1_100L,
            )
        )
        assertEquals(BcmPowerState.POWERED_ON, machine.state.value.powerState)

        machine.dispatch(
            BcmControlEvent.ActionAcknowledged(
                "A01", generation, VehicleAction.PowerOff, BcmControlChannel.TBOX, offRequest, receivedAt = 1_200L,
            )
        )
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)
    }

    @Test
    fun lateOldStatusIsBlockedDuringPostAckGuardWindow() {
        val machine = BcmControlStateMachine("A01")
        val generation = machine.startSession()
        val request = "power-off"
        machine.dispatch(BcmControlEvent.ActionStarted("A01", generation, VehicleAction.PowerOff, BcmControlChannel.TBOX, request))
        machine.dispatch(
            BcmControlEvent.ActionAcknowledged(
                "A01", generation, VehicleAction.PowerOff, BcmControlChannel.TBOX, request, receivedAt = 1_000L,
            )
        )
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)

        // 窗口内到达的旧“上电”状态必须被丢弃。
        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, null, true, receivedAt = 2_000L,
            )
        )
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)

        // 最新意图的确认值可以显示，但保护窗口仍然保留，随后迟到的旧状态继续被丢弃。
        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, null, false, receivedAt = 3_000L,
            )
        )
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)
        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, null, true, receivedAt = 4_000L,
            )
        )
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)

        // 8 秒窗口结束后才允许设备真实状态重新参与合并。
        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, null, true, receivedAt = 9_001L,
            )
        )
        assertEquals(BcmPowerState.POWERED_ON, machine.state.value.powerState)
    }


    @Test
    fun olderStateSeqIsDroppedEvenAfterGuardWindow() {
        val machine = BcmControlStateMachine("A01")
        val generation = machine.startSession()
        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, locked = false, poweredOn = true,
                receivedAt = 1_000L, bootId = "boot-a", stateSeq = 5L,
            )
        )
        assertEquals(BcmLockState.UNLOCKED, machine.state.value.lockState)
        assertEquals(BcmPowerState.POWERED_ON, machine.state.value.powerState)

        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, locked = true, poweredOn = false,
                receivedAt = 20_000L, bootId = "boot-a", stateSeq = 4L,
            )
        )
        assertEquals(BcmLockState.UNLOCKED, machine.state.value.lockState)
        assertEquals(BcmPowerState.POWERED_ON, machine.state.value.powerState)

        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, locked = true, poweredOn = false,
                receivedAt = 21_000L, bootId = "boot-a", stateSeq = 6L,
            )
        )
        assertEquals(BcmLockState.LOCKED, machine.state.value.lockState)
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)
    }

    @Test
    fun newBootIdResetsSequenceAndPendingGuard() {
        val machine = BcmControlStateMachine("A01")
        val generation = machine.startSession()
        val request = "power-off"
        machine.dispatch(BcmControlEvent.ActionStarted("A01", generation, VehicleAction.PowerOff, BcmControlChannel.TBOX, request))
        machine.dispatch(
            BcmControlEvent.ActionAcknowledged(
                "A01", generation, VehicleAction.PowerOff, BcmControlChannel.TBOX, request, receivedAt = 1_000L,
            )
        )
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)

        // 设备重启后 bootId 变化、stateSeq 归零，应接受新会话状态。
        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, locked = true, poweredOn = true,
                receivedAt = 2_000L, bootId = "boot-b", stateSeq = 1L,
            )
        )
        assertEquals(BcmPowerState.POWERED_ON, machine.state.value.powerState)
        assertEquals("boot-b", machine.state.value.lastBootId)
        assertEquals(1L, machine.state.value.lastStateSeq)
    }


    @Test
    fun olderAppliedCommandSeqOnlyRecordsAndDoesNotChangeState() {
        val machine = BcmControlStateMachine("A01")
        val generation = machine.startSession()
        val request = "power-on-5"
        machine.dispatch(BcmControlEvent.CommandSequenced("A01", generation, "power", 5L))
        machine.dispatch(BcmControlEvent.ActionStarted("A01", generation, VehicleAction.PowerOn, BcmControlChannel.TBOX, request))
        machine.dispatch(
            BcmControlEvent.ActionAcknowledged(
                "A01", generation, VehicleAction.PowerOn, BcmControlChannel.TBOX, request, receivedAt = 1_000L,
            )
        )
        assertEquals(BcmPowerState.POWERED_ON, machine.state.value.powerState)

        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, locked = null, poweredOn = false,
                receivedAt = 20_000L, appliedControls = mapOf("power" to BcmControlSeq(4L)),
            )
        )
        assertEquals(BcmPowerState.POWERED_ON, machine.state.value.powerState)

        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, locked = null, poweredOn = false,
                receivedAt = 21_000L, appliedControls = mapOf("power" to BcmControlSeq(5L)),
            )
        )
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)
    }


    @Test
    fun syncFenceOlderThanLocalIntentIsIgnored() {
        val machine = BcmControlStateMachine("A01")
        val generation = machine.startSession()
        machine.dispatch(BcmControlEvent.CommandSequenced("A01", generation, "power", 5L))

        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, locked = null, poweredOn = true,
                syncFence = 4L, syncControl = "power",
            )
        )
        assertEquals(BcmPowerState.POWERED_OFF, machine.state.value.powerState)

        machine.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                "A01", generation, BcmControlChannel.TBOX, locked = null, poweredOn = true,
                syncFence = 5L, syncControl = "power",
            )
        )
        assertEquals(BcmPowerState.POWERED_ON, machine.state.value.powerState)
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
