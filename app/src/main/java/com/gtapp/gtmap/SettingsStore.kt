package com.gtapp.gtmap

import android.content.Context

object SettingsStore {
    private const val PREFS_NAME = "gtmap_settings"
    private const val KEY_SHOW_GPS_INFO = "show_gps_info"
    private const val KEY_CAST_ENABLED = "cast_enabled"
    private const val KEY_CAST_TARGET_IP = "cast_target_ip"
    private const val KEY_CAST_TARGET_PORT = "cast_target_port"
    private const val KEY_CAST_WIDTH = "cast_width"
    private const val KEY_CAST_HEIGHT = "cast_height"
    private const val KEY_CAST_KEY_INTERVAL = "cast_key_interval"
    private const val KEY_CAST_ALWAYS_KEY = "cast_always_key"
    private const val KEY_CAST_SLOW_MODE = "cast_slow_mode"
    private const val KEY_CAST_AGGRESSIVE = "cast_aggressive_compression"
    private const val KEY_CAST_SCREEN_CAPTURE = "cast_screen_capture"
    private const val KEY_CAST_SCREEN_CAPTURE_PROMPTED = "cast_screen_capture_prompted"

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
            .getBoolean(KEY_CAST_ENABLED, false)
    }

    fun setCastEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_ENABLED, enabled)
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
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_TARGET_PORT, 37020)
    }

    fun setCastTargetPort(context: Context, port: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_TARGET_PORT, port)
            .apply()
    }

    fun getCastWidth(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_WIDTH, 480)
    }

    fun setCastWidth(context: Context, width: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_WIDTH, width)
            .apply()
    }

    fun getCastHeight(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_HEIGHT, 320)
    }

    fun setCastHeight(context: Context, height: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_HEIGHT, height)
            .apply()
    }

    fun getCastKeyInterval(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_KEY_INTERVAL, 3)
    }

    fun setCastKeyInterval(context: Context, interval: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_KEY_INTERVAL, interval)
            .apply()
    }

    fun isCastAlwaysKey(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_ALWAYS_KEY, false)
    }

    fun setCastAlwaysKey(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_ALWAYS_KEY, enabled)
            .apply()
    }

    fun isCastSlowMode(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_SLOW_MODE, false)
    }

    fun setCastSlowMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_SLOW_MODE, enabled)
            .apply()
    }

    fun isCastAggressiveCompression(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_AGGRESSIVE, true)
    }

    fun setCastAggressiveCompression(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_AGGRESSIVE, enabled)
            .apply()
    }

    fun isCastScreenCapture(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_SCREEN_CAPTURE, true)
    }

    fun setCastScreenCapture(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_SCREEN_CAPTURE, enabled)
            .apply()
    }

    fun isCastScreenCapturePrompted(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_SCREEN_CAPTURE_PROMPTED, false)
    }

    fun setCastScreenCapturePrompted(context: Context, prompted: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_SCREEN_CAPTURE_PROMPTED, prompted)
            .apply()
    }
}
