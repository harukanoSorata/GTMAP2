package com.gtapp.gtmap.device.core

/** Product-specific static-data and vehicle-module binding boundary. */
interface DeviceBindingSource {
    val deviceType: DeviceType

    suspend fun toModulePayload(result: DevicePairingResult): Result<DeviceModulePayload>

    suspend fun bind(
        target: DeviceBindingTarget,
        payload: DeviceModulePayload,
    ): DeviceBindingResult

    suspend fun unbind(
        target: DeviceBindingTarget,
        identity: DeviceIdentity,
    ): DeviceBindingResult
}
