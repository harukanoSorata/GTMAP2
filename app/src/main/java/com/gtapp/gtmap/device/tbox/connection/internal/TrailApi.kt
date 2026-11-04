package com.gtapp.gtmap.device.tbox.connection.internal

import android.content.Context
import com.gtapp.gtmap.core.net.GtHttpClient
import com.gtapp.gtmap.data.settings.AccountStore
import org.json.JSONObject

/** Read-only client for the server-side 14-day trajectory store. */
internal object TrailApi {
    data class TrailSummary(
        val id: String,
        val startedAt: Long,
        val endedAt: Long,
        val pointCount: Int,
        val distanceM: Double,
    )

    data class TrailPoint(val ts: Long, val lat: Double, val lon: Double, val speedKph: Int)

    data class TrailDetail(val summary: TrailSummary, val points: List<TrailPoint>)

    private val client = GtHttpClient()
    private fun token(context: Context) = AccountStore.getRemoteToken(context)

    fun list(context: Context, deviceId: String, days: Int = 14): List<TrailSummary> {
        val to = System.currentTimeMillis()
        val from = to - days * 24L * 3600L * 1000L
        val result = client.request(
            method = "GET",
            path = "/api/gt/app/devices/$deviceId/trails?from=${iso(from)}&to=${iso(to)}&limit=200",
            token = token(context),
        )
        val items = result.optJSONObject("data")?.optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                add(
                    TrailSummary(
                        id = item.optString("id"),
                        startedAt = parseMillis(item.optString("startedAt")),
                        endedAt = parseMillis(item.optString("endedAt")),
                        pointCount = item.optInt("pointCount"),
                        distanceM = item.optDouble("distanceM"),
                    )
                )
            }
        }
    }

    fun detail(context: Context, trailId: String): TrailDetail? {
        val result = client.request(
            method = "GET",
            path = "/api/gt/app/trails/$trailId?maxPoints=800",
            token = token(context),
        )
        val data = result.optJSONObject("data") ?: return null
        val points = data.optJSONArray("points") ?: return null
        val summary = TrailSummary(
            id = data.optString("id"),
            startedAt = parseMillis(data.optString("startedAt")),
            endedAt = parseMillis(data.optString("endedAt")),
            pointCount = data.optInt("pointCount"),
            distanceM = data.optDouble("distanceM"),
        )
        return TrailDetail(
            summary = summary,
            points = buildList {
                for (i in 0 until points.length()) {
                    val p = points.optJSONObject(i) ?: continue
                    add(
                        TrailPoint(
                            ts = parseMillis(p.optString("ts")),
                            lat = p.optDouble("lat"),
                            lon = p.optDouble("lon"),
                            speedKph = p.optInt("speedKph"),
                        )
                    )
                }
            },
        )
    }

    private fun parseMillis(value: String): Long = runCatching {
        java.time.Instant.parse(value).toEpochMilli()
    }.getOrDefault(0L)

    private fun iso(epochMs: Long): String =
        java.time.Instant.ofEpochMilli(epochMs).toString()
}
