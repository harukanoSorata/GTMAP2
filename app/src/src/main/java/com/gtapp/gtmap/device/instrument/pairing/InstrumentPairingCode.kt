package com.gtapp.gtmap.device.instrument.pairing

/** Validated payload printed by a GT投屏仪表. */
data class InstrumentPairingCode(
    val deviceId: String,
    val wifiMac: String,
    val bleMac: String,
    val version: Int,
)
