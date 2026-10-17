package com.gtapp.gtmap.vehicle.runtime.bcm

import com.gtapp.gtmap.vehicle.runtime.VehicleAction

/** Converts product-specific booleans into BCM events; no UI dependency. */
object BcmControlStatusMapper {
    fun queryResult(
        vehicleId: String,
        generation: Long,
        channel: BcmControlChannel,
        locked: Boolean?,
        poweredOn: Boolean?,
        receivedAt: Long = System.currentTimeMillis(),
    ): BcmControlEvent.StatusQuerySucceeded = BcmControlEvent.StatusQuerySucceeded(
        vehicleId = vehicleId,
        generation = generation,
        channel = channel,
        locked = locked,
        poweredOn = poweredOn,
        receivedAt = receivedAt,
    )

    fun actionAck(
        vehicleId: String,
        generation: Long,
        channel: BcmControlChannel,
        action: VehicleAction,
        requestId: String,
        receivedAt: Long = System.currentTimeMillis(),
    ): BcmControlEvent.ActionAcknowledged = BcmControlEvent.ActionAcknowledged(
        vehicleId = vehicleId,
        generation = generation,
        action = action,
        channel = channel,
        requestId = requestId,
        receivedAt = receivedAt,
    )
}
