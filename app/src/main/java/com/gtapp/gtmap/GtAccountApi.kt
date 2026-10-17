/**
 * 账号登录、注册、远程令牌相关 HTTP API。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import android.os.Handler
import android.os.Looper
import com.gtapp.gtmap.core.net.GtHttpClient
import com.gtapp.gtmap.core.net.GtHttpException
import com.gtapp.gtmap.data.settings.AccountStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class GtAccountResult(
    val success: Boolean,
    val message: String,
    val account: LocalAccountState
)

class GtSessionException(val code: String, message: String) : IllegalStateException(message)

/** Small HTTP client for the GT app-user API. Requests never run on the UI thread. */
object GtAccountApi {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val client = GtHttpClient()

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
            val json = try {
                client.request(
                    method = "GET",
                    path = "/api/gt/app/me",
                    token = token,
                    connectTimeoutMs = 8_000,
                    readTimeoutMs = 8_000,
                )
            } catch (error: GtHttpException) {
                throw GtSessionException(
                    error.code ?: "SESSION_INVALID",
                    error.message ?: "登录状态验证失败",
                )
            }
            val codeNumber = json.optInt("code", -1)
            val codeText = json.optString("code").trim()
            val success = json.optBoolean("ok", false) || codeNumber == 0 || codeText == "0"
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
        }
    }

    private fun request(context: android.content.Context, action: String, body: JSONObject, callback: (GtAccountResult) -> Unit) {
        Thread {
            val result = runCatching {
                val json = try {
                    client.request(
                        method = "POST",
                        path = "/api/gt/app/auth/$action",
                        body = body,
                        connectTimeoutMs = 8_000,
                        readTimeoutMs = 8_000,
                    )
                } catch (error: GtHttpException) {
                    throw IllegalStateException(
                        "${error.code ?: "REQUEST_FAILED"}: ${error.message ?: "网络请求失败"}"
                    )
                }
                val codeNumber = json.optInt("code", -1)
                val codeText = json.optString("code").trim()
                val success = json.optBoolean("ok", false) || codeNumber == 0 || codeText == "0"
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