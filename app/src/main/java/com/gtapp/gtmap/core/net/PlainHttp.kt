package com.gtapp.gtmap.core.net

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Raw HTTP GET for OTA/update manifests where a JSON-only client is too narrow. */
internal fun httpGetText(
    url: String,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    userAgent: String? = null,
): String {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        useCaches = false
        if (userAgent != null) setRequestProperty("User-Agent", userAgent)
    }
    try {
        val code = connection.responseCode
        val body = readResponseBody(connection)
        if (code !in 200..299) throw IOException("HTTP $code")
        return body
    } finally {
        connection.disconnect()
    }
}

internal fun readResponseBody(connection: HttpURLConnection): String {
    val stream = if (connection.responseCode in 200..299) {
        connection.inputStream
    } else {
        connection.errorStream
    } ?: return ""
    return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
}
