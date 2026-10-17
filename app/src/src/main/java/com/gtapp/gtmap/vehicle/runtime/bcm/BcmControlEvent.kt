package com.gtapp.gtmap.vehicle.runtime.bcm

import com.gtapp.gtmap.vehicle.runtime.VehicleAction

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
