package com.gtapp.gtmap.device.core

sealed interface DeviceConnectionResult {
    data class Connected(
        val target: DeviceConnectionTarget,
        val connectedAtMillis: Long,
    ) : DeviceConnectionResult

    data class Disconnected(
        val target: DeviceConnectionTarget,
        val disconnectedAtMillis: Long,
    ) : DeviceConnectionResult

    data class Failed(
        val target: DeviceConnectionTarget?,
        val error: DeviceError,
    ) : DeviceConnectionResult

    data object Cancelled : DeviceConnectionResult
}
