package com.gtapp.gtmap.device.tbox.pairing

import com.gtapp.gtmap.device.core.DevicePairingRequest
import com.gtapp.gtmap.device.core.DevicePairingResult
import com.gtapp.gtmap.device.core.DevicePairingSource

/** Pairing boundary for the TBOX product. */
interface TboxPairingPort : DevicePairingSource {
    /** Binds one validated TBOX identifier through the existing server flow. */
    suspend fun pair(
        identifier: TboxIdentifier,
        request: DevicePairingRequest = DevicePairingRequest(),
    ): DevicePairingResult
}
