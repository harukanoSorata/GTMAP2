/**
 * 旧版本车辆偏好读取/迁移辅助。
 *
 * 边界：车辆域数据/运行时；设备协议在 device 层。
 */
package com.gtapp.gtmap.vehicle.data.legacy

import android.content.Context
import com.gtapp.gtmap.device.bikelock.connection.BikeLockProfile
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.tbox.connection.internal.TboxDevice
import org.json.JSONArray

/** Read-only compatibility readers for the pre-vehicle-container preferences. */
class LegacyBikeLockReader(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("bike_lock_store", Context.MODE_PRIVATE)

    fun read(): List<BikeLockSavedDevice> = runCatching {
        val array = JSONArray(preferences.getString("devices", null) ?: return emptyList())
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val loaded = BikeLockSavedDevice(
                    address = item.optString("address"),
                    name = item.optString("name", item.optString("address")),
                    profile = runCatching { BikeLockProfile.valueOf(item.optString("profile")) }.getOrDefault(BikeLockProfile.UNSUPPORTED),
                    systemBonded = item.optBoolean("systemBonded", true),
                    vehicleModelCode = item.optString("vehicleModelCode").takeIf { it.isNotBlank() },
                    vehicleBrand = item.optString("vehicleBrand").takeIf { it.isNotBlank() },
                    vehicleVersion = item.optInt("vehicleVersion").takeIf { item.has("vehicleVersion") && !item.isNull("vehicleVersion") },
                    vehicleHostsUpVersion = item.optInt("vehicleHostsUpVersion").takeIf { item.has("vehicleHostsUpVersion") && !item.isNull("vehicleHostsUpVersion") },
                    vehiclePageKey = item.optString("vehiclePageKey").takeIf { it.isNotBlank() },
                    vehicleImageAsset = item.optString("vehicleImageAsset").takeIf { it.isNotBlank() },
                    identityConfirmedAt = item.optLong("identityConfirmedAt", 0L),
                    lastSuccessfulConnectionAt = item.optLong("lastSuccessfulConnectionAt", 0L),
                    lastSelectedAt = item.optLong("lastSelectedAt", 0L),
                )
                add(if (loaded.vehicleModelCode == null && loaded.vehicleBrand != null && loaded.vehicleHostsUpVersion != null) {
                    loaded.copy(vehicleModelCode = loaded.vehicleBrand.trim().uppercase() + loaded.vehicleHostsUpVersion.coerceAtLeast(0).toString().padStart(2, '0'))
                } else loaded)
            }
        }
    }.getOrDefault(emptyList())
}

class LegacyTboxReader(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("gtmap_tbox", Context.MODE_PRIVATE)

    fun read(): List<TboxDevice> = runCatching {
        val array = JSONArray(preferences.getString("devices", "[]") ?: "[]")
        buildList { for (index in 0 until array.length()) array.optJSONObject(index)?.let { item ->
            add(TboxDevice(
                id = item.optString("id"), moduleSn = item.optString("moduleSn"), displayName = item.optString("displayName"),
                online = item.optBoolean("online"), lastMessageAt = item.optString("lastMessageAt").takeIf { it.isNotBlank() && it != "null" },
                latitude = item.optDouble("latitude").takeIf { it.isFinite() }, longitude = item.optDouble("longitude").takeIf { it.isFinite() },
                locationUpdatedAt = item.optLong("locationUpdatedAt").takeIf { it > 0L },
            ))
        } }
    }.getOrDefault(emptyList())
}

data class LegacyInstrumentRecord(
    val deviceId: String,
    val wifiMac: String,
    val bleMac: String,
    val ip: String,
    val port: Int,
    val lastSeenAtMillis: Long,
)

class LegacyInstrumentReader(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("gtmap_pairing_devices", Context.MODE_PRIVATE)

    fun read(): List<LegacyInstrumentRecord> = runCatching {
        val array = JSONArray(preferences.getString("devices", "[]") ?: "[]")
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("device_id").takeIf { it.isNotBlank() } ?: continue
                val ble = item.optString("ble_mac").takeIf { it.isNotBlank() } ?: continue
                val ip = item.optString("ip").takeIf { it.isNotBlank() } ?: continue
                add(LegacyInstrumentRecord(id, item.optString("wifi_mac"), ble, ip, item.optInt("port", 37021).takeIf { it in 1..65535 } ?: 37021, item.optLong("last_seen_at", 0L)))
            }
        }
    }.getOrDefault(emptyList())
}
