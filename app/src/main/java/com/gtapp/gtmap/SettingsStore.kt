package com.gtapp.gtmap

import android.content.Context
import com.gtapp.gtmap.data.settings.AccountStore
import com.gtapp.gtmap.data.settings.GT_PREFS_NAME
import com.gtapp.gtmap.data.settings.PlaceSettings
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import com.gtapp.gtmap.screencast.TransportMode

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

    private const val PREFS_NAME = GT_PREFS_NAME
    private const val KEY_DARK_MODE_ENABLED = "dark_mode_enabled"
    private const val KEY_REMOTE_THEME_MODE = "remote_theme_mode"
    private const val KEY_SHOW_GPS_INFO = "show_gps_info"
    private const val KEY_PERMISSION_REQUESTED_PREFIX = "permission_requested_"
    private const val KEY_ADVANCED_OPTIONS_UNLOCKED = "advanced_options_unlocked"
    private const val KEY_SHOW_BIKE_LOCK_COMMUNICATION_LOGS = "show_bike_lock_communication_logs"
    private const val KEY_EXPERIENCE_PLAN_ENABLED = "experience_plan_enabled"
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

    fun isCastEnabled(context: Context) : Boolean = CastSettings.isCastEnabled(context)
    fun setCastEnabled(context: Context, enabled: Boolean) = CastSettings.setCastEnabled(context, enabled)
    fun isStreamModeSelected(context: Context) : Boolean = CastSettings.isStreamModeSelected(context)
    fun setStreamModeSelected(context: Context, selected: Boolean) = CastSettings.setStreamModeSelected(context, selected)
    fun getCastTargetIp(context: Context) : String = CastSettings.getCastTargetIp(context)
    fun setCastTargetIp(context: Context, ip: String) = CastSettings.setCastTargetIp(context, ip)
    fun getCastTargetPort(context: Context) : Int = CastSettings.getCastTargetPort(context)
    fun setCastTargetPort(context: Context, port: Int) = CastSettings.setCastTargetPort(context, port)
    fun getCastJpegQuality(context: Context) : Int = CastSettings.getCastJpegQuality(context)
    fun setCastJpegQuality(context: Context, quality: Int) = CastSettings.setCastJpegQuality(context, quality)
    fun normalizeCastJpegQuality(quality: Int) : Int = CastSettings.normalizeCastJpegQuality(quality)
    fun getCastResolutionPercent(context: Context) : Int = CastSettings.getCastResolutionPercent(context)
    fun setCastResolutionPercent(context: Context, percent: Int) = CastSettings.setCastResolutionPercent(context, percent)
    fun normalizeCastResolutionPercent(percent: Int) : Int = CastSettings.normalizeCastResolutionPercent(percent)
    fun isCastGrayscale(context: Context) : Boolean = CastSettings.isCastGrayscale(context)
    fun setCastGrayscale(context: Context, enabled: Boolean) = CastSettings.setCastGrayscale(context, enabled)
    fun isCastRoiEnabled(context: Context) : Boolean = CastSettings.isCastRoiEnabled(context)
    fun setCastRoiEnabled(context: Context, enabled: Boolean) = CastSettings.setCastRoiEnabled(context, enabled)
    fun getCastRoiBlockWidth(context: Context) : Int = CastSettings.getCastRoiBlockWidth(context)
    fun setCastRoiBlockWidth(context: Context, value: Int) = CastSettings.setCastRoiBlockWidth(context, value)
    fun getCastRoiBlockHeight(context: Context) : Int = CastSettings.getCastRoiBlockHeight(context)
    fun setCastRoiBlockHeight(context: Context, value: Int) = CastSettings.setCastRoiBlockHeight(context, value)
    fun enforceCastRoiDisabled(context: Context) = CastSettings.enforceCastRoiDisabled(context)
    fun getCastPosterizeStep(context: Context) : Int = CastSettings.getCastPosterizeStep(context)
    fun setCastPosterizeStep(context: Context, value: Int) = CastSettings.setCastPosterizeStep(context, value)
    fun getCastContrastPercent(context: Context) : Int = CastSettings.getCastContrastPercent(context)
    fun setCastContrastPercent(context: Context, value: Int) = CastSettings.setCastContrastPercent(context, value)
    fun getCastSaturationPercent(context: Context) : Int = CastSettings.getCastSaturationPercent(context)
    fun setCastSaturationPercent(context: Context, value: Int) = CastSettings.setCastSaturationPercent(context, value)
    fun getCastSharpenPercent(context: Context) : Int = CastSettings.getCastSharpenPercent(context)
    fun setCastSharpenPercent(context: Context, value: Int) = CastSettings.setCastSharpenPercent(context, value)
    fun getCastTransport(context: Context) : TransportMode = CastSettings.getCastTransport(context)
    fun setCastTransport(context: Context, mode: TransportMode) = CastSettings.setCastTransport(context, mode)
    fun defaultPortForTransport(mode: TransportMode) : Int = CastSettings.defaultPortForTransport(mode)
    fun normalizeCastTargetPort(port: Int, mode: TransportMode) : Int = CastSettings.normalizeCastTargetPort(port, mode)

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

    fun getHomePlace(context: Context): SearchResultItem? =
        PlaceSettings.getHomePlace(context)

    fun setHomePlace(context: Context, item: SearchResultItem?) =
        PlaceSettings.setHomePlace(context, item)

    fun getCompanyPlaces(context: Context): List<SearchResultItem> =
        PlaceSettings.getCompanyPlaces(context)

    fun setCompanyPlaces(context: Context, items: List<SearchResultItem>) =
        PlaceSettings.setCompanyPlaces(context, items)

    fun getFrequentPlaces(context: Context): List<SearchResultItem> =
        PlaceSettings.getFrequentPlaces(context)

    fun setFrequentPlaces(context: Context, items: List<SearchResultItem>) =
        PlaceSettings.setFrequentPlaces(context, items)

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

    fun getLocalAccountState(context: Context): LocalAccountState =
        AccountStore.getLocalAccountState(context)

    fun saveRemoteAccount(
        context: Context,
        username: String,
        phone: String,
        token: String,
        accountId: String? = null,
    ) = AccountStore.saveRemoteAccount(context, username, phone, token, accountId)

    fun getRemoteToken(context: Context): String = AccountStore.getRemoteToken(context)

    fun registerLocalAccount(context: Context, phone: String, password: String): LocalAccountAuthResult =
        AccountStore.registerLocalAccount(context, phone, password)

    fun loginLocalAccount(context: Context, phone: String, password: String): LocalAccountAuthResult =
        AccountStore.loginLocalAccount(context, phone, password)

    fun logoutLocalAccount(context: Context): LocalAccountState =
        AccountStore.logoutLocalAccount(context)
}
