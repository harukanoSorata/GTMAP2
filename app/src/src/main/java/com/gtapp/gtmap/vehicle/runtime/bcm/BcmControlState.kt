package com.gtapp.gtmap.vehicle.runtime.bcm

import com.gtapp.gtmap.vehicle.runtime.VehicleAction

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
