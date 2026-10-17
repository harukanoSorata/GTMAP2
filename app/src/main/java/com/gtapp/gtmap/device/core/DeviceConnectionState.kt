package com.gtapp.gtmap.device.core

/** State emitted by a product connection source. */
sealed interface DeviceConnectionState {
    data object Disconnected : DeviceConnectionState

    data class Connecting(
        val target: DeviceConnectionTarget,
        val startedAtMillis: Long,
    ) : DeviceConnectionState

    data class DiscoveringServices(
        val target: DeviceConnectionTarget,
    ) : DeviceConnectionState

    data class Authenticating(
        val target: DeviceConnectionTarget,
    ) : DeviceConnectionState

    data class Connected(
        val target: DeviceConnectionTarget,
        val connectedAtMillis: Long,
        val lastSeenAtMillis: Long = connectedAtMillis,
    ) : DeviceConnectionState

    data class Reconnecting(
        val target: DeviceConnectionTarget,
        val attempt: Int,
        val startedAtMillis: Long,
    ) : DeviceConnectionState

    data class Disconnecting(
        val target: DeviceConnectionTarget,
    ) : DeviceConnectionState

    data class Failed(
        val target: DeviceConnectionTarget?,
        val error: DeviceError,
    ) : DeviceConnectionState
}
