package com.gtapp.gtmap

import android.content.Context
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.TransportMode
import org.json.JSONArray
import org.json.JSONObject

data class LocalAccountState(
    val accountId: String = "",
    val username: String = "",
    val phone: String = "",
    val loggedIn: Boolean = false,
    val lastLoginAtMillis: Long = 0L
)

data class LocalAccountAuthResult(
    val success: Boolean,
    val message: String,
    val account: LocalAccountState
)

object SettingsStore {
    const val MAX_CAST_JPEG_QUALITY = 50

    private const val PREFS_NAME = "gtmap_settings"
    private val DEFAULT_CAST_TRANSPORT = TransportMode.UDP
    private const val DEFAULT_CAST_PREPROCESS_VALUE = 0
    // 低分辨率投屏是本轮性能验证留下的实验项：ESP32S3 端会把小 JPEG 拉伸回 800x480。
    // 实测画面明显发糊，所以当前默认保持 100%，只保留开关/数值以便后续重新评估。
    private const val DEFAULT_CAST_RESOLUTION_PERCENT = 100
    private const val LOW_RES_CAST_EXPERIMENT_ENABLED = false
    private const val CAST_ROI_FEATURE_ENABLED = false
    private const val DEFAULT_CAST_ROI_BLOCK_SIZE = 16
    private const val KEY_DARK_MODE_ENABLED = "dark_mode_enabled"
    private const val KEY_REMOTE_THEME_MODE = "remote_theme_mode"
    private const val KEY_SHOW_GPS_INFO = "show_gps_info"
    private const val KEY_CAST_ENABLED = "cast_enabled"
    private const val KEY_STREAM_MODE_SELECTED = "stream_mode_selected"
    private const val KEY_CAST_TARGET_IP = "cast_target_ip"
    private const val KEY_CAST_TARGET_PORT = "cast_target_port"
    private const val KEY_CAST_JPEG_QUALITY = "cast_jpeg_quality"
    private const val KEY_CAST_RESOLUTION_PERCENT = "cast_resolution_percent"
    private const val KEY_CAST_TRANSPORT = "cast_transport_v2"
    private const val KEY_CAST_GRAYSCALE = "cast_grayscale"
    private const val KEY_CAST_ROI_ENABLED = "cast_roi_enabled"
    private const val KEY_CAST_ROI_BLOCK_W = "cast_roi_block_w"
    private const val KEY_CAST_ROI_BLOCK_H = "cast_roi_block_h"
    private const val KEY_CAST_POSTERIZE_STEP = "cast_posterize_step"
    private const val KEY_CAST_CONTRAST_PERCENT = "cast_contrast_percent"
    private const val KEY_CAST_SATURATION_PERCENT = "cast_saturation_percent"
    private const val KEY_CAST_SHARPEN_PERCENT = "cast_sharpen_percent"
    private const val KEY_PERMISSION_REQUESTED_PREFIX = "permission_requested_"
    private const val KEY_SAVED_HOME_PLACE = "saved_home_place"
    private const val KEY_SAVED_COMPANY_PLACES = "saved_company_places"
    private const val KEY_SAVED_FREQUENT_PLACES = "saved_frequent_places"
    private const val KEY_ADVANCED_OPTIONS_UNLOCKED = "advanced_options_unlocked"
    private const val KEY_SHOW_BIKE_LOCK_COMMUNICATION_LOGS = "show_bike_lock_communication_logs"
    private const val KEY_EXPERIENCE_PLAN_ENABLED = "experience_plan_enabled"
    private const val KEY_LOCAL_ACCOUNT_PHONE = "local_account_phone"
    private const val KEY_LOCAL_ACCOUNT_ID = "local_account_id"
    private const val KEY_LOCAL_ACCOUNT_USERNAME = "local_account_username"
    private const val KEY_LOCAL_ACCOUNT_PASSWORD = "local_account_password"
    private const val KEY_LOCAL_ACCOUNT_TOKEN = "local_account_token"
    private const val KEY_LOCAL_ACCOUNT_LOGGED_IN = "local_account_logged_in"
    private const val KEY_LOCAL_ACCOUNT_LAST_LOGIN_AT = "local_account_last_login_at"
    private const val AMAP_NAVI_PREFS_NAME = "NAVI_STRATEGY"
    private const val AMAP_NAVI_KEY_DAY_NIGHT_MODE = "DAY_NIGHT_MODE"
    private const val AMAP_NAVI_MAP_STYLE_DAY = 1
    private const val AMAP_NAVI_MAP_STYLE_NIGHT = 2

