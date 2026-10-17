package com.gtapp.gtmap.device.core

/** State emitted by a product pairing source. It contains no UI-specific values. */
sealed interface DevicePairingState {
    data object Idle : DevicePairingState

    data class Scanning(
        val startedAtMillis: Long,
    ) : DevicePairingState

    data class Discovered(
        val devices: List<DeviceIdentity>,
        val updatedAtMillis: Long,
    ) : DevicePairingState

    data class Pairing(
        val identity: DeviceIdentity,
        val method: DevicePairingMethod,
    ) : DevicePairingState

    data class AwaitingSystemBond(
        val identity: DeviceIdentity,
    ) : DevicePairingState

    data class Verifying(
        val identity: DeviceIdentity,
    ) : DevicePairingState

    data class Paired(
        val identity: DeviceIdentity,
        val method: DevicePairingMethod,
        val pairedAtMillis: Long,
    ) : DevicePairingState

    data class Failed(
        val error: DeviceError,
    ) : DevicePairingState

    data object Cancelled : DevicePairingState
}
