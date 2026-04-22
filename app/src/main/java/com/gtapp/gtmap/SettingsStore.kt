package com.gtapp.gtmap

import android.content.Context
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.TransportMode

object SettingsStore {
    private const val PREFS_NAME = "gtmap_settings"
    private const val KEY_SHOW_GPS_INFO = "show_gps_info"
    private const val KEY_CAST_ENABLED = "cast_enabled"
    private const val KEY_CAST_TARGET_IP = "cast_target_ip"
    private const val KEY_CAST_TARGET_PORT = "cast_target_port"
    private const val KEY_CAST_JPEG_QUALITY = "cast_jpeg_quality"
    private const val KEY_CAST_TRANSPORT = "cast_transport"
    private const val KEY_CAST_GRAYSCALE = "cast_grayscale"
    private const val KEY_CAST_ROI_ENABLED = "cast_roi_enabled"
    private const val KEY_CAST_ROI_BLOCK_W = "cast_roi_block_w"
    private const val KEY_CAST_ROI_BLOCK_H = "cast_roi_block_h"
    private const val KEY_CAST_POSTERIZE_STEP = "cast_posterize_step"
    private const val KEY_CAST_CONTRAST_PERCENT = "cast_contrast_percent"
    private const val KEY_CAST_SATURATION_PERCENT = "cast_saturation_percent"
    private const val KEY_CAST_SHARPEN_PERCENT = "cast_sharpen_percent"
    private const val KEY_PERMISSION_REQUESTED_PREFIX = "permission_requested_"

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
            return ScreencastProtocol.KCP_DATA_PORT
        }
        return when (val stored = prefs.getInt(KEY_CAST_TARGET_PORT, ScreencastProtocol.KCP_DATA_PORT)) {
            ScreencastProtocol.TCP_PORT,
            ScreencastProtocol.UDP_DATA_PORT -> ScreencastProtocol.KCP_DATA_PORT
            else -> stored
        }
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
            .coerceIn(0, 100)
    }

    fun setCastJpegQuality(context: Context, quality: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_JPEG_QUALITY, quality.coerceIn(0, 100))
            .apply()
    }

    fun isCastGrayscale(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_GRAYSCALE, false)
    }

    fun setCastGrayscale(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_GRAYSCALE, enabled)
            .apply()
    }

    fun isCastRoiEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_ROI_ENABLED, false)
    }

    fun setCastRoiEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_ROI_ENABLED, enabled)
            .apply()
    }

    fun getCastRoiBlockWidth(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_ROI_BLOCK_W, 16)
    }

    fun setCastRoiBlockWidth(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_ROI_BLOCK_W, value)
            .apply()
    }

    fun getCastRoiBlockHeight(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_ROI_BLOCK_H, 16)
    }

    fun setCastRoiBlockHeight(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_ROI_BLOCK_H, value)
            .apply()
    }

    fun getCastPosterizeStep(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_POSTERIZE_STEP, 12)
            .coerceIn(1, 32)
    }

    fun setCastPosterizeStep(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_POSTERIZE_STEP, value.coerceIn(1, 32))
            .apply()
    }

    fun getCastContrastPercent(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_CONTRAST_PERCENT, 100)
            .coerceIn(100, 220)
    }

    fun setCastContrastPercent(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_CONTRAST_PERCENT, value.coerceIn(100, 220))
            .apply()
    }

    fun getCastSaturationPercent(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_SATURATION_PERCENT, 155)
            .coerceIn(100, 180)
    }

    fun setCastSaturationPercent(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_SATURATION_PERCENT, value.coerceIn(100, 180))
            .apply()
    }

    fun getCastSharpenPercent(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_SHARPEN_PERCENT, 65)
            .coerceIn(0, 100)
    }

    fun setCastSharpenPercent(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_SHARPEN_PERCENT, value.coerceIn(0, 100))
            .apply()
    }

    fun getCastTransport(context: Context): TransportMode {
        return TransportMode.KCP
    }

    fun setCastTransport(context: Context, mode: TransportMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CAST_TRANSPORT, TransportMode.KCP.name)
            .apply()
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

}
