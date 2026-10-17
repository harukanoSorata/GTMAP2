package com.gtapp.gtmap.device.instrument.pairing

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** Pure parser for the instrument QR format; it has no Android or network dependency. */
object InstrumentQrCodeParser {
    fun parse(raw: String?): InstrumentPairingCode? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.scheme != "gtstream" || uri.host != "pair") return null

        val query = parseQuery(uri.rawQuery)
        val deviceId = query["device_id"]?.trim().orEmpty()
        val wifiMac = query["wifi_mac"]?.trim()?.uppercase(Locale.US).orEmpty()
        val bleMac = query["ble_mac"]?.trim()?.uppercase(Locale.US).orEmpty()
        val version = query["ver"]?.toIntOrNull() ?: 1
        if (!isValidDeviceId(deviceId) || !isValidMac(wifiMac) || !isValidMac(bleMac)) return null
        return InstrumentPairingCode(deviceId, wifiMac, bleMac, version)
    }

    private fun isValidDeviceId(value: String): Boolean {
        if (!value.startsWith("GTSTREAM_")) return false
        val suffix = value.removePrefix("GTSTREAM_")
        return suffix.length == 6 && suffix.all { it.isDigit() || it in 'A'..'F' }
    }

    private fun isValidMac(value: String): Boolean {
        val parts = value.split(':')
        return parts.size == 6 && parts.all { part ->
            part.length == 2 && part.all { it.isDigit() || it in 'A'..'F' }
        }
    }

    private fun parseQuery(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return buildMap {
            raw.split('&').forEach { entry ->
                val separator = entry.indexOf('=')
                if (separator <= 0) return@forEach
                val key = decode(entry.substring(0, separator)) ?: return@forEach
                val value = decode(entry.substring(separator + 1)) ?: return@forEach
                if (key !in this) put(key, value)
            }
        }
    }

    private fun decode(value: String): String? = runCatching {
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    }.getOrNull()
}
