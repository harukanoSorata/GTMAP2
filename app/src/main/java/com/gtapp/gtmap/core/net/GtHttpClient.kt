/**
 * HTTP 客户端与裸 GET/响应体读取。
 *
 * 边界：通用基础设施；不含业务。
 */
package com.gtapp.gtmap.core.net

import com.gtapp.gtmap.BuildConfig
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import java.io.IOException

/** Stable error shape shared by every app-facing HTTP API. */
class GtHttpException(
    val code: String?,
    message: String,
    val status: Int? = null,
) : IllegalStateException(message)

/**
 * The only place that owns HttpURLConnection concerns.
 *
 * APIs keep their product-specific success/code semantics; this client only
 * handles transport, timeouts, bearer auth, empty/invalid responses and the
 * 401/403 mapping.
 */
class GtHttpClient(
    private val baseUrl: String = BuildConfig.GT_API_BASE_URL,
) {
    fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        token: String? = null,
        connectTimeoutMs: Int = 8_000,
        readTimeoutMs: Int = 12_000,
        notFoundCode: String? = null,
    ): JSONObject {
        val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            body?.let { value ->
                connection.outputStream.use { output ->
                    output.write(value.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.let { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader -> reader.readText() }
            }.orEmpty()
            if (status == 404 && notFoundCode != null) {
                throw GtHttpException(notFoundCode, "资源不存在（HTTP 404）", status)
            }
            if (text.isBlank()) {
                val code = when (status) {
                    401 -> "TOKEN_EXPIRED"
                    403 -> "AUTH_REQUIRED"
                    404 -> "NOT_FOUND"
                    in 500..599 -> "SERVER_UNAVAILABLE"
                    else -> "EMPTY_RESPONSE"
                }
                throw GtHttpException(code, "服务器返回空响应（HTTP $status）", status)
            }
            val result = runCatching { JSONObject(text) }.getOrElse {
                throw GtHttpException(
                    if (status in 500..599) "SERVER_UNAVAILABLE" else "INVALID_RESPONSE",
                    "服务器返回了无效响应",
                    status,
                )
            }
            if (status == 401) throw GtHttpException("TOKEN_EXPIRED", "登录凭证已失效", status)
            if (status == 403) throw GtHttpException("AUTH_REQUIRED", "当前账号无权访问", status)
            return result
        } finally {
            connection.disconnect()
        }
    }
}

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
