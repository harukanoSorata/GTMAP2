/**
 * BCM 车身控制状态机、事件与存储。
 *
 * 边界：车辆域数据/运行时；设备协议在 device 层。
 */
package com.gtapp.gtmap.vehicle.runtime.bcm

import com.gtapp.gtmap.vehicle.runtime.VehicleAction
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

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

/** The two BCM dimensions exposed by the first implementation. */
enum class BcmLockState { LOCKED, UNLOCKED }

enum class BcmPowerState { POWERED_OFF, POWERED_ON }

enum class BcmStateConfidence { DEFAULTED, CONFIRMED }

enum class BcmControlChannel { BLE, TBOX, NONE }

enum class BcmQueryState { IDLE, QUERYING, CONFIRMED, UNSUPPORTED, TIMED_OUT }

/**
 * Runtime-only state for one vehicle container. It is intentionally not a
 * Room entity: a state observed in a previous process may already be stale.
 */
data class BcmControlCoreState(
    val vehicleId: String,
    val lockState: BcmLockState = BcmLockState.LOCKED,
    val powerState: BcmPowerState = BcmPowerState.POWERED_OFF,
    val lockConfidence: BcmStateConfidence = BcmStateConfidence.DEFAULTED,
    val powerConfidence: BcmStateConfidence = BcmStateConfidence.DEFAULTED,
    val activeChannel: BcmControlChannel = BcmControlChannel.NONE,
    val pendingAction: VehicleAction? = null,
    val pendingRequestId: String? = null,
    val lastConfirmedAt: Long? = null,
    val queryState: BcmQueryState = BcmQueryState.IDLE,
    val sessionGeneration: Long = 0L,
)

/** Events normalized from BLE and TBOX before they reach the BCM reducer. */
sealed interface BcmControlEvent {
    val vehicleId: String
    val generation: Long

    data class SessionStarted(
        override val vehicleId: String,
        override val generation: Long,
    ) : BcmControlEvent

    data class SessionStopped(
        override val vehicleId: String,
        override val generation: Long,
    ) : BcmControlEvent

    data class ChannelChanged(
        override val vehicleId: String,
        override val generation: Long,
        val channel: BcmControlChannel,
    ) : BcmControlEvent

    data class QueryStarted(
        override val vehicleId: String,
        override val generation: Long,
        val channel: BcmControlChannel,
    ) : BcmControlEvent

    data class StatusQuerySucceeded(
        override val vehicleId: String,
        override val generation: Long,
        val channel: BcmControlChannel,
        val locked: Boolean?,
        val poweredOn: Boolean?,
        val receivedAt: Long = System.currentTimeMillis(),
    ) : BcmControlEvent

    data class QueryUnsupported(
        override val vehicleId: String,
        override val generation: Long,
    ) : BcmControlEvent

    data class QueryTimedOut(
        override val vehicleId: String,
        override val generation: Long,
    ) : BcmControlEvent

    data class ActionStarted(
        override val vehicleId: String,
        override val generation: Long,
        val action: VehicleAction,
        val channel: BcmControlChannel,
        val requestId: String,
    ) : BcmControlEvent

    data class ActionAcknowledged(
        override val vehicleId: String,
        override val generation: Long,
        val action: VehicleAction,
        val channel: BcmControlChannel,
        val requestId: String,
        val receivedAt: Long = System.currentTimeMillis(),
    ) : BcmControlEvent

    data class ActionRejected(
        override val vehicleId: String,
        override val generation: Long,
        val requestId: String,
    ) : BcmControlEvent
}

/**
 * Boundary between product coordinators and the BCM reducer. Product/UI
 * layers pass already parsed values; this class owns event construction.
 */
class BcmControlRuntimeBridge(private val store: BcmControlStateStore) {
    fun acceptBleStatus(
        vehicleId: String,
        locked: Boolean?,
        poweredOn: Boolean?,
    ) {
        acceptStatus(vehicleId, BcmControlChannel.BLE, locked, poweredOn)
    }

    fun acceptTboxStatus(
        vehicleId: String,
        locked: Boolean?,
        poweredOn: Boolean?,
    ) {
        acceptStatus(vehicleId, BcmControlChannel.TBOX, locked, poweredOn)
    }

    private fun acceptStatus(
        vehicleId: String,
        channel: BcmControlChannel,
        locked: Boolean?,
        poweredOn: Boolean?,
    ) {
        if (locked == null && poweredOn == null) return
        val generation = store.ensureSession(vehicleId)
        store.dispatch(
            BcmControlEvent.StatusQuerySucceeded(
                vehicleId = vehicleId,
                generation = generation,
                channel = channel,
                locked = locked,
                poweredOn = poweredOn,
            )
        )
    }
}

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
