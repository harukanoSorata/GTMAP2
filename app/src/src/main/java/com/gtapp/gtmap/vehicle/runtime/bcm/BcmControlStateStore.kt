package com.gtapp.gtmap.vehicle.runtime.bcm

import com.gtapp.gtmap.vehicle.runtime.VehicleAction
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Owns BCM reducers by vehicle while keeping all state in memory. */
class BcmControlStateStore {
    private val machines = linkedMapOf<String, BcmControlStateMachine>()
    private val _states = MutableStateFlow<Map<String, BcmControlCoreState>>(emptyMap())
    val states: StateFlow<Map<String, BcmControlCoreState>> = _states.asStateFlow()

    @Synchronized
    fun machine(vehicleId: String): BcmControlStateMachine {
        val normalized = vehicleId.trim()
        require(normalized.isNotEmpty()) { "vehicleId cannot be blank" }
        return machines.getOrPut(normalized) {
            BcmControlStateMachine(normalized).also { publish(normalized, it.state.value) }
        }
    }

    fun state(vehicleId: String): BcmControlCoreState = states.value[vehicleId] ?: BcmControlCoreState(vehicleId)

    /** Starts one in-memory session for a vehicle, without resetting an active session. */
    fun ensureSession(vehicleId: String): Long {
        val current = state(vehicleId)
        return if (current.sessionGeneration == 0L) startSession(vehicleId) else current.sessionGeneration
    }

    fun startSession(vehicleId: String): Long = updateMachine(vehicleId) { it.startSession() }

    fun beginAction(vehicleId: String, action: VehicleAction, channel: BcmControlChannel): ActionToken {
        val requestId = UUID.randomUUID().toString()
        val machine = machine(vehicleId)
        val generation = machine.beginAction(action, channel, requestId)
        publish(vehicleId, machine.state.value)
        return ActionToken(vehicleId, generation, action, channel, requestId)
    }

    fun dispatch(event: BcmControlEvent): Boolean {
        // Do not recreate a machine for a late event after account/vehicle teardown.
        // Such an event belongs to an expired session and must be dropped silently.
        val machine = synchronized(this) { machines[event.vehicleId.trim()] } ?: return false
        val accepted = machine.dispatch(event)
        if (accepted) publish(event.vehicleId.trim(), machine.state.value)
        return accepted
    }

    fun clearVehicle(vehicleId: String) {
        val normalized = vehicleId.trim()
        synchronized(this) { machines.remove(normalized) }
        _states.value = _states.value - normalized
    }

    fun clear() {
        synchronized(this) { machines.clear() }
        _states.value = emptyMap()
    }

    private inline fun <T> updateMachine(vehicleId: String, block: (BcmControlStateMachine) -> T): T {
        val machine = machine(vehicleId)
        val result = block(machine)
        publish(vehicleId, machine.state.value)
        return result
    }

    private fun publish(vehicleId: String, state: BcmControlCoreState) {
        _states.value = _states.value + (vehicleId to state)
    }
}

data class ActionToken(
    val vehicleId: String,
    val generation: Long,
    val action: VehicleAction,
    val channel: BcmControlChannel,
    val requestId: String,
)
