/**
 * 投屏参数持久化与归一化。
 *
 * 边界：设置持久化；供业务层调用。
 */
package com.gtapp.gtmap.data.settings

import android.content.Context
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.TransportMode

/** Cast/streaming settings, isolated from the general settings store. */
object CastSettings {
    private val DEFAULT_CAST_TRANSPORT = TransportMode.UDP
    private const val DEFAULT_CAST_PREPROCESS_VALUE = 0
    private const val DEFAULT_CAST_RESOLUTION_PERCENT = 100
    private const val LOW_RES_CAST_EXPERIMENT_ENABLED = false
    private const val CAST_ROI_FEATURE_ENABLED = false
    private const val DEFAULT_CAST_ROI_BLOCK_SIZE = 16
    private const val MAX_CAST_JPEG_QUALITY = 50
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

    fun isCastEnabled(context: Context): Boolean {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_ENABLED, true)
    }

    fun setCastEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_ENABLED, enabled)
            .apply()
    }

    fun isStreamModeSelected(context: Context): Boolean {
        val prefs = context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
        return if (prefs.contains(KEY_STREAM_MODE_SELECTED)) {
            prefs.getBoolean(KEY_STREAM_MODE_SELECTED, true)
        } else {
            isCastEnabled(context)
        }
    }

    fun setStreamModeSelected(context: Context, selected: Boolean) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_STREAM_MODE_SELECTED, selected)
            .apply()
    }

    fun getCastTargetIp(context: Context): String {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CAST_TARGET_IP, "") ?: ""
    }

    fun setCastTargetIp(context: Context, ip: String) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CAST_TARGET_IP, ip)
            .apply()
    }

    fun getCastTargetPort(context: Context): Int {
        val prefs = context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_CAST_TARGET_PORT)) {
            return defaultPortForTransport(getCastTransport(context))
        }
        val stored = prefs.getInt(KEY_CAST_TARGET_PORT, defaultPortForTransport(getCastTransport(context)))
        return normalizeCastTargetPort(stored, getCastTransport(context))
    }

    fun setCastTargetPort(context: Context, port: Int) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_TARGET_PORT, port)
            .apply()
    }

    fun getCastJpegQuality(context: Context): Int {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_JPEG_QUALITY, 30)
            .let(::normalizeCastJpegQuality)
    }

    fun setCastJpegQuality(context: Context, quality: Int) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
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
            context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_CAST_RESOLUTION_PERCENT, DEFAULT_CAST_RESOLUTION_PERCENT)
        )
    }

    fun setCastResolutionPercent(context: Context, percent: Int) {
        val storedPercent = if (LOW_RES_CAST_EXPERIMENT_ENABLED) {
            normalizeCastResolutionPercent(percent)
        } else {
            DEFAULT_CAST_RESOLUTION_PERCENT
        }
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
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
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_GRAYSCALE, enabled)
            .apply()
    }

    fun isCastRoiEnabled(context: Context): Boolean {
        return CAST_ROI_FEATURE_ENABLED && context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAST_ROI_ENABLED, false)
    }

    fun setCastRoiEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAST_ROI_ENABLED, enabled && CAST_ROI_FEATURE_ENABLED)
            .apply()
    }

    fun getCastRoiBlockWidth(context: Context): Int {
        if (!CAST_ROI_FEATURE_ENABLED) {
            return DEFAULT_CAST_ROI_BLOCK_SIZE
        }
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_ROI_BLOCK_W, DEFAULT_CAST_ROI_BLOCK_SIZE)
    }

    fun setCastRoiBlockWidth(context: Context, value: Int) {
        val storedValue = if (CAST_ROI_FEATURE_ENABLED) value else DEFAULT_CAST_ROI_BLOCK_SIZE
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_ROI_BLOCK_W, storedValue)
            .apply()
    }

    fun getCastRoiBlockHeight(context: Context): Int {
        if (!CAST_ROI_FEATURE_ENABLED) {
            return DEFAULT_CAST_ROI_BLOCK_SIZE
        }
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAST_ROI_BLOCK_H, DEFAULT_CAST_ROI_BLOCK_SIZE)
    }

    fun setCastRoiBlockHeight(context: Context, value: Int) {
        val storedValue = if (CAST_ROI_FEATURE_ENABLED) value else DEFAULT_CAST_ROI_BLOCK_SIZE
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_ROI_BLOCK_H, storedValue)
            .apply()
    }

    fun enforceCastRoiDisabled(context: Context) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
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
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_POSTERIZE_STEP, value.coerceIn(0, 32))
            .apply()
    }

    fun getCastContrastPercent(context: Context): Int {
        return DEFAULT_CAST_PREPROCESS_VALUE
    }

    fun setCastContrastPercent(context: Context, value: Int) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_CONTRAST_PERCENT, value.coerceIn(0, 220))
            .apply()
    }

    fun getCastSaturationPercent(context: Context): Int {
        return DEFAULT_CAST_PREPROCESS_VALUE
    }

    fun setCastSaturationPercent(context: Context, value: Int) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_SATURATION_PERCENT, value.coerceIn(0, 180))
            .apply()
    }

    fun getCastSharpenPercent(context: Context): Int {
        return DEFAULT_CAST_PREPROCESS_VALUE
    }

    fun setCastSharpenPercent(context: Context, value: Int) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAST_SHARPEN_PERCENT, value.coerceIn(0, 100))
            .apply()
    }

    fun getCastTransport(context: Context): TransportMode {
        return DEFAULT_CAST_TRANSPORT
    }

    fun setCastTransport(context: Context, mode: TransportMode) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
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
}

/** Shared preference file for all app settings; kept stable for migration compatibility. */
internal const val GT_PREFS_NAME = "gtmap_settings"
