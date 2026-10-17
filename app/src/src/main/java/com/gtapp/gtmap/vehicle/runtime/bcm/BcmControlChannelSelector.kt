package com.gtapp.gtmap.vehicle.runtime.bcm

import com.gtapp.gtmap.vehicle.runtime.VehicleAction

/** Selects a transport for one vehicle without looking outside its aggregate. */
object BcmControlChannelSelector {
    fun select(
        action: VehicleAction,
        hasBikeLock: Boolean,
        bikeLockConnected: Boolean,
        hasTbox: Boolean,
    ): BcmControlChannel {
        if (hasBikeLock && bikeLockConnected && action != VehicleAction.RefreshLocation) {
            return BcmControlChannel.BLE
        }
        if (hasTbox) return BcmControlChannel.TBOX
        return if (hasBikeLock && action != VehicleAction.RefreshLocation) {
            BcmControlChannel.BLE
        } else {
            BcmControlChannel.NONE
        }
    }
}
