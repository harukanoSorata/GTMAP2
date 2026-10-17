package com.gtapp.gtmap.device.instrument.pairing

import com.gtapp.gtmap.device.core.DevicePairingRequest
import com.gtapp.gtmap.device.core.DevicePairingResult
import com.gtapp.gtmap.device.core.DevicePairingSource

/** Pairing boundary for the projection-instrument product. */
interface InstrumentPairingPort : DevicePairingSource {
    /** Runs the existing QR/hotspot/BLE provisioning flow for one validated payload. */
    suspend fun pair(
        payload: InstrumentPairingCode,
        request: DevicePairingRequest = DevicePairingRequest(),
    ): DevicePairingResult
}
