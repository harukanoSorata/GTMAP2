package com.gtapp.gtmap.device.bikelock.domain

import com.gtapp.gtmap.device.core.DeviceIdentity

data class BikeLockIdentitySnapshot(
    val identity: DeviceIdentity,
    val profile: String,
    val vehicleBrand: String? = null,
    val vehicleVersion: Int? = null,
    val hostsUpVersion: Int? = null,
    val confirmedAtMillis: Long = 0L,
)
