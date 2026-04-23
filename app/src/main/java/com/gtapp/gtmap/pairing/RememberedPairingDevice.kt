package com.gtapp.gtmap.pairing

data class RememberedPairingDevice(
    val deviceId: String,
    val wifiMac: String,
    val bleMac: String,
    val version: Int,
    val displayName: String,
    val lastConnectedAt: Long,
)

fun PairingQrPayload.toRememberedPairingDevice(
    lastConnectedAt: Long = System.currentTimeMillis()
): RememberedPairingDevice {
    val compactMac = bleMac.filter { it.isDigit() || it in 'A'..'F' }
    val suffix = compactMac.takeLast(4).ifBlank { "----" }
    return RememberedPairingDevice(
        deviceId = deviceId,
        wifiMac = wifiMac,
        bleMac = bleMac,
        version = version,
        displayName = suffix,
        lastConnectedAt = lastConnectedAt,
    )
}

fun RememberedPairingDevice.toPairingQrPayload(): PairingQrPayload {
    return PairingQrPayload(
        deviceId = deviceId,
        wifiMac = wifiMac,
        bleMac = bleMac,
        version = version,
    )
}
