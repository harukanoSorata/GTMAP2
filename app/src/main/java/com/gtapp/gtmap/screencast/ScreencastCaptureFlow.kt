package com.gtapp.gtmap.screencast
import com.gtapp.gtmap.readConfig
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.gtapp.gtmap.core.GtLog
import android.view.Display
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.gtapp.gtmap.RideNaviPresentation
import com.gtapp.gtmap.RideNaviSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val CAPTURE_TAG = "GTScreenCapture"

internal fun ScreenCaptureService.startProjectionCapture(resultCode: Int, data: Intent, cfg: ScreencastConfig) {
    if (isCaptureActive()) {
        updateConfig(cfg)
        return
    }
    secondaryRetryUsed = false
    config = cfg
    resetAdaptiveBudget(cfg)
    acquireWakeLock()
    sender.start(cfg)
    val projectionManager =
        getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    val mediaProjection = projectionManager.getMediaProjection(resultCode, data)
    if (mediaProjection == null) {
        stopSelfSafely()
        return
    }
    projection = mediaProjection
    val callback = object :  MediaProjection.Callback() {
        override fun onStop() {
            stopSelfSafely()
        }
    }
    projectionCallback = callback
    mediaProjection.registerCallback(callback, Handler(mainLooper))
    try {
        startCapturePipeline(cfg)
    } catch (_: Throwable) {
        stopSelfSafely()
        return
    }
    ScreencastSession.setRunning(true)
}

internal fun ScreenCaptureService.startSecondaryCapture(cfg: ScreencastConfig) {
    if (isCaptureActive()) {
        naviDiag("startSecondaryCapture update existing pipeline ${cfg.renderWidth}x${cfg.renderHeight}")
        updateConfig(cfg)
        return
    }
    naviDiag("startSecondaryCapture begin ${cfg.renderWidth}x${cfg.renderHeight} encode=${cfg.width}x${cfg.height}")
    secondaryRetryUsed = false
    config = cfg
    resetAdaptiveBudget(cfg)
    acquireWakeLock()
    sender.start(cfg)
    try {
        startSecondaryCapturePipeline(cfg)
    } catch (_: Throwable) {
        naviDiag("startSecondaryCapture pipeline threw")
        stopSelfSafely()
        return
    }
    ScreencastSession.setRunning(true)
    naviDiag("startSecondaryCapture running=true")
}

internal fun ScreenCaptureService.updateConfig(cfg: ScreencastConfig) {
    val previous = config
    config = cfg
    resetAdaptiveBudget(cfg)
    sender.updateConfig(cfg)
    val needsPipelineRestart = previous?.let {
        it.captureMode != cfg.captureMode ||
            it.displayWidth != cfg.displayWidth ||
            it.displayHeight != cfg.displayHeight ||
            it.renderWidth != cfg.renderWidth ||
            it.renderHeight != cfg.renderHeight
    } == true
    if (!needsPipelineRestart) {
        return
    }
    stopActivePipeline()
    try {
        when (cfg.captureMode) {
            CaptureMode.MEDIA_PROJECTION -> {
                if (projection == null) {
                    lastError = "projection_restart_unavailable"
                    stopSelfSafely()
                    return
                }
                startCapturePipeline(cfg)
            }
            CaptureMode.SECONDARY_NAV_DISPLAY -> startSecondaryCapturePipeline(cfg)
        }
    } catch (_: Throwable) {
        stopSelfSafely()
    }
}

internal fun ScreenCaptureService.stopCapture() {
    stopActivePipeline()
    projectionCallback?.let { projection?.unregisterCallback(it) }
    projectionCallback = null
    projection?.stop()
    projection = null
    captureBitmap?.recycle()
    captureBitmap = null
    rowBuffer = null
    rgbaBuffer = null
    prevRgba = null
    rgbaScratch = null
    preprocessPixels = null
    preprocessScratch = null
    previewLastPublishMs = 0L
    ScreencastSession.updatePreview(null)
    releaseWakeLock()
    sender.stop()
    ScreencastSession.setRunning(false)
}

internal fun ScreenCaptureService.stopActivePipeline() {
    firstFrameWatchdogJob?.cancel()
    firstFrameWatchdogJob = null
    captureJob?.cancel()
    captureJob = null
    secondaryPresentation?.dismiss()
    secondaryPresentation = null
    imageReader?.close()
    imageReader = null
    virtualDisplay?.release()
    virtualDisplay = null
    handlerThread?.quitSafely()
    handlerThread = null
    handler = null
}

