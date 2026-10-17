package com.gtapp.gtmap.device.bikelock.pairing

import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.core.DevicePairingSource
import com.gtapp.gtmap.device.core.DeviceIdentity
import com.gtapp.gtmap.device.core.DevicePairingRequest
import com.gtapp.gtmap.device.core.DevicePairingResult

/** Pairing boundary for the bike-lock product. */
interface BikeLockPairingPort : DevicePairingSource {
    /** Starts a discovery pass and returns only supported lock identities. */
    suspend fun scan(request: DevicePairingRequest = DevicePairingRequest()): List<DeviceIdentity>

    /** Pairs a lock over the direct (non-Bond) protocol. */
    suspend fun pairDirect(
        device: BikeLockDevice,
        request: DevicePairingRequest = DevicePairingRequest(),
    ): DevicePairingResult

    /** Pairs a lock through Android system Bond, then runs the lock protocol. */
    suspend fun pairWithSystemBond(
        device: BikeLockDevice,
        request: DevicePairingRequest = DevicePairingRequest(),
    ): DevicePairingResult

    /** Reconnects an already stored lock without treating it as a new binding. */
    suspend fun pairSaved(
        device: BikeLockSavedDevice,
        request: DevicePairingRequest = DevicePairingRequest(),
    ): DevicePairingResult
}
