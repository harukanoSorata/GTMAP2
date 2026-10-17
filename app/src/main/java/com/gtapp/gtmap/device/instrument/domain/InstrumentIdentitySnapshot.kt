package com.gtapp.gtmap.device.instrument.domain

import com.gtapp.gtmap.device.core.DeviceIdentity

data class InstrumentIdentitySnapshot(
    val identity: DeviceIdentity,
    val wifiMac: String,
    val bleMac: String,
    val ip: String,
    val port: Int,
    val firmwareVersion: String? = null,
    val lastSeenAtMillis: Long,
)
