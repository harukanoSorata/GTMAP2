package com.gtapp.gtmap.device.tbox.domain

import com.gtapp.gtmap.device.core.DeviceIdentity

data class TboxIdentitySnapshot(
    val identity: DeviceIdentity,
    val serverDeviceId: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationUpdatedAt: Long? = null,
    val hostProductCode: String? = null,
    val hostModelCode: String? = null,
    val hostVersionHigh: Int? = null,
    val hostVersionLow: Int? = null,
    val hostModuleVersion: Int? = null,
    val hostFirmware: String? = null,
    val hostIdentityUpdatedAt: Long? = null,
)
