package com.gtapp.gtmap.vehicle.runtime.bcm

import com.gtapp.gtmap.vehicle.runtime.VehicleAction
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Small deterministic reducer for one vehicle's BCM state. The reducer never
 * talks to a product coordinator and ignores events from an old session.
 */
class BcmControlStateMachine(private val vehicleId: String) {
    private val generationCounter = AtomicLong(0L)
    private val _state = MutableStateFlow(BcmControlCoreState(vehicleId = vehicleId))
    val state: StateFlow<BcmControlCoreState> = _state.asStateFlow()

    fun startSession(): Long {
        val generation = generationCounter.incrementAndGet()
        _state.value = BcmControlCoreState(
            vehicleId = vehicleId,
            sessionGeneration = generation,
        )
        return generation
    }

    fun currentGeneration(): Long = generationCounter.get()

    fun dispatch(event: BcmControlEvent): Boolean {
        if (event.vehicleId != vehicleId || event.generation != generationCounter.get()) return false
        val current = _state.value
        _state.value = reduce(current, event)
        return true
    }

    fun beginAction(action: VehicleAction, channel: BcmControlChannel, requestId: String): Long {
        val generation = generationCounter.get()
        dispatch(BcmControlEvent.ActionStarted(vehicleId, generation, action, channel, requestId))
        return generation
    }

    private fun reduce(
        current: BcmControlCoreState,
        event: BcmControlEvent,
    ): BcmControlCoreState = when (event) {
        is BcmControlEvent.SessionStarted -> current.copy(
            pendingAction = null,
            pendingRequestId = null,
            lockState = BcmLockState.LOCKED,
            powerState = BcmPowerState.POWERED_OFF,
            lockConfidence = BcmStateConfidence.DEFAULTED,
            powerConfidence = BcmStateConfidence.DEFAULTED,
            queryState = BcmQueryState.IDLE,
        )
        is BcmControlEvent.SessionStopped -> BcmControlCoreState(
            vehicleId = vehicleId,
            sessionGeneration = event.generation,
        )
        is BcmControlEvent.ChannelChanged -> current.copy(activeChannel = event.channel)
        is BcmControlEvent.QueryStarted -> current.copy(
            activeChannel = event.channel,
            queryState = BcmQueryState.QUERYING,
        )
        is BcmControlEvent.StatusQuerySucceeded -> current.copy(
            activeChannel = event.channel,
            lockState = event.locked?.let { if (it) BcmLockState.LOCKED else BcmLockState.UNLOCKED }
                ?: current.lockState,
            powerState = event.poweredOn?.let { if (it) BcmPowerState.POWERED_ON else BcmPowerState.POWERED_OFF }
                ?: current.powerState,
            lockConfidence = if (event.locked == null) current.lockConfidence else BcmStateConfidence.CONFIRMED,
            powerConfidence = if (event.poweredOn == null) current.powerConfidence else BcmStateConfidence.CONFIRMED,
            lastConfirmedAt = event.receivedAt,
            queryState = BcmQueryState.CONFIRMED,
        )
        is BcmControlEvent.QueryUnsupported -> current.copy(
            lockState = BcmLockState.LOCKED,
            powerState = BcmPowerState.POWERED_OFF,
            lockConfidence = BcmStateConfidence.DEFAULTED,
            powerConfidence = BcmStateConfidence.DEFAULTED,
            queryState = BcmQueryState.UNSUPPORTED,
        )
        is BcmControlEvent.QueryTimedOut -> current.copy(
            lockState = BcmLockState.LOCKED,
            powerState = BcmPowerState.POWERED_OFF,
            lockConfidence = BcmStateConfidence.DEFAULTED,
            powerConfidence = BcmStateConfidence.DEFAULTED,
            queryState = BcmQueryState.TIMED_OUT,
        )
        is BcmControlEvent.ActionStarted -> current.copy(
            activeChannel = event.channel,
            pendingAction = event.action,
            pendingRequestId = event.requestId,
        )
        is BcmControlEvent.ActionAcknowledged -> {
            if (current.pendingRequestId != event.requestId || current.pendingAction != event.action) {
                current
            } else {
                current.copy(
                    activeChannel = event.channel,
                    lockState = event.action.toLockState(current.lockState),
                    powerState = event.action.toPowerState(current.powerState),
                    lockConfidence = if (event.action.isLockAction()) BcmStateConfidence.CONFIRMED else current.lockConfidence,
                    powerConfidence = if (event.action.isPowerAction()) BcmStateConfidence.CONFIRMED else current.powerConfidence,
                    pendingAction = null,
                    pendingRequestId = null,
                    lastConfirmedAt = event.receivedAt,
                )
            }
        }
        is BcmControlEvent.ActionRejected -> if (current.pendingRequestId == event.requestId) {
            current.copy(pendingAction = null, pendingRequestId = null)
        } else current
    }

    private fun VehicleAction.isLockAction(): Boolean = this == VehicleAction.Lock || this == VehicleAction.Unlock
    private fun VehicleAction.isPowerAction(): Boolean = this == VehicleAction.PowerOn || this == VehicleAction.PowerOff

    private fun VehicleAction.toLockState(current: BcmLockState): BcmLockState = when (this) {
        VehicleAction.Lock -> BcmLockState.LOCKED
        VehicleAction.Unlock -> BcmLockState.UNLOCKED
        else -> current
    }

    private fun VehicleAction.toPowerState(current: BcmPowerState): BcmPowerState = when (this) {
        VehicleAction.PowerOn -> BcmPowerState.POWERED_ON
        VehicleAction.PowerOff -> BcmPowerState.POWERED_OFF
        else -> current
    }
}
