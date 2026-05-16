package com.gtapp.gtmap.pairing

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class RememberedPairingDevice(
    val deviceId: String,
    val wifiMac: String,
    val bleMac: String,
    val ip: String,
    val port: Int,
    val lastSeenAtMillis: Long,
)

internal object PairingDeviceStore {
    private const val PREFS_NAME = "gtmap_pairing_devices"
    private const val KEY_DEVICES = "devices"
    private const val MAX_REMEMBERED_DEVICES = 6

    fun load(context: Context): List<RememberedPairingDevice> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DEVICES, "[]")
            .orEmpty()

        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val json = array.optJSONObject(index) ?: continue
                    val device = json.toRememberedDeviceOrNull() ?: continue
                    add(device)
                }
            }.sortedByDescending { it.lastSeenAtMillis }
        }.getOrDefault(emptyList())
    }

    fun upsert(context: Context, device: RememberedPairingDevice): List<RememberedPairingDevice> {
        val next = (listOf(device) + load(context).filterNot { it.deviceId == device.deviceId })
            .take(MAX_REMEMBERED_DEVICES)

        val array = JSONArray().apply {
            next.forEach { put(it.toJson()) }
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DEVICES, array.toString())
            .apply()
        return next
    }

    private fun RememberedPairingDevice.toJson(): JSONObject {
        return JSONObject()
            .put("device_id", deviceId)
            .put("wifi_mac", wifiMac)
            .put("ble_mac", bleMac)
            .put("ip", ip)
            .put("port", port)
            .put("last_seen_at", lastSeenAtMillis)
    }

    private fun JSONObject.toRememberedDeviceOrNull(): RememberedPairingDevice? {
        val deviceId = optString("device_id").takeIf { it.isNotBlank() } ?: return null
        val bleMac = optString("ble_mac").takeIf { it.isNotBlank() } ?: return null
        val ip = optString("ip").takeIf { it.isNotBlank() } ?: return null
        return RememberedPairingDevice(
            deviceId = deviceId,
            wifiMac = optString("wifi_mac"),
            bleMac = bleMac,
            ip = ip,
            port = optInt("port", 37021).takeIf { it in 1..65535 } ?: 37021,
            lastSeenAtMillis = optLong("last_seen_at", 0L),
        )
    }
}
