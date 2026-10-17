package com.gtapp.gtmap.vehicle.runtime.bcm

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
