package com.gtapp.gtmap

import android.content.Intent
import com.gtapp.gtmap.screencast.*
import com.gtapp.gtmap.screencast.CaptureMode
import com.gtapp.gtmap.screencast.ScreencastConfig
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.TransportMode


internal fun parsePort(input: String): Int? {
    val port = input.toIntOrNull() ?: return null
    return if (port in 1..65535) port else null
}

internal fun isValidIpv4(input: String): Boolean {
    val parts = input.trim().split(".")
    if (parts.size != 4) return false
    for (part in parts) {
        val value = part.toIntOrNull() ?: return false
        if (value !in 0..255) return false
    }
    return true
}

internal fun buildScreencastConfig(
    ip: String,
    portText: String,
    quality: Int,
    resolutionPercent: Int,
    grayscale: Boolean,
    roiEnabled: Boolean,
    roiBlockW: Int,
    roiBlockH: Int,
    posterizeStep: Int,
    contrastPercent: Int,
    saturationPercent: Int,
    sharpenPercent: Int,
    transport: TransportMode
): ScreencastConfig? {
    val port = SettingsStore.normalizeCastTargetPort(parsePort(portText) ?: return null, transport)
    if (!isValidIpv4(ip)) return null
    val steppedQuality = SettingsStore.normalizeCastJpegQuality(quality)
    val steppedResolution = SettingsStore.normalizeCastResolutionPercent(resolutionPercent)
    // 低分辨率投屏暂时搁置：默认值是 100%，这里仍保留 50%~100% 的编码尺寸计算，
    // 方便以后继续测试；ESP32S3 会把非 800x480 的全屏 JPEG 拉伸回面板分辨率。
    val encodeWidth = scaledScreencastDimension(ScreencastProtocol.TARGET_WIDTH, steppedResolution)
    val encodeHeight = scaledScreencastDimension(ScreencastProtocol.TARGET_HEIGHT, steppedResolution)
    return ScreencastConfig(
        targetIp = ip,
        targetPort = port,
        width = encodeWidth,
        height = encodeHeight,
        displayWidth = ScreencastProtocol.TARGET_WIDTH,
        displayHeight = ScreencastProtocol.TARGET_HEIGHT,
        // 回退到稳定的 2 倍渲染路径：高德导航先按 1600x960 布局，
        // 再由投屏链路缩放编码到 ESP32S3 的 800x480，避免 800x480 原生布局把文字/箭头挤在一起。
        renderWidth = ScreencastProtocol.TARGET_WIDTH * 2,
        renderHeight = ScreencastProtocol.TARGET_HEIGHT * 2,
        fps = 30,
        jpegQuality = steppedQuality,
        transport = transport,
        captureMode = CaptureMode.SECONDARY_NAV_DISPLAY,
        grayscaleMode = grayscale,
        // ROI 功能已在 APP 端封印：旧配置和误触发都只能走完整帧 JPEG。
        roiEnabled = false,
        roiBlockWidth = 16,
        roiBlockHeight = 16,
        preprocessPosterizeStep = posterizeStep.coerceIn(0, 32),
        preprocessContrastPercent = contrastPercent.coerceIn(0, 220),
        preprocessSaturationPercent = saturationPercent.coerceIn(0, 180),
        preprocessSharpenPercent = sharpenPercent.coerceIn(0, 100)
    )
}

internal fun scaledScreencastDimension(base: Int, percent: Int): Int {
    val raw = (base * percent) / 100
    return ((raw + 7) / 8) * 8
}

internal fun readConfig(intent: Intent): ScreencastConfig? {
    val ip = intent.getStringExtra(EXTRA_TARGET_IP) ?: return null
    val transportName = intent.getStringExtra(EXTRA_TRANSPORT) ?: TransportMode.UDP.name
    val transport = runCatching { TransportMode.valueOf(transportName) }
        .getOrDefault(TransportMode.UDP)
    val defaultPort = when (transport) {
        TransportMode.TCP -> ScreencastProtocol.TCP_PORT
        TransportMode.UDP -> ScreencastProtocol.UDP_DATA_PORT
        TransportMode.KCP -> ScreencastProtocol.KCP_DATA_PORT
    }
    val port = intent.getIntExtra(EXTRA_TARGET_PORT, defaultPort)
    val fps = intent.getIntExtra(EXTRA_FPS, 30)
    val quality = intent.getIntExtra(EXTRA_QUALITY, MAX_APP_JPEG_QUALITY).coerceIn(0, MAX_APP_JPEG_QUALITY)
    val captureModeName = intent.getStringExtra(EXTRA_CAPTURE_MODE)
        ?: CaptureMode.SECONDARY_NAV_DISPLAY.name
    val renderWidth = intent.getIntExtra(EXTRA_RENDER_WIDTH, ScreencastProtocol.TARGET_WIDTH)
    val renderHeight = intent.getIntExtra(EXTRA_RENDER_HEIGHT, ScreencastProtocol.TARGET_HEIGHT)
    val encodeWidth = intent.getIntExtra(EXTRA_ENCODE_WIDTH, ScreencastProtocol.TARGET_WIDTH)
    val encodeHeight = intent.getIntExtra(EXTRA_ENCODE_HEIGHT, ScreencastProtocol.TARGET_HEIGHT)
    val grayscale = intent.getBooleanExtra(EXTRA_GRAYSCALE, false)
    // ROI 功能已在 APP 端封印；即使旧版本或外部 Intent 传入 true，也固定走完整帧。
    val roiEnabled = false
    val roiBlockW = intent.getIntExtra(EXTRA_ROI_BLOCK_W, 16)
    val roiBlockH = intent.getIntExtra(EXTRA_ROI_BLOCK_H, 16)
    val posterizeStep = intent.getIntExtra(EXTRA_PREPROCESS_POSTERIZE_STEP, 0)
    val contrastPercent = intent.getIntExtra(EXTRA_PREPROCESS_CONTRAST_PERCENT, 0)
    val saturationPercent = intent.getIntExtra(EXTRA_PREPROCESS_SATURATION_PERCENT, 0)
    val sharpenPercent = intent.getIntExtra(EXTRA_PREPROCESS_SHARPEN_PERCENT, 0)
    return ScreencastConfig(
        targetIp = ip,
        targetPort = port,
        width = encodeWidth.coerceIn(1, ScreencastProtocol.TARGET_WIDTH),
        height = encodeHeight.coerceIn(1, ScreencastProtocol.TARGET_HEIGHT),
        displayWidth = ScreencastProtocol.TARGET_WIDTH,
        displayHeight = ScreencastProtocol.TARGET_HEIGHT,
        renderWidth = renderWidth.coerceAtLeast(ScreencastProtocol.TARGET_WIDTH),
        renderHeight = renderHeight.coerceAtLeast(ScreencastProtocol.TARGET_HEIGHT),
        fps = fps,
        jpegQuality = quality,
        transport = transport,
        captureMode = runCatching { CaptureMode.valueOf(captureModeName) }
            .getOrDefault(CaptureMode.SECONDARY_NAV_DISPLAY),
        grayscaleMode = grayscale,
        roiEnabled = roiEnabled,
        roiBlockWidth = roiBlockW,
        roiBlockHeight = roiBlockH,
        preprocessPosterizeStep = posterizeStep,
        preprocessContrastPercent = contrastPercent,
        preprocessSaturationPercent = saturationPercent,
        preprocessSharpenPercent = sharpenPercent
    )
}
