/**
 * 车辆主机设置的本地缓存。
 *
 * 用于设置页打开时先显示上次值，并记录每个设置项最后一次成功设置时间。
 * 按 vehicleId 隔离；不参与协议解析。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import android.content.Context
import org.json.JSONObject

data class CachedHostSettings(
    val values: HostSettingsSnapshot = HostSettingsSnapshot(),
    val lastUpdatedAt: Long? = null,
    val lastSetAt: Map<Int, Long> = emptyMap(),
)

object HostSettingsStore {
    private const val PREFS_NAME = "gt_host_settings"
    private const val KEY_VALUES = "values"
    private const val KEY_UPDATED_AT = "updatedAt"
    private const val KEY_LAST_SET_AT = "lastSetAt"

    fun load(context: Context, vehicleId: String): CachedHostSettings {
        if (vehicleId.isBlank()) return CachedHostSettings()
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(vehicleId, null)
            ?: return CachedHostSettings()
        return runCatching {
            val root = JSONObject(raw)
            val values = root.optJSONObject(KEY_VALUES) ?: JSONObject()
            val lastSet = buildMap {
                root.optJSONObject(KEY_LAST_SET_AT)?.let { map ->
                    map.keys().forEach { key ->
                        key.toIntOrNull()?.let { command ->
                            map.optLong(key, 0L).takeIf { it > 0L }?.let { put(command, it) }
                        }
                    }
                }
            }
            CachedHostSettings(
                values = HostSettingsSnapshot(
                    shakeLevel = values.optInt("shakeLevel", 0).coerceIn(0, 3),
                    autoSensingLevel = values.optInt("autoSensingLevel", 2).coerceIn(0, 4),
                    alarmEnabled = values.optBoolean("alarmEnabled", false),
                    autoLockEnabled = values.optBoolean("autoLockEnabled", false),
                    leavePowerOff = values.optBoolean("leavePowerOff", false),
                    vibrationScanEnabled = values.optBoolean("vibrationScanEnabled", false),
                ),
                lastUpdatedAt = root.optLong(KEY_UPDATED_AT, 0L).takeIf { it > 0L },
                lastSetAt = lastSet,
            )
        }.getOrDefault(CachedHostSettings())
    }

    fun saveValues(
        context: Context,
        vehicleId: String,
        values: HostSettingsSnapshot,
        lastUpdatedAt: Long,
    ) {
        if (vehicleId.isBlank()) return
        val previous = load(context, vehicleId)
        write(context, vehicleId, values, lastUpdatedAt, previous.lastSetAt)
    }

    fun markSet(context: Context, vehicleId: String, command: Int, at: Long = System.currentTimeMillis()) {
        if (vehicleId.isBlank()) return
        val previous = load(context, vehicleId)
        write(context, vehicleId, previous.values, previous.lastUpdatedAt ?: 0L, previous.lastSetAt + (command to at))
    }

    fun saveAll(
        context: Context,
        vehicleId: String,
        values: HostSettingsSnapshot,
        lastUpdatedAt: Long?,
        lastSetAt: Map<Int, Long>,
    ) {
        if (vehicleId.isBlank()) return
        write(context, vehicleId, values, lastUpdatedAt ?: 0L, lastSetAt)
    }

    private fun write(
        context: Context,
        vehicleId: String,
        values: HostSettingsSnapshot,
        lastUpdatedAt: Long,
        lastSetAt: Map<Int, Long>,
    ) {
        val root = JSONObject()
            .put(KEY_VALUES, JSONObject()
                .put("shakeLevel", values.shakeLevel)
                .put("autoSensingLevel", values.autoSensingLevel)
                .put("alarmEnabled", values.alarmEnabled)
                .put("autoLockEnabled", values.autoLockEnabled)
                .put("leavePowerOff", values.leavePowerOff)
                .put("vibrationScanEnabled", values.vibrationScanEnabled))
            .put(KEY_UPDATED_AT, lastUpdatedAt)
            .put(KEY_LAST_SET_AT, JSONObject().also { map ->
                lastSetAt.forEach { (command, at) -> map.put(command.toString(), at) }
            })
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(vehicleId, root.toString())
            .apply()
    }
}
