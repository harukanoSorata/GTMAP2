/**
 * 深色模式与远端主题模式持久化。
 *
 * 边界：设置持久化；供业务层调用。
 */
package com.gtapp.gtmap.data.settings

import android.content.Context
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode

/** Theme / day-night settings, isolated from the general settings store. */
object ThemeSettings {
    private const val KEY_DARK_MODE_ENABLED = "dark_mode_enabled"
    private const val KEY_REMOTE_THEME_MODE = "remote_theme_mode"
    private const val AMAP_NAVI_PREFS_NAME = "NAVI_STRATEGY"
    private const val AMAP_NAVI_KEY_DAY_NIGHT_MODE = "DAY_NIGHT_MODE"
    private const val AMAP_NAVI_MAP_STYLE_DAY = 1
    private const val AMAP_NAVI_MAP_STYLE_NIGHT = 2

    fun isDarkModeEnabled(context: Context): Boolean {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DARK_MODE_ENABLED, false)
    }

    fun setDarkModeEnabled(context: Context, enabled: Boolean) {
        syncAmapNaviDayNightMode(context, enabled)
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_MODE_ENABLED, enabled)
            .putString(
                KEY_REMOTE_THEME_MODE,
                if (enabled) RemoteThemeMode.Night.wireValue else RemoteThemeMode.Day.wireValue,
            )
            .apply()
    }

    fun getRemoteThemeMode(context: Context): RemoteThemeMode {
        val prefs = context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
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
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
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
                if (enabled) AMAP_NAVI_MAP_STYLE_NIGHT else AMAP_NAVI_MAP_STYLE_DAY,
            )
            .apply()
    }
}
