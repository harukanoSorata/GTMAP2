package com.gtapp.gtmap

import android.os.Handler
import android.os.Looper
import com.gtapp.gtmap.data.settings.AccountStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class GtAccountResult(
    val success: Boolean,
    val message: String,
    val account: LocalAccountState
)

class GtSessionException(val code: String, message: String) : IllegalStateException(message)

/** Small HTTP client for the GT app-user API. Requests never run on the UI thread. */
object GtAccountApi {
    private val mainHandler = Handler(Looper.getMainLooper())

    fun register(context: android.content.Context, username: String, phone: String, password: String, callback: (GtAccountResult) -> Unit) {
        if (!username.matches(Regex("[A-Za-z0-9_]{3,64}"))) return callback(GtAccountResult(false, "用户名只能使用3-64位字母、数字或下划线", AccountStore.getLocalAccountState(context)))
        if (!phone.matches(Regex("1[3-9]\\d{9}"))) return callback(GtAccountResult(false, "请输入正确的11位手机号", AccountStore.getLocalAccountState(context)))
        if (password.length < 8) return callback(GtAccountResult(false, "密码至少需要8位", AccountStore.getLocalAccountState(context)))
        request(context, "register", JSONObject().put("username", username).put("phone", phone).put("password", password), callback)
    }

    fun login(context: android.content.Context, login: String, password: String, callback: (GtAccountResult) -> Unit) {
        if (login.isBlank() || password.isBlank()) return callback(GtAccountResult(false, "请输入手机号和密码", AccountStore.getLocalAccountState(context)))
        request(context, "login", JSONObject().put("phone", login).put("password", password), callback)
    }

    /** Verifies an already persisted token before any account-scoped cloud sync. */
    suspend fun validateSession(context: android.content.Context): Result<LocalAccountState> = withContext(Dispatchers.IO) {
        runCatching {
            val token = AccountStore.getRemoteToken(context).trim()
            if (token.isBlank()) throw GtSessionException("AUTH_REQUIRED", "登录凭证不存在")
            val connection = (URL(BuildConfig.GT_API_BASE_URL + "/api/gt/app/me").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() } }.orEmpty()
                val json = runCatching { JSONObject(response) }.getOrElse {
                    throw GtSessionException(if (status == 401 || status == 403) "TOKEN_EXPIRED" else "INVALID_RESPONSE", "服务器返回了无效的登录响应")
                }
                if (status == 401) throw GtSessionException("TOKEN_EXPIRED", json.optString("message").ifBlank { "登录凭证已失效" })
                if (status == 403) throw GtSessionException("AUTH_REQUIRED", json.optString("message").ifBlank { "当前账号无权访问" })
                val codeNumber = json.optInt("code", -1)
                val codeText = json.optString("code").trim()
                val success = status in 200..299 && (json.optBoolean("ok", false) || codeNumber == 0 || codeText == "0")
                if (!success) {
                    throw GtSessionException(
                        json.optString("code").takeIf { it.isNotBlank() } ?: "SESSION_INVALID",
                        json.optString("message").ifBlank { "登录状态验证失败" },
                    )
                }
                val data = json.optJSONObject("data") ?: json
                val user = data.optJSONObject("user") ?: json.optJSONObject("user") ?: data
                val accountId = user.optString("id").trim()
                if (accountId.isBlank()) throw GtSessionException("INVALID_RESPONSE", "服务器未返回 user.id")
                val current = AccountStore.getLocalAccountState(context)
                if (current.accountId.isNotBlank() && current.accountId != accountId) {
                    throw GtSessionException("ACCOUNT_SCOPE_MISMATCH", "登录账号与本地账号作用域不一致")
                }
                AccountStore.saveRemoteAccount(
                    context = context,
                    username = user.optString("username").ifBlank { current.username },
                    phone = user.optString("phone").ifBlank { current.phone },
                    token = token,
                    accountId = accountId,
                )
                AccountStore.getLocalAccountState(context)
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun request(context: android.content.Context, action: String, body: JSONObject, callback: (GtAccountResult) -> Unit) {
        Thread {
            val result = runCatching {
                val connection = (URL(BuildConfig.GT_API_BASE_URL + "/api/gt/app/auth/" + action).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
                    readTimeout = 8000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() } }.orEmpty()
                connection.disconnect()
                if (response.isBlank()) {
                    val code = when (status) { 401 -> "AUTH_REQUIRED"; 403 -> "AUTH_REQUIRED"; in 500..599 -> "SERVER_UNAVAILABLE"; else -> "EMPTY_RESPONSE" }
                    throw IllegalStateException("$code: 服务器返回空响应（HTTP $status）")
                }
                val json = runCatching { JSONObject(response) }.getOrElse {
                    throw IllegalStateException("INVALID_RESPONSE: 服务器返回了无效响应")
                }
                val codeNumber = json.optInt("code", -1)
                val codeText = json.optString("code").trim()
                val success = status in 200..299 && (json.optBoolean("ok", false) || codeNumber == 0 || codeText == "0")
                if (success) {
                    val data = json.optJSONObject("data") ?: json
                    val user = data.optJSONObject("user") ?: json.optJSONObject("user") ?: data
                    val token = data.optString("token").ifBlank { json.optString("token") }
                    val accountId = user.optString("id").trim()
                    if (token.isBlank() || accountId.isBlank()) {
                        throw IllegalStateException("登录协议错误：服务器未返回 user.id 或 token")
                    }
                    AccountStore.saveRemoteAccount(
                        context = context,
                        username = user.optString("username"),
                        phone = user.optString("phone"),
                        token = token,
                        accountId = accountId
                    )
                    GtAccountResult(true, if (action == "register") "注册成功" else "登录成功", AccountStore.getLocalAccountState(context))
                } else {
                    val message = json.optString("message")
                        .takeIf { it.isNotBlank() }
                        ?: json.optString("error").takeIf { it.isNotBlank() }
                        ?: "请求失败"
                    GtAccountResult(false, message, AccountStore.getLocalAccountState(context))
                }
            }.getOrElse { GtAccountResult(false, "网络请求失败：${it.message ?: it.javaClass.simpleName}", AccountStore.getLocalAccountState(context)) }
            mainHandler.post { callback(result) }
        }.start()
    }
}