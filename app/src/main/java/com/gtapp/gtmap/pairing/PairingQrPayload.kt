package com.gtapp.gtmap.pairing

import android.net.Uri
import java.util.Locale

data class PairingQrPayload(
    val deviceId: String,
    val wifiMac: String,
    val bleMac: String,
    val version: Int,
)

fun parsePairingQrPayload(raw: String?): PairingQrPayload? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) {
        return null
    }

    val uri = runCatching { Uri.parse(text) }.getOrNull() ?: return null
    if (uri.scheme != "gtstream" || uri.host != "pair") {
        return null
    }

    val deviceId = uri.getQueryParameter("device_id")?.trim().orEmpty()
    val wifiMac = uri.getQueryParameter("wifi_mac")?.trim()?.uppercase(Locale.US).orEmpty()
    val bleMac = uri.getQueryParameter("ble_mac")?.trim()?.uppercase(Locale.US).orEmpty()
    val version = uri.getQueryParameter("ver")?.toIntOrNull() ?: 1
    if (!isValidPairingDeviceId(deviceId) || !isValidMacAddress(wifiMac) || !isValidMacAddress(bleMac)) {
        return null
    }

    return PairingQrPayload(
        deviceId = deviceId,
        wifiMac = wifiMac,
        bleMac = bleMac,
        version = version,
    )
}

private fun isValidPairingDeviceId(deviceId: String): Boolean {
    if (!deviceId.startsWith("GTSTREAM_")) {
        return false
    }
    val suffix = deviceId.removePrefix("GTSTREAM_")
    if (suffix.length != 6) {
        return false
    }
    return suffix.all { it.isDigit() || it in 'A'..'F' }
}

private fun isValidMacAddress(mac: String): Boolean {
    val parts = mac.split(':')
    if (parts.size != 6) {
        return false
    }
    return parts.all { part ->
        part.length == 2 && part.all { ch -> ch.isDigit() || ch in 'A'..'F' }
    }
}