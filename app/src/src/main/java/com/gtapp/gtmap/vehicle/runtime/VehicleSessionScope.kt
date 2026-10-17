package com.gtapp.gtmap.vehicle.runtime

import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Runtime-only owner for the currently selected account and vehicle.
 * It deliberately does not persist connection sessions or protocol state.
 */
class VehicleSessionScope {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val generation = AtomicLong(0L)
    private val _accountScope = MutableStateFlow(VehicleIdentity.GUEST_ACCOUNT_ID)
    private val _selectedVehicleId = MutableStateFlow<String?>(null)
    val runtimeState = VehicleRuntimeStateStore()
    /** BCM state is runtime-only and scoped to this account/session. */
    val bcmState = com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlStateStore()

    val coroutineScope: CoroutineScope = scope
    val accountScope: StateFlow<String> = _accountScope.asStateFlow()
    val selectedVehicleId: StateFlow<String?> = _selectedVehicleId.asStateFlow()

    fun switchAccount(accountScope: String) {
        val normalized = VehicleIdentity.requireAccountId(accountScope)
        if (_accountScope.value == normalized) return
        generation.incrementAndGet()
        _selectedVehicleId.value = null
        runtimeState.clear()
        bcmState.clear()
        _accountScope.value = normalized
    }

    fun selectVehicle(vehicleId: String) {
        val normalized = vehicleId.trim().takeIf { it.isNotEmpty() }
        if (_selectedVehicleId.value != normalized) {
            _selectedVehicleId.value?.let { previous ->
                bcmState.clearVehicle(previous)
                runtimeState.clearVehicle(previous)
            }
            generation.incrementAndGet()
            _selectedVehicleId.value = normalized
        }
    }

    /** Returns the current generation for a task; starting a task must not invalidate siblings. */
    fun beginVehicleTask(): Long = generation.get()

    fun invalidateTasks() {
        generation.incrementAndGet()
    }

    fun isCurrent(taskGeneration: Long, vehicleId: String): Boolean =
        taskGeneration == generation.get() && _selectedVehicleId.value == vehicleId

    fun cancel() {
        runtimeState.clear()
        bcmState.clear()
        scope.cancel()
    }
}
