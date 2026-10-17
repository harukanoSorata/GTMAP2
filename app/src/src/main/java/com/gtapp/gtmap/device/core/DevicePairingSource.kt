package com.gtapp.gtmap.device.core

import kotlinx.coroutines.flow.StateFlow

/** Product-specific pairing boundary. Implementations must not create vehicles. */
interface DevicePairingSource {
    val deviceType: DeviceType

    fun observeState(): StateFlow<DevicePairingState>

    suspend fun start(request: DevicePairingRequest = DevicePairingRequest()): DevicePairingResult

    suspend fun cancel()
}
