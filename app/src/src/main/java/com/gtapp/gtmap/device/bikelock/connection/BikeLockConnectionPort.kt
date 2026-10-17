package com.gtapp.gtmap.device.bikelock.connection

import com.gtapp.gtmap.device.core.DeviceConnectionSource
import com.gtapp.gtmap.device.core.DeviceConnectionTarget

/** Connection boundary for the bike-lock product. */
interface BikeLockConnectionPort : DeviceConnectionSource {
    /** Sends one already-connected protocol command to this exact lock. */
    suspend fun sendCommand(
        target: DeviceConnectionTarget,
        command: Int,
        payload: ByteArray = byteArrayOf(),
    ): Result<Boolean>
}