internal fun ScreenCaptureService.stopSelfSafely() {
    stopForeground(Service.STOP_FOREGROUND_REMOVE)
    stopSelf()
}

internal fun ScreenCaptureService.startCapturePipeline(cfg: ScreencastConfig) {
    stopActivePipeline()
    resetCaptureStats(cfg)
    val captureWidth = cfg.renderWidth
    val captureHeight = cfg.renderHeight
    val metrics = resources.displayMetrics
    val densityDpi = metrics.densityDpi

    handlerThread = HandlerThread("ScreenCapture").apply { start() }
    handler = Handler(handlerThread!!.looper)
    imageReader = ImageReader.newInstance(
        captureWidth,
        captureHeight,
        PixelFormat.RGBA_8888,
        4
    )

    virtualDisplay = projection?.createVirtualDisplay(
        "GT-Screencast",
        captureWidth,
        captureHeight,
        densityDpi,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
        imageReader?.surface,
        null,
        handler
    )
    startFrameLoop(cfg)
}

internal fun ScreenCaptureService.startSecondaryCapturePipeline(cfg: ScreencastConfig) {
    naviDiag("startSecondaryCapturePipeline begin")
    stopActivePipeline()
    resetCaptureStats(cfg)
    if (!RideNaviSession.ensureInitialized(this)) {
        naviDiag("startSecondaryCapturePipeline navi init failed")
        error("secondary_navi_init_failed")
    }
    // 副屏投屏由 Service 驱动，创建 Presentation 前先按 APP 设置同步日夜地图状态。
    RideNaviSession.syncDarkModeFromSettings(this)
    val captureWidth = cfg.renderWidth
    val captureHeight = cfg.renderHeight
    val densityDpi = resources.displayMetrics.densityDpi

    handlerThread = HandlerThread("SecondaryNaviCapture").apply { start() }
    handler = Handler(handlerThread!!.looper)
    imageReader = ImageReader.newInstance(
        captureWidth,
        captureHeight,
        PixelFormat.RGBA_8888,
        4
    )
    val displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    virtualDisplay = displayManager.createVirtualDisplay(
        "GT-Secondary-Navi",
        captureWidth,
        captureHeight,
        densityDpi,
        imageReader?.surface,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
    )
    val display = virtualDisplay?.display ?: error("secondary_display_missing")
    naviDiag("startSecondaryCapturePipeline virtualDisplay displayId=${display.displayId}")
    showSecondaryPresentation(display)
    startFrameLoop(cfg)
    startFirstFrameWatchdog(cfg)
    naviDiag("startSecondaryCapturePipeline done")
}

internal fun ScreenCaptureService.showSecondaryPresentation(display: Display) {
    var lastFailure: Throwable? = null
    val mainHandler = Handler(mainLooper)
    fun attemptShow(attempt: Int) {
        if (virtualDisplay?.display != display || secondaryPresentation != null) {
            naviDiag(
                "showSecondaryPresentation skip attempt=${attempt + 1} " +
                    "displayMatches=${virtualDisplay?.display == display} hasPresentation=${secondaryPresentation != null}"
            )
            return
        }
        naviDiag("showSecondaryPresentation attempt=${attempt + 1} displayId=${display.displayId}")
        val presentation = RideNaviPresentation(this, display)
        val shown = runCatching {
            presentation.show()
            true
        }.onFailure { failure ->
            lastFailure = failure
            runCatching { presentation.dismiss() }
            GtLog.w(CAPTURE_TAG, "secondary presentation show failed attempt=${attempt + 1}", failure)
        }.getOrDefault(false)
        if (shown) {
            secondaryPresentation = presentation
            naviDiag("showSecondaryPresentation success displayId=${display.displayId}")
            return
        }
        if (attempt < ScreenCaptureService.SECONDARY_PRESENTATION_SHOW_ATTEMPTS - 1) {
            mainHandler.postDelayed(
                { attemptShow(attempt + 1) },
                ScreenCaptureService.SECONDARY_PRESENTATION_SHOW_RETRY_DELAY_MS
            )
        } else {
            lastError = "secondary_presentation_attach_failed:${lastFailure?.javaClass?.simpleName ?: "unknown"}"
            naviDiag("showSecondaryPresentation failed final lastError=$lastError")
            ScreencastSession.updateStats(ScreencastStats(lastError = lastError))
            stopSelfSafely()
        }
    }
    mainHandler.post { attemptShow(0) }
}