    fun isDarkModeEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DARK_MODE_ENABLED, false)
    }

    fun setDarkModeEnabled(context: Context, enabled: Boolean) {
        syncAmapNaviDayNightMode(context, enabled)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_MODE_ENABLED, enabled)
            .putString(
                KEY_REMOTE_THEME_MODE,
                if (enabled) RemoteThemeMode.Night.wireValue else RemoteThemeMode.Day.wireValue
            )
            .apply()
    }

    fun getRemoteThemeMode(context: Context): RemoteThemeMode {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return when (prefs.getString(KEY_REMOTE_THEME_MODE, null)) {
            RemoteThemeMode.Night.wireValue -> RemoteThemeMode.Night
            RemoteThemeMode.Auto.wireValue -> RemoteThemeMode.Auto
            RemoteThemeMode.Day.wireValue -> RemoteThemeMode.Day
            else -> if (prefs.getBoolean(KEY_DARK_MODE_ENABLED, false)) {
                RemoteThemeMode.Night
            } else {
                RemoteThemeMode.Day
            }
        }
    }

    fun setRemoteThemeMode(context: Context, mode: RemoteThemeMode, effectiveNight: Boolean) {
        syncAmapNaviDayNightMode(context, effectiveNight)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_REMOTE_THEME_MODE, mode.wireValue)
            .putBoolean(KEY_DARK_MODE_ENABLED, effectiveNight)
            .apply()
    }

    fun syncAmapNaviDayNightMode(context: Context, enabled: Boolean) {
        // 高德导航 SDK 初始化 AMapNaviView 时会读取这组内部偏好并覆盖传入的 ViewOptions。
        context.getSharedPreferences(AMAP_NAVI_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(
                AMAP_NAVI_KEY_DAY_NIGHT_MODE,
                if (enabled) AMAP_NAVI_MAP_STYLE_NIGHT else AMAP_NAVI_MAP_STYLE_DAY
            )
            .apply()
    }

    fun isShowGpsInfo(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOW_GPS_INFO, false)
    }

    fun setShowGpsInfo(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOW_GPS_INFO, enabled)
            .apply()
    }

    fun isCastEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_ENABLED, true)
    }

    fun setCastEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_ENABLED, enabled)
            .apply()
    }

    fun isStreamModeSelected(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return if (prefs.contains(KEY_STREAM_MODE_SELECTED)) {
            prefs.getBoolean(KEY_STREAM_MODE_SELECTED, true)
        } else {
            isCastEnabled(context)
        }
    }

    fun setStreamModeSelected(context: Context, selected: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_STREAM_MODE_SELECTED, selected)
            .apply()
    }

    fun getCastTargetIp(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CAST_TARGET_IP, "") ?: ""
    }

    fun setCastTargetIp(context: Context, ip: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CAST_TARGET_IP, ip)
            .apply()
    }

    fun getCastTargetPort(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_CAST_TARGET_PORT)) {
            return defaultPortForTransport(getCastTransport(context))
        }
        val stored = prefs.getInt(KEY_CAST_TARGET_PORT, defaultPortForTransport(getCastTransport(context)))
        return normalizeCastTargetPort(stored, getCastTransport(context))
    }

    fun setCastTargetPort(context: Context, port: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_TARGET_PORT, port)
            .apply()
    }

    fun getCastJpegQuality(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_JPEG_QUALITY, 30)
            .let(::normalizeCastJpegQuality)
    }

    fun setCastJpegQuality(context: Context, quality: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_JPEG_QUALITY, normalizeCastJpegQuality(quality))
            .apply()
    }

    fun normalizeCastJpegQuality(quality: Int): Int {
        return quality.coerceIn(0, MAX_CAST_JPEG_QUALITY)
    }

    fun getCastResolutionPercent(context: Context): Int {
        if (!LOW_RES_CAST_EXPERIMENT_ENABLED) {
            return DEFAULT_CAST_RESOLUTION_PERCENT
        }
        return normalizeCastResolutionPercent(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_CAST_RESOLUTION_PERCENT, DEFAULT_CAST_RESOLUTION_PERCENT)
        )
    }

    fun setCastResolutionPercent(context: Context, percent: Int) {
        val storedPercent = if (LOW_RES_CAST_EXPERIMENT_ENABLED) {
            normalizeCastResolutionPercent(percent)
        } else {
            DEFAULT_CAST_RESOLUTION_PERCENT
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_RESOLUTION_PERCENT, storedPercent)
            .apply()
    }

    fun normalizeCastResolutionPercent(percent: Int): Int {
        if (!LOW_RES_CAST_EXPERIMENT_ENABLED) {
            return DEFAULT_CAST_RESOLUTION_PERCENT
        }
        // 低分辨率实验档位只允许 50%~100% 的 10% 步进；默认入口仍是 100%。
        return ((percent.coerceIn(50, 100) + 5) / 10) * 10
    }

    fun isCastGrayscale(context: Context): Boolean {
        return false
    }

    fun setCastGrayscale(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_GRAYSCALE, enabled)
            .apply()
    }

    fun isCastRoiEnabled(context: Context): Boolean {
        return CAST_ROI_FEATURE_ENABLED && context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_ROI_ENABLED, false)
    }

    fun setCastRoiEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_ROI_ENABLED, enabled && CAST_ROI_FEATURE_ENABLED)
            .apply()
    }

    fun getCastRoiBlockWidth(context: Context): Int {
        if (!CAST_ROI_FEATURE_ENABLED) {
            return DEFAULT_CAST_ROI_BLOCK_SIZE
        }
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_ROI_BLOCK_W, DEFAULT_CAST_ROI_BLOCK_SIZE)
    }

    fun setCastRoiBlockWidth(context: Context, value: Int) {
        val storedValue = if (CAST_ROI_FEATURE_ENABLED) value else DEFAULT_CAST_ROI_BLOCK_SIZE
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_ROI_BLOCK_W, storedValue)
            .apply()
    }

    fun getCastRoiBlockHeight(context: Context): Int {
        if (!CAST_ROI_FEATURE_ENABLED) {
            return DEFAULT_CAST_ROI_BLOCK_SIZE
        }
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_ROI_BLOCK_H, DEFAULT_CAST_ROI_BLOCK_SIZE)
    }

    fun setCastRoiBlockHeight(context: Context, value: Int) {
        val storedValue = if (CAST_ROI_FEATURE_ENABLED) value else DEFAULT_CAST_ROI_BLOCK_SIZE
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_ROI_BLOCK_H, storedValue)
            .apply()
    }

    fun enforceCastRoiDisabled(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_ROI_ENABLED, false)
            .putInt(KEY_CAST_ROI_BLOCK_W, DEFAULT_CAST_ROI_BLOCK_SIZE)
            .putInt(KEY_CAST_ROI_BLOCK_H, DEFAULT_CAST_ROI_BLOCK_SIZE)
            .apply()
    }

    fun getCastPosterizeStep(context: Context): Int {
        return DEFAULT_CAST_PREPROCESS_VALUE
    }

    fun setCastPosterizeStep(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_POSTERIZE_STEP, value.coerceIn(0, 32))
            .apply()
    }

    fun getCastContrastPercent(context: Context): Int {
        return DEFAULT_CAST_PREPROCESS_VALUE
    }

    fun setCastContrastPercent(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_CONTRAST_PERCENT, value.coerceIn(0, 220))
            .apply()
    }

    fun getCastSaturationPercent(context: Context): Int {
        return DEFAULT_CAST_PREPROCESS_VALUE
    }

    fun setCastSaturationPercent(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_SATURATION_PERCENT, value.coerceIn(0, 180))
            .apply()
    }

    fun getCastSharpenPercent(context: Context): Int {
        return DEFAULT_CAST_PREPROCESS_VALUE
    }

    fun setCastSharpenPercent(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_SHARPEN_PERCENT, value.coerceIn(0, 100))
            .apply()
    }

    fun getCastTransport(context: Context): TransportMode {
        return DEFAULT_CAST_TRANSPORT
    }

    fun setCastTransport(context: Context, mode: TransportMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CAST_TRANSPORT, mode.name)
            .putInt(KEY_CAST_TARGET_PORT, defaultPortForTransport(mode))
            .apply()
    }

    fun defaultPortForTransport(mode: TransportMode): Int {
        return when (mode) {
            TransportMode.UDP -> ScreencastProtocol.UDP_DATA_PORT
            TransportMode.KCP -> ScreencastProtocol.KCP_DATA_PORT
            TransportMode.TCP -> ScreencastProtocol.TCP_PORT
        }
    }

    fun normalizeCastTargetPort(port: Int, mode: TransportMode): Int {
        if (port !in 1..65535) {
            return defaultPortForTransport(mode)
        }
        return when (mode) {
            TransportMode.UDP -> {
                if (port == ScreencastProtocol.KCP_DATA_PORT || port == ScreencastProtocol.TCP_PORT) {
                    ScreencastProtocol.UDP_DATA_PORT
                } else {
                    port
                }
            }
            TransportMode.KCP -> {
                if (port == ScreencastProtocol.UDP_DATA_PORT || port == ScreencastProtocol.TCP_PORT) {
                    ScreencastProtocol.KCP_DATA_PORT
                } else {
                    port
                }
            }
            TransportMode.TCP -> port
        }
    }

    fun hasRequestedPermission(context: Context, permission: String): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(permissionRequestKey(permission), false)
    }

    fun markPermissionRequested(context: Context, permission: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(permissionRequestKey(permission), true)
            .apply()
    }

    private fun permissionRequestKey(permission: String): String {
        return KEY_PERMISSION_REQUESTED_PREFIX + permission.replace('.', '_')
    }

    fun getHomePlace(context: Context): SearchResultItem? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SAVED_HOME_PLACE, null)
            ?: return null
        return raw.toSearchResultItemOrNull()
    }

    fun setHomePlace(context: Context, item: SearchResultItem?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SAVED_HOME_PLACE, item?.toJsonString())
            .apply()
    }

    fun getCompanyPlaces(context: Context): List<SearchResultItem> {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SAVED_COMPANY_PLACES, "[]")
            .orEmpty()
            .toSearchResultItemList()
    }

    fun setCompanyPlaces(context: Context, items: List<SearchResultItem>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SAVED_COMPANY_PLACES, items.toJsonArrayString())
            .apply()
    }

    fun getFrequentPlaces(context: Context): List<SearchResultItem> {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SAVED_FREQUENT_PLACES, "[]")
            .orEmpty()
            .toSearchResultItemList()
    }

    fun setFrequentPlaces(context: Context, items: List<SearchResultItem>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SAVED_FREQUENT_PLACES, items.toJsonArrayString())
            .apply()
    }

    fun isAdvancedOptionsUnlocked(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ADVANCED_OPTIONS_UNLOCKED, false)
    }

    fun setAdvancedOptionsUnlocked(context: Context, unlocked: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ADVANCED_OPTIONS_UNLOCKED, unlocked)
            .apply()
    }

    fun isBikeLockCommunicationLogsEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOW_BIKE_LOCK_COMMUNICATION_LOGS, false)
    }

    fun setBikeLockCommunicationLogsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOW_BIKE_LOCK_COMMUNICATION_LOGS, enabled)
            .apply()
    }

    fun isExperiencePlanEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_EXPERIENCE_PLAN_ENABLED, true)
    }

    fun setExperiencePlanEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_EXPERIENCE_PLAN_ENABLED, enabled)
            .apply()
    }

    fun getLocalAccountState(context: Context): LocalAccountState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return LocalAccountState(
            accountId = prefs.getString(KEY_LOCAL_ACCOUNT_ID, "").orEmpty(),
            username = prefs.getString(KEY_LOCAL_ACCOUNT_USERNAME, "").orEmpty(),
            phone = prefs.getString(KEY_LOCAL_ACCOUNT_PHONE, "").orEmpty(),
            loggedIn = prefs.getBoolean(KEY_LOCAL_ACCOUNT_LOGGED_IN, false),
            lastLoginAtMillis = prefs.getLong(KEY_LOCAL_ACCOUNT_LAST_LOGIN_AT, 0L)
        )
    }

    fun saveRemoteAccount(context: Context, username: String, phone: String, token: String, accountId: String? = null) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_LOCAL_ACCOUNT_ID, accountId?.trim().takeIf { !it.isNullOrBlank() })
            .putString(KEY_LOCAL_ACCOUNT_USERNAME, username)
            .putString(KEY_LOCAL_ACCOUNT_PHONE, phone)
            .putString(KEY_LOCAL_ACCOUNT_TOKEN, token)
            .remove(KEY_LOCAL_ACCOUNT_PASSWORD)
            .putBoolean(KEY_LOCAL_ACCOUNT_LOGGED_IN, true)
            .putLong(KEY_LOCAL_ACCOUNT_LAST_LOGIN_AT, System.currentTimeMillis())
            .apply()
    }

    fun getRemoteToken(context: Context): String = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KEY_LOCAL_ACCOUNT_TOKEN, "").orEmpty()

    fun registerLocalAccount(context: Context, phone: String, password: String): LocalAccountAuthResult {
        val normalizedPhone = phone.trim()
        validateLocalAccountInput(normalizedPhone, password)?.let { message ->
            return LocalAccountAuthResult(false, message, getLocalAccountState(context))
        }
        val now = System.currentTimeMillis()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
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
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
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
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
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

private fun SearchResultItem.toJsonString(): String {
    return JSONObject()
        .put("name", name)
        .put("address", address)
        .put("lat", lat)
        .put("lng", lng)
        .toString()
}

private fun List<SearchResultItem>.toJsonArrayString(): String {
    return JSONArray().apply {
        forEach { item ->
            put(JSONObject(item.toJsonString()))
        }
    }.toString()
}

private fun String.toSearchResultItemOrNull(): SearchResultItem? {
    return runCatching {
        val json = JSONObject(this)
        SearchResultItem(
            name = json.optString("name"),
            address = json.optString("address"),
            lat = json.optDouble("lat"),
            lng = json.optDouble("lng")
        )
    }.getOrNull()
}

private fun String.toSearchResultItemList(): List<SearchResultItem> {
    return runCatching {
        val array = JSONArray(this)
        buildList {
            for (index in 0 until array.length()) {
                val json = array.optJSONObject(index) ?: continue
                add(
                    SearchResultItem(
                        name = json.optString("name"),
                        address = json.optString("address"),
                        lat = json.optDouble("lat"),
                        lng = json.optDouble("lng")
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}
