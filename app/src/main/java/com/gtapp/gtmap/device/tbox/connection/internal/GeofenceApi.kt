package com.gtapp.gtmap.device.tbox.connection.internal

import android.content.Context
import com.gtapp.gtmap.core.net.GtHttpClient
import com.gtapp.gtmap.data.settings.AccountStore
import org.json.JSONObject

/** APP client for the device-side geofence configuration. */
internal object GeofenceApi {
    data class Fence(
        val id: String,
        val name: String,
        val centerLat: Double,
        val centerLon: Double,
        val radiusM: Int,
        val bufferM: Int,
        val enabled: Boolean,
    )

    data class Alert(
        val fenceId: String,
        val type: String,
        val occurredAt: Long,
        val lat: Double?,
        val lon: Double?,
    )

    private val client = GtHttpClient()

    fun list(context: Context, deviceId: String): List<Fence> {
        val result = client.request(
            method = "GET",
            path = "/api/gt/app/devices/$deviceId/geofences",
            token = AccountStore.getRemoteToken(context),
        )
        val items = result.optJSONObject("data")?.optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                add(
                    Fence(
                        id = item.optString("id"),
                        name = item.optString("name"),
                        centerLat = item.optDouble("centerLat"),
                        centerLon = item.optDouble("centerLon"),
                        radiusM = item.optInt("radiusM"),
                        bufferM = item.optInt("bufferM"),
                        enabled = item.optBoolean("enabled", true),
                    )
                )
            }
        }
    }

    fun create(
        context: Context,
        deviceId: String,
        name: String,
        lat: Double,
        lon: Double,
        radiusM: Int,
        bufferM: Int = 50,
    ): Fence {
        val body = JSONObject()
            .put("name", name)
            .put("centerLat", lat)
            .put("centerLon", lon)
            .put("radiusM", radiusM)
            .put("bufferM", bufferM)
            .put("enabled", true)
        val result = client.request(
            method = "POST",
            path = "/api/gt/app/devices/$deviceId/geofences",
            body = body,
            token = AccountStore.getRemoteToken(context),
        )
        val item = result.optJSONObject("data") ?: JSONObject()
        return Fence(
            id = item.optString("id"),
            name = item.optString("name"),
            centerLat = item.optDouble("centerLat"),
            centerLon = item.optDouble("centerLon"),
            radiusM = item.optInt("radiusM"),
            bufferM = item.optInt("bufferM"),
            enabled = item.optBoolean("enabled", true),
        )
    }

    fun delete(context: Context, deviceId: String, fenceId: String) {
        client.request(
            method = "DELETE",
            path = "/api/gt/app/devices/$deviceId/geofences/$fenceId",
            token = AccountStore.getRemoteToken(context),
        )
    }

    fun alerts(context: Context, deviceId: String): List<Alert> {
        val result = client.request(
            method = "GET",
            path = "/api/gt/app/devices/$deviceId/geofence-events?limit=50",
            token = AccountStore.getRemoteToken(context),
        )
        val items = result.optJSONObject("data")?.optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                add(
                    Alert(
                        fenceId = item.optString("geofenceId"),
                        type = item.optString("eventType"),
                        occurredAt = runCatching { java.time.Instant.parse(item.optString("occurredAt")).toEpochMilli() }.getOrDefault(0L),
                        lat = if (item.has("lat") && !item.isNull("lat")) item.optDouble("lat") else null,
                        lon = if (item.has("lon") && !item.isNull("lon")) item.optDouble("lon") else null,
                    )
                )
            }
        }
    }
}
