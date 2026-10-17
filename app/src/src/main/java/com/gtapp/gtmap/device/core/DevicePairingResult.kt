package com.gtapp.gtmap.device.core

sealed interface DevicePairingResult {
    data class Success(
        val identity: DeviceIdentity,
        val method: DevicePairingMethod,
        val pairedAtMillis: Long,
    ) : DevicePairingResult

    data class AlreadyPaired(
        val identity: DeviceIdentity,
        val method: DevicePairingMethod? = null,
        val pairedAtMillis: Long? = null,
    ) : DevicePairingResult

    data class Failed(
        val error: DeviceError,
    ) : DevicePairingResult

    data object Cancelled : DevicePairingResult
}
