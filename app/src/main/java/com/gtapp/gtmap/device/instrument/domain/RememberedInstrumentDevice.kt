package com.gtapp.gtmap.device.instrument.domain

import com.gtapp.gtmap.device.core.DeviceIdentity

/**
 * Static instrument identity remembered after provisioning.
 *
 * This model intentionally contains no hotspot, BLE, UDP or projection session
 * state. The legacy preference reader maps its existing fields into this model
 * without changing the stored schema.
 */
data class RememberedInstrumentDevice(
    val deviceId: String,
    val wifiMac: String,
    val bleMac: String,
    val ip: String,
    val port: Int,
    val lastSeenAtMillis: Long,
    val modelCode: String? = null,
)

data class InstrumentIdentitySnapshot(
    val identity: DeviceIdentity,
    val wifiMac: String,
    val bleMac: String,
    val ip: String,
    val port: Int,
    val firmwareVersion: String? = null,
    val lastSeenAtMillis: Long,
)
