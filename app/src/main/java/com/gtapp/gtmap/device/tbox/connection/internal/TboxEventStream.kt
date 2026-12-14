package com.gtapp.gtmap.device.tbox.connection.internal

import com.gtapp.gtmap.BuildConfig
import com.gtapp.gtmap.data.settings.AccountStore
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Long-lived Server-Sent Events subscription for device status pushes.
 *
 * The server fans out `deviceStatus` events (with the device timestamp) to the
 * bound users, so the APP updates immediately instead of polling /devices.
 */
internal object TboxEventStream {
    suspend fun connect(context: android.content.Context, onEvent: (JSONObject) -> Unit) =
        withContext(Dispatchers.IO) {
            val token = AccountStore.getRemoteToken(context)
            if (token.isBlank()) return@withContext
            val base = BuildConfig.GT_API_BASE_URL.trimEnd('/')
            val connection = (URL("$base/api/gt/app/events").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                // Do not use readTimeout = 0: a blocking infinite read cannot be
                // cancelled when the Activity pauses, so every app switch would
                // leak a blocked thread. A finite timeout lets lifecycle
                // cancellation reach the reconnect loop.
                readTimeout = 30_000
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                val reader = connection.inputStream.bufferedReader(Charsets.UTF_8)
                android.util.Log.i("TBOXDBG", "sse connected")
                val data = StringBuilder()
                while (currentCoroutineContext().isActive) {
                    val line = reader.readLine() ?: break
                    when {
                        line.isEmpty() -> {
                            if (data.isNotEmpty()) {
                                runCatching { JSONObject(data.toString()) }.getOrNull()?.let(onEvent)
                                data.clear()
                            }
                        }
                        line.startsWith("data:") -> data.append(line.removePrefix("data:").trim())
                    }
                }
            } finally {
                android.util.Log.i("TBOXDBG", "sse disconnected")
                runCatching { connection.disconnect() }
            }
        }
}