internal fun ScreenCaptureService.startFrameLoop(cfg: ScreencastConfig) {
    captureJob = serviceScope.launch {
        // 投屏发送只在外层做一次帧率限制；内层再次限速会把16fps错拍成约10fps。
        val fpsLimit = cfg.fps.coerceAtMost(ScreenCaptureService.CAST_MAX_SEND_FPS)
        val frameIntervalMs = if (fpsLimit <= 0) 0L else (1000 / max(1, fpsLimit)).toLong()
        while (isActive) {
            val start = SystemClock.elapsedRealtime()
            val reader = imageReader
            val image = try {
                reader?.acquireLatestImage()
            } catch (t: Throwable) {
                lastError = t.javaClass.simpleName
                null
            }
            if (image != null) {
                try {
                    processFrame(image)
                } catch (t: Throwable) {
                    lastError = t.javaClass.simpleName
                } finally {
                    image.close()
                }
            } else {
                statsWindowNoImageLoops++
            }
            val end = SystemClock.elapsedRealtime()
            maybePublishStats(end)
            val elapsed = end - start
            val delayMs = frameIntervalMs - elapsed
            if (delayMs > 0) {
                delay(delayMs)
            }
        }
    }
}

internal fun ScreenCaptureService.startFirstFrameWatchdog(cfg: ScreencastConfig) {
    if (cfg.captureMode != CaptureMode.SECONDARY_NAV_DISPLAY) return
    firstFrameWatchdogJob?.cancel()
    naviDiag("startFirstFrameWatchdog timeoutMs=$ScreenCaptureService.FIRST_FRAME_TIMEOUT_MS")
    firstFrameWatchdogJob = serviceScope.launch {
        delay(ScreenCaptureService.FIRST_FRAME_TIMEOUT_MS)
        if (firstFrameSeen || statsTotalFrames > 0L) return@launch
        if (!secondaryRetryUsed) {
            secondaryRetryUsed = true
            lastError = "first_frame_timeout_retry"
            naviDiag("firstFrameWatchdog retry")
            ScreencastSession.updateStats(ScreencastStats(lastError = lastError))
            runCatching { startSecondaryCapturePipeline(cfg) }
                .onFailure {
                    lastError = "secondary_retry_failed:${it.javaClass.simpleName}"
                    ScreencastSession.updateStats(ScreencastStats(lastError = lastError))
                    stopSelfSafely()
                }
            return@launch
        }
        lastError = "first_frame_timeout:secondary_nav_display"
        naviDiag("firstFrameWatchdog failed lastError=$lastError")
        ScreencastSession.updateStats(ScreencastStats(lastError = lastError))
        stopSelfSafely()
    }
}

internal fun ScreenCaptureService.resetCaptureStats(cfg: ScreencastConfig) {
    captureJob?.cancel()
    captureJob = null
    statsWindowStartMs = 0L
    statsWindowFrames = 0L
    statsWindowBytes = 0L
    statsWindowSamples = 0L
    statsWindowCopyMs = 0L
    statsWindowEncodeMs = 0L
    statsWindowSendMs = 0L
    statsWindowTotalMs = 0L
    statsWindowScaleMs = 0L
    statsWindowPreviewMs = 0L
    statsWindowPreprocessMs = 0L
    statsWindowRoiDiffMs = 0L
    statsWindowRoiCropMs = 0L
    statsWindowRoiAllowedSamples = 0L
    statsWindowRoiSourceFrames = 0L
    statsWindowFullSourceFrames = 0L
    statsWindowRoiTiles = 0L
    statsWindowRoiAreaPixels = 0L
    statsWindowNoChangeSkips = 0L
    statsWindowNoImageLoops = 0L
    statsSendFails = 0L
    statsTotalFrames = 0L
    statsTotalBytes = 0L
    statsLastFrameBytes = 0
    lastError = null
    previewLastPublishMs = 0L
    streamStartedMs = SystemClock.elapsedRealtime()
    firstFrameSeen = false
    resetAdaptiveBudget(cfg)
    ScreencastSession.updateStats(ScreencastStats())
    ScreencastSession.updatePreview(null)
}

