/**
 * 本地账号状态、令牌与登录持久化。
 *
 * 边界：设置持久化；供业务层调用。
 */
package com.gtapp.gtmap.data.settings

import android.content.Context
import com.gtapp.gtmap.LocalAccountAuthResult
import com.gtapp.gtmap.LocalAccountState

/**
 * Account/token persistence only.
 *
 * Kept as a separate file so the future secure-storage migration (Keystore /
 * EncryptedSharedPreferences) touches one place instead of the settings god object.
 */
object AccountStore {
    private const val KEY_LOCAL_ACCOUNT_PHONE = "local_account_phone"
    private const val KEY_LOCAL_ACCOUNT_ID = "local_account_id"
    private const val KEY_LOCAL_ACCOUNT_USERNAME = "local_account_username"
    private const val KEY_LOCAL_ACCOUNT_PASSWORD = "local_account_password"
    private const val KEY_LOCAL_ACCOUNT_TOKEN = "local_account_token"
    private const val KEY_LOCAL_ACCOUNT_LOGGED_IN = "local_account_logged_in"
    private const val KEY_LOCAL_ACCOUNT_LAST_LOGIN_AT = "local_account_last_login_at"

    fun getLocalAccountState(context: Context): LocalAccountState {
        val prefs = context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
        return LocalAccountState(
            accountId = prefs.getString(KEY_LOCAL_ACCOUNT_ID, "").orEmpty(),
            username = prefs.getString(KEY_LOCAL_ACCOUNT_USERNAME, "").orEmpty(),
            phone = prefs.getString(KEY_LOCAL_ACCOUNT_PHONE, "").orEmpty(),
            loggedIn = prefs.getBoolean(KEY_LOCAL_ACCOUNT_LOGGED_IN, false),
            lastLoginAtMillis = prefs.getLong(KEY_LOCAL_ACCOUNT_LAST_LOGIN_AT, 0L),
        )
    }

    fun saveRemoteAccount(
        context: Context,
        username: String,
        phone: String,
        token: String,
        accountId: String? = null,
    ) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_LOCAL_ACCOUNT_ID, accountId?.trim().takeIf { !it.isNullOrBlank() })
            .putString(KEY_LOCAL_ACCOUNT_USERNAME, username)
            .putString(KEY_LOCAL_ACCOUNT_PHONE, phone)
            .putString(KEY_LOCAL_ACCOUNT_TOKEN, token)
            .remove(KEY_LOCAL_ACCOUNT_PASSWORD)
            .putBoolean(KEY_LOCAL_ACCOUNT_LOGGED_IN, true)
            .putLong(KEY_LOCAL_ACCOUNT_LAST_LOGIN_AT, System.currentTimeMillis())
            .apply()
    }

    fun getRemoteToken(context: Context): String =
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LOCAL_ACCOUNT_TOKEN, "").orEmpty()

    fun registerLocalAccount(context: Context, phone: String, password: String): LocalAccountAuthResult {
        val normalizedPhone = phone.trim()
        validateLocalAccountInput(normalizedPhone, password)?.let { message ->
            return LocalAccountAuthResult(false, message, getLocalAccountState(context))
        }
        val now = System.currentTimeMillis()
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOCAL_ACCOUNT_PHONE, normalizedPhone)
            .putString(KEY_LOCAL_ACCOUNT_PASSWORD, password)
            .putBoolean(KEY_LOCAL_ACCOUNT_LOGGED_IN, true)
            .putLong(KEY_LOCAL_ACCOUNT_LAST_LOGIN_AT, now)
            .apply()
        return LocalAccountAuthResult(true, "注册成功", getLocalAccountState(context))
    }

    fun loginLocalAccount(context: Context, phone: String, password: String): LocalAccountAuthResult {
        val normalizedPhone = phone.trim()
        validateLocalAccountInput(normalizedPhone, password)?.let { message ->
            return LocalAccountAuthResult(false, message, getLocalAccountState(context))
        }
        val prefs = context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
        val savedPhone = prefs.getString(KEY_LOCAL_ACCOUNT_PHONE, "").orEmpty()
        val savedPassword = prefs.getString(KEY_LOCAL_ACCOUNT_PASSWORD, "").orEmpty()
        if (savedPhone.isBlank() || savedPassword.isBlank()) {
            return LocalAccountAuthResult(false, "请先注册账号", getLocalAccountState(context))
        }
        if (normalizedPhone != savedPhone) {
            return LocalAccountAuthResult(false, "手机号未注册", getLocalAccountState(context))
        }
        if (password != savedPassword) {
            return LocalAccountAuthResult(false, "密码不正确", getLocalAccountState(context))
        }
        prefs.edit()
            .putBoolean(KEY_LOCAL_ACCOUNT_LOGGED_IN, true)
            .putLong(KEY_LOCAL_ACCOUNT_LAST_LOGIN_AT, System.currentTimeMillis())
            .apply()
        return LocalAccountAuthResult(true, "登录成功", getLocalAccountState(context))
    }

    fun logoutLocalAccount(context: Context): LocalAccountState {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_LOCAL_ACCOUNT_TOKEN)
            .putBoolean(KEY_LOCAL_ACCOUNT_LOGGED_IN, false)
            .apply()
        return getLocalAccountState(context)
    }

    private fun validateLocalAccountInput(phone: String, password: String): String? {
        if (phone.length != 11 || !phone.all { it.isDigit() }) {
            return "请输入 11 位手机号"
        }
        if (password.length < 6) {
            return "密码至少需要 6 位"
        }
        return null
    }
}
