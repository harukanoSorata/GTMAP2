package com.gtapp.gtmap.device.core

import kotlinx.coroutines.flow.StateFlow

/** Product-specific transport boundary. Implementations must use the explicit target. */
interface DeviceConnectionSource {
    val deviceType: DeviceType

    fun observeState(): StateFlow<DeviceConnectionState>

    suspend fun connect(target: DeviceConnectionTarget): DeviceConnectionResult

    suspend fun disconnect(target: DeviceConnectionTarget): DeviceConnectionResult
}
