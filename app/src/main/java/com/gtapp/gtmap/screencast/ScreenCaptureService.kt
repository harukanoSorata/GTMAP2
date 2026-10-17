/**
 * 投屏前台服务：采集、帧管线、ROI、会话与协议。
 *
 * 边界：投屏逻辑；采集与发送独立于 UI。
 */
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class ScreenCaptureService : Service() {
    internal val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    internal val sender = ScreencastSender()
    internal var captureJob: Job? = null
    internal var projection: MediaProjection? = null
    internal var projectionCallback: MediaProjection.Callback? = null
    internal var imageReader: ImageReader? = null
    internal var virtualDisplay: VirtualDisplay? = null
    internal var secondaryPresentation: RideNaviPresentation? = null
    internal var handlerThread: HandlerThread? = null
    internal var handler: Handler? = null
    private var wakeLock: PowerManager.WakeLock? = null
    internal var captureBitmap: Bitmap? = null
    internal var rowBuffer: ByteArray? = null
    internal var rgbaBuffer: ByteBuffer? = null
    internal var prevRgba: ByteArray? = null
    internal var rgbaScratch: ByteArray? = null
    internal var preprocessPixels: IntArray? = null
    internal var preprocessScratch: IntArray? = null
    @Volatile
    internal var config: ScreencastConfig? = null
    internal var statsWindowStartMs: Long = 0L
    internal var statsWindowFrames: Long = 0L
    internal var statsWindowBytes: Long = 0L
    internal var statsTotalFrames: Long = 0L
    internal var statsTotalBytes: Long = 0L
    internal var statsLastFrameBytes: Int = 0
    internal var statsWindowCopyMs: Long = 0L
    internal var statsWindowEncodeMs: Long = 0L
    internal var statsWindowSendMs: Long = 0L
    internal var statsWindowTotalMs: Long = 0L
    internal var statsWindowScaleMs: Long = 0L
    internal var statsWindowPreviewMs: Long = 0L
    internal var statsWindowPreprocessMs: Long = 0L
    internal var statsWindowRoiDiffMs: Long = 0L
    internal var statsWindowRoiCropMs: Long = 0L
    internal var statsWindowSamples: Long = 0L
    internal var statsWindowRoiAllowedSamples: Long = 0L
    internal var statsWindowRoiSourceFrames: Long = 0L
    internal var statsWindowFullSourceFrames: Long = 0L
    internal var statsWindowRoiTiles: Long = 0L
    internal var statsWindowRoiAreaPixels: Long = 0L
    internal var statsWindowNoChangeSkips: Long = 0L
    internal var statsWindowNoImageLoops: Long = 0L
    internal var statsSendFails: Long = 0L
    internal var adaptiveQuality: Int = 30
    internal var budgetWarmupStartMs: Long = 0L
    internal val budgetWarmupFrames = ArrayList<Int>(256)
    internal var budgetReady: Boolean = false
    internal var budgetBytesPerSecond: Double = 0.0
    internal var budgetTokens: Double = 0.0
    internal var budgetLastRefillMs: Long = 0L
    internal var budgetEstimatedFrameBytes: Double = 48_000.0
    internal var qualityTuneCounter: Int = 0
    internal var previewLastPublishMs: Long = 0L
    internal var streamStartedMs: Long = 0L
    internal var firstFrameWatchdogJob: Job? = null
    internal var secondaryRetryUsed: Boolean = false
    @Volatile
    internal var firstFrameSeen: Boolean = false
    @Volatile
    internal var lastError: String? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            when (intent?.action) {
                ACTION_START -> {
                    val cfg = readConfig(intent) ?: return START_NOT_STICKY
                    ensureChannel()
                    try {
                        enterForeground(cfg)
                    } catch (t: Throwable) {
                        lastError = "start_foreground_failed:${t.javaClass.simpleName}"
                        ScreencastSession.setRunning(false)
                        ScreencastSession.updateStats(ScreencastStats(lastError = lastError))
                        stopSelfSafely()
                        return START_NOT_STICKY
                    }

                    if (cfg.captureMode == CaptureMode.MEDIA_PROJECTION) {
                        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                        val data = getParcelableIntentExtra(intent, EXTRA_RESULT_DATA)
                        if (data == null || resultCode == 0) {
                            lastError = "projection_token_missing"
                            ScreencastSession.setRunning(false)
                            ScreencastSession.updateStats(ScreencastStats(lastError = lastError))
                            stopSelfSafely()
                            return START_NOT_STICKY
                        }
                        startProjectionCapture(resultCode, data, cfg)
                    } else {
                        startSecondaryCapture(cfg)
                    }
                }
                ACTION_UPDATE -> {
                    val cfg = readConfig(intent) ?: return START_NOT_STICKY
                    updateConfig(cfg)
                }
                ACTION_STOP -> {
                    stopSelfSafely()
                }
                else -> {
                    stopSelfSafely()
                }
            }
        } catch (t: Throwable) {
            lastError = "service_crash:${t.javaClass.simpleName}"
            ScreencastSession.setRunning(false)
            ScreencastSession.updateStats(ScreencastStats(lastError = lastError))
            stopSelfSafely()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    internal fun isCaptureActive(): Boolean {
        return captureJob != null || projection != null || virtualDisplay != null || secondaryPresentation != null
    }

    internal fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) {
            return
        }
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "$packageName:secondary_capture"
        ).apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    internal fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Screen Capture",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Screen capture is running"
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("GT Map")
            .setContentText("Screen capture is active")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun enterForeground(cfg: ScreencastConfig) {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (cfg.captureMode) {
                CaptureMode.MEDIA_PROJECTION -> {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    )
                }
                CaptureMode.SECONDARY_NAV_DISPLAY -> {
                    try {
                        startForeground(
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                        )
                    } catch (t: Throwable) {
                        GtLog.w(TAG, "secondary location foreground type failed; using dataSync", t)
                        startForeground(
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                        )
                    }
                }
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val TAG = "GTScreenCapture"
        private const val NAVI_DIAG_TAG = "GTNaviDiag"
        internal const val ADAPTIVE_QUALITY_MIN = 0
        internal const val ADAPTIVE_QUALITY_MAX = 100
        private const val BUDGET_WARMUP_MS = 5_000L
        private const val BUDGET_WARMUP_MAX_SAMPLES = 300
        internal const val BUDGET_TOKEN_BURST_SECONDS = 1.2
        private const val QUALITY_TUNE_INTERVAL_FRAMES = 4
        internal const val ROI_SECONDARY_TILE_BUDGET_FACTOR = 0.55
        internal const val CAST_MAX_SEND_FPS = 24
        internal const val ROI_STARTUP_FULL_FRAME_MS = 3_000L
        internal const val ROI_LOCAL_FALLBACK_ENABLE_MS = 3_500L
        internal const val PREPROCESS_SHARPEN_THRESHOLD = 6
        internal const val PREVIEW_PUBLISH_INTERVAL_MS = 1000L
        internal const val FIRST_FRAME_TIMEOUT_MS = 4_000L
        internal const val SECONDARY_PRESENTATION_SHOW_ATTEMPTS = 5
        internal const val SECONDARY_PRESENTATION_SHOW_RETRY_DELAY_MS = 180L
        // 预览只按每秒一帧发布，不参与投屏传输；提高尺寸和压缩质量，避免车控页状态窗口放大后模糊。
        internal const val PREVIEW_WIDTH = 640
        internal const val PREVIEW_HEIGHT = 384
        internal const val PREVIEW_JPEG_QUALITY = 65
        private const val CHANNEL_ID = "gtmap_screen_capture"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_START = "com.gtapp.gtmap.screencast.START"
        private const val ACTION_STOP = "com.gtapp.gtmap.screencast.STOP"
        private const val ACTION_UPDATE = "com.gtapp.gtmap.screencast.UPDATE"

        fun start(context: Context, token: ScreenCaptureToken, config: ScreencastConfig) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, token.resultCode)
                putExtra(EXTRA_RESULT_DATA, token.data)
                putExtra(EXTRA_TARGET_IP, config.targetIp)
                putExtra(EXTRA_TARGET_PORT, config.targetPort)
                putExtra(EXTRA_FPS, config.fps)
                putExtra(EXTRA_QUALITY, config.jpegQuality)
                putExtra(EXTRA_CAPTURE_MODE, config.captureMode.name)
                putExtra(EXTRA_RENDER_WIDTH, config.renderWidth)
                putExtra(EXTRA_RENDER_HEIGHT, config.renderHeight)
                putExtra(EXTRA_ENCODE_WIDTH, config.width)
                putExtra(EXTRA_ENCODE_HEIGHT, config.height)
                putExtra(EXTRA_GRAYSCALE, config.grayscaleMode)
                putExtra(EXTRA_TRANSPORT, config.transport.name)
                putExtra(EXTRA_ROI_ENABLED, false)
                putExtra(EXTRA_ROI_BLOCK_W, config.roiBlockWidth)
                putExtra(EXTRA_ROI_BLOCK_H, config.roiBlockHeight)
                putExtra(EXTRA_PREPROCESS_POSTERIZE_STEP, config.preprocessPosterizeStep)
                putExtra(EXTRA_PREPROCESS_CONTRAST_PERCENT, config.preprocessContrastPercent)
                putExtra(EXTRA_PREPROCESS_SATURATION_PERCENT, config.preprocessSaturationPercent)
                putExtra(EXTRA_PREPROCESS_SHARPEN_PERCENT, config.preprocessSharpenPercent)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (t: Throwable) {
                // Common on Android 12+/OneUI when starting FGS is disallowed in current state.
                ScreencastSession.setRunning(false)
                ScreencastSession.updateStats(
                    ScreencastStats(lastError = "start_fgs:${t.javaClass.simpleName}")
                )
            }
        }

        fun start(context: Context, config: ScreencastConfig) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TARGET_IP, config.targetIp)
                putExtra(EXTRA_TARGET_PORT, config.targetPort)
                putExtra(EXTRA_FPS, config.fps)
                putExtra(EXTRA_QUALITY, config.jpegQuality)
                putExtra(EXTRA_CAPTURE_MODE, config.captureMode.name)
                putExtra(EXTRA_RENDER_WIDTH, config.renderWidth)
                putExtra(EXTRA_RENDER_HEIGHT, config.renderHeight)
                putExtra(EXTRA_ENCODE_WIDTH, config.width)
                putExtra(EXTRA_ENCODE_HEIGHT, config.height)
                putExtra(EXTRA_GRAYSCALE, config.grayscaleMode)
                putExtra(EXTRA_TRANSPORT, config.transport.name)
                putExtra(EXTRA_ROI_ENABLED, false)
                putExtra(EXTRA_ROI_BLOCK_W, config.roiBlockWidth)
                putExtra(EXTRA_ROI_BLOCK_H, config.roiBlockHeight)
                putExtra(EXTRA_PREPROCESS_POSTERIZE_STEP, config.preprocessPosterizeStep)
                putExtra(EXTRA_PREPROCESS_CONTRAST_PERCENT, config.preprocessContrastPercent)
                putExtra(EXTRA_PREPROCESS_SATURATION_PERCENT, config.preprocessSaturationPercent)
                putExtra(EXTRA_PREPROCESS_SHARPEN_PERCENT, config.preprocessSharpenPercent)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (t: Throwable) {
                ScreencastSession.setRunning(false)
                ScreencastSession.updateStats(
                    ScreencastStats(lastError = "start_fgs:${t.javaClass.simpleName}")
                )
            }
        }

        fun updateConfig(context: Context, config: ScreencastConfig) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TARGET_IP, config.targetIp)
                putExtra(EXTRA_TARGET_PORT, config.targetPort)
                putExtra(EXTRA_FPS, config.fps)
                putExtra(EXTRA_QUALITY, config.jpegQuality)
                putExtra(EXTRA_CAPTURE_MODE, config.captureMode.name)
                putExtra(EXTRA_RENDER_WIDTH, config.renderWidth)
                putExtra(EXTRA_RENDER_HEIGHT, config.renderHeight)
                putExtra(EXTRA_ENCODE_WIDTH, config.width)
                putExtra(EXTRA_ENCODE_HEIGHT, config.height)
                putExtra(EXTRA_GRAYSCALE, config.grayscaleMode)
                putExtra(EXTRA_TRANSPORT, config.transport.name)
                putExtra(EXTRA_ROI_ENABLED, false)
                putExtra(EXTRA_ROI_BLOCK_W, config.roiBlockWidth)
                putExtra(EXTRA_ROI_BLOCK_H, config.roiBlockHeight)
                putExtra(EXTRA_PREPROCESS_POSTERIZE_STEP, config.preprocessPosterizeStep)
                putExtra(EXTRA_PREPROCESS_CONTRAST_PERCENT, config.preprocessContrastPercent)
                putExtra(EXTRA_PREPROCESS_SATURATION_PERCENT, config.preprocessSaturationPercent)
                putExtra(EXTRA_PREPROCESS_SHARPEN_PERCENT, config.preprocessSharpenPercent)
            }
            try {
                context.startService(intent)
            } catch (t: Throwable) {
                ScreencastSession.setRunning(false)
                ScreencastSession.updateStats(
                    ScreencastStats(lastError = "update_service:${t.javaClass.simpleName}")
                )
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (t: Throwable) {
                ScreencastSession.setRunning(false)
                ScreencastSession.updateStats(
                    ScreencastStats(lastError = "stop_service:${t.javaClass.simpleName}")
                )
            }
        }
    }

    internal fun naviDiag(message: String) {
        GtLog.i(NAVI_DIAG_TAG, "ScreenCaptureService $message")
    }
}

internal const val EXTRA_RESULT_CODE = "extra_result_code"
internal const val EXTRA_RESULT_DATA = "extra_result_data"
internal const val EXTRA_TARGET_IP = "extra_target_ip"
internal const val EXTRA_TARGET_PORT = "extra_target_port"
internal const val EXTRA_FPS = "extra_fps"
internal const val EXTRA_QUALITY = "extra_quality"
internal const val EXTRA_CAPTURE_MODE = "extra_capture_mode"
internal const val EXTRA_RENDER_WIDTH = "extra_render_width"
internal const val EXTRA_RENDER_HEIGHT = "extra_render_height"
internal const val EXTRA_ENCODE_WIDTH = "extra_encode_width"
internal const val EXTRA_ENCODE_HEIGHT = "extra_encode_height"
internal const val EXTRA_GRAYSCALE = "extra_grayscale"
internal const val EXTRA_TRANSPORT = "extra_transport"
internal const val EXTRA_ROI_ENABLED = "extra_roi_enabled"
internal const val EXTRA_ROI_BLOCK_W = "extra_roi_block_w"
internal const val EXTRA_ROI_BLOCK_H = "extra_roi_block_h"
internal const val EXTRA_PREPROCESS_POSTERIZE_STEP = "extra_preprocess_posterize_step"
internal const val EXTRA_PREPROCESS_CONTRAST_PERCENT = "extra_preprocess_contrast_percent"
internal const val EXTRA_PREPROCESS_SATURATION_PERCENT = "extra_preprocess_saturation_percent"
internal const val EXTRA_PREPROCESS_SHARPEN_PERCENT = "extra_preprocess_sharpen_percent"
internal const val WAKE_LOCK_TIMEOUT_MS = 12 * 60 * 60 * 1000L
internal const val MAX_APP_JPEG_QUALITY = 50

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

private const val PIPELINE_TAG = "GTScreenCapture"

internal fun ScreenCaptureService.processFrame(image: Image) {
    val cfg = config ?: return
    if (!sender.tryAcquirePermit()) {
        return
    }
    val nowMs = SystemClock.elapsedRealtime()
    refillBudgetTokens(nowMs)
    val t0 = SystemClock.elapsedRealtime()
    val bitmap = imageToBitmap(image, cfg.renderWidth, cfg.renderHeight) ?: return
    val t1 = SystemClock.elapsedRealtime()
    // 低分辨率实验链路：这里可能把异显画面压到小于 800x480 再编码。
    // 当前默认仍是 800x480；低档位因 ESP 端拉伸会发糊，暂时不作为主路径使用。
    val processed = scaleStretch(bitmap, cfg.width, cfg.height)
    val tScale = SystemClock.elapsedRealtime()
    maybePublishPreview(processed, tScale)
    val tPreview = SystemClock.elapsedRealtime()
    val roiAllowed = isRoiAllowedForFrame(cfg, nowMs)
    // Full-frame 24fps path: preprocessing is a visual/ROI helper, not required for
    // JPEG transport. Skip it until ROI is actually active to keep the phone pipeline under 41ms.
    val processedRgbaBytes = if (roiAllowed) {
        preprocessFrame(processed, cfg, needRgba = true)
    } else {
        null
    }
    val t2 = SystemClock.elapsedRealtime()
    val qualityNow = cfg.jpegQuality.coerceIn(0, MAX_APP_JPEG_QUALITY)
    var encodeMsAcc = 0L
    var sendMsAcc = 0L
    var roiDiffMsAcc = 0L
    var roiCropMsAcc = 0L
    var roiTilesSent = 0
    var roiAreaPixelsSent = 0L
    var roiSourceFrameSent = false
    var fullSourceFrameSent = false
    var encodedAny = false
    var sentAny = false
    var sentBytesTotal = 0

    if (roiAllowed) {
        val roiBlockW = normalizeRoiBlock(cfg.roiBlockWidth, cfg.width)
        val roiBlockH = normalizeRoiBlock(cfg.roiBlockHeight, cfg.height)
        val currentRgba = processedRgbaBytes ?: captureRgbaBytes(cfg.width, cfg.height)
        val prev = prevRgba
        val roiDiffStart = SystemClock.elapsedRealtime()
        val roiPlan = if (currentRgba != null && prev != null) {
            computeRoiPlan(
                current = currentRgba,
                previous = prev,
                width = cfg.width,
                height = cfg.height,
                blockW = roiBlockW,
                blockH = roiBlockH
            )
        } else {
            RoiPlan(
                fullFrame = true,
                hasChange = true,
                tiles = listOf(RoiTile(0, 0, cfg.width, cfg.height, false))
            )
        }
        roiDiffMsAcc += (SystemClock.elapsedRealtime() - roiDiffStart)
        if (!roiPlan.hasChange) {
            if (currentRgba != null) {
                rgbaScratch = prev
                prevRgba = currentRgba
            } else {
                prevRgba = null
                rgbaScratch = null
            }
            if (processed !== bitmap) {
                processed.recycle()
            }
            recordPerfSample(
                copyMs = t1 - t0,
                scaleMs = tScale - t1,
                previewMs = tPreview - tScale,
                preprocessMs = t2 - tPreview,
                roiDiffMs = roiDiffMsAcc,
                roiCropMs = 0L,
                encodeMs = 0L,
                sendMs = 0L,
                totalMs = SystemClock.elapsedRealtime() - t0,
                roiAllowed = true,
                roiSourceFrame = false,
                fullSourceFrame = false,
                roiTiles = 0,
                roiAreaPixels = 0L,
                noChangeSkip = true
            )
            return
        }

        val tiles = if (roiPlan.fullFrame || roiPlan.tiles.isEmpty()) {
            listOf(RoiTile(0, 0, cfg.width, cfg.height, false))
        } else {
            roiPlan.tiles
        }
        var roiDispatchComplete = true

        for ((index, tile) in tiles.withIndex()) {
            refillBudgetTokens(SystemClock.elapsedRealtime())
            if (budgetReady && index > 0 &&
                budgetTokens < budgetEstimatedFrameBytes * ScreenCaptureService.ROI_SECONDARY_TILE_BUDGET_FACTOR) {
                roiDispatchComplete = false
                break
            }

            val encStart = SystemClock.elapsedRealtime()
            val outFrame = if (!tile.roiEnabled) {
                fullSourceFrameSent = true
                ScreencastFrame(encodeJpeg(processed, qualityNow))
            } else {
                val cropStart = SystemClock.elapsedRealtime()
                val roiBitmap = Bitmap.createBitmap(processed, tile.x, tile.y, tile.w, tile.h)
                roiCropMsAcc += (SystemClock.elapsedRealtime() - cropStart)
                val jpegBytes = encodeJpeg(roiBitmap, qualityNow)
                roiBitmap.recycle()
                roiSourceFrameSent = true
                roiTilesSent++
                roiAreaPixelsSent += tile.w.toLong() * tile.h.toLong()
                ScreencastFrame(
                    jpegBytes = jpegBytes,
                    roiX = tile.x,
                    roiY = tile.y,
                    roiW = tile.w,
                    roiH = tile.h,
                    roiEnabled = true
                )
            }
            encodedAny = true
            encodeMsAcc += (SystemClock.elapsedRealtime() - encStart)

            val sendStart = SystemClock.elapsedRealtime()
            val ok = sender.sendFrame(outFrame)
            val sendEnd = SystemClock.elapsedRealtime()
            sendMsAcc += (sendEnd - sendStart)
            onEncodedFrame(outFrame.jpegBytes.size, sendEnd, cfg.fps)
            sentBytesTotal += outFrame.jpegBytes.size
            if (ok) {
                sentAny = true
            } else {
                roiDispatchComplete = false
                lastError = "send_failed"
                statsSendFails++
            }
        }

        if (currentRgba != null) {
            if (roiDispatchComplete && sentAny) {
                rgbaScratch = prev
                prevRgba = currentRgba
            } else {
                // Keep the previous ROI baseline when only part of the frame was sent.
                // This prevents changed regions from being treated as already synchronized.
                rgbaScratch = currentRgba
            }
        } else {
            prevRgba = null
            rgbaScratch = null
        }
    } else {
        prevRgba = null
        rgbaScratch = null
        val encStart = SystemClock.elapsedRealtime()
        val outFrame = ScreencastFrame(encodeJpeg(processed, qualityNow))
        val encEnd = SystemClock.elapsedRealtime()
        encodedAny = true
        encodeMsAcc += (encEnd - encStart)
        fullSourceFrameSent = true

        val sendStart = SystemClock.elapsedRealtime()
        val ok = sender.sendFrame(outFrame)
        val sendEnd = SystemClock.elapsedRealtime()
        sendMsAcc += (sendEnd - sendStart)
        onEncodedFrame(outFrame.jpegBytes.size, sendEnd, cfg.fps)
        sentBytesTotal = outFrame.jpegBytes.size
        if (ok) {
            sentAny = true
        } else {
            lastError = "send_failed"
            statsSendFails++
        }
    }

    val t4 = SystemClock.elapsedRealtime()
    if (!encodedAny) {
        if (processed !== bitmap) {
            processed.recycle()
        }
        return
    }

    if (sentAny) {
        firstFrameSeen = true
        statsLastFrameBytes = sentBytesTotal
        statsTotalFrames++
        statsTotalBytes += sentBytesTotal.toLong()
        statsWindowFrames++
        statsWindowBytes += sentBytesTotal.toLong()
    }
    recordPerfSample(
        copyMs = t1 - t0,
        scaleMs = tScale - t1,
        previewMs = tPreview - tScale,
        preprocessMs = t2 - tPreview,
        roiDiffMs = roiDiffMsAcc,
        roiCropMs = roiCropMsAcc,
        encodeMs = encodeMsAcc,
        sendMs = sendMsAcc,
        totalMs = t4 - t0,
        roiAllowed = roiAllowed,
        roiSourceFrame = roiSourceFrameSent,
        fullSourceFrame = fullSourceFrameSent,
        roiTiles = roiTilesSent,
        roiAreaPixels = roiAreaPixelsSent,
        noChangeSkip = false
    )
    if (processed !== bitmap) {
        processed.recycle()
    }
}

internal fun ScreenCaptureService.recordPerfSample(
    copyMs: Long,
    scaleMs: Long,
    previewMs: Long,
    preprocessMs: Long,
    roiDiffMs: Long,
    roiCropMs: Long,
    encodeMs: Long,
    sendMs: Long,
    totalMs: Long,
    roiAllowed: Boolean,
    roiSourceFrame: Boolean,
    fullSourceFrame: Boolean,
    roiTiles: Int,
    roiAreaPixels: Long,
    noChangeSkip: Boolean
) {
    statsWindowSamples++
    statsWindowCopyMs += copyMs
    statsWindowScaleMs += scaleMs
    statsWindowPreviewMs += previewMs
    statsWindowPreprocessMs += preprocessMs
    statsWindowRoiDiffMs += roiDiffMs
    statsWindowRoiCropMs += roiCropMs
    statsWindowEncodeMs += encodeMs
    statsWindowSendMs += sendMs
    statsWindowTotalMs += totalMs
    if (roiAllowed) statsWindowRoiAllowedSamples++
    if (roiSourceFrame) statsWindowRoiSourceFrames++
    if (fullSourceFrame) statsWindowFullSourceFrames++
    statsWindowRoiTiles += roiTiles.toLong()
    statsWindowRoiAreaPixels += roiAreaPixels
    if (noChangeSkip) statsWindowNoChangeSkips++
}

internal fun ScreenCaptureService.maybePublishStats(nowMs: Long) {
    if (!ScreencastSession.running.value) return
    val startMs = statsWindowStartMs
    if (startMs == 0L) {
        statsWindowStartMs = nowMs
        return
    }
    val elapsed = nowMs - startMs
    if (elapsed < 1000L) return

    val fps = (statsWindowFrames * 1000f) / elapsed.toFloat()
    val kbps = (statsWindowBytes * 8f) / elapsed.toFloat()
    val samples = statsWindowSamples.coerceAtLeast(1L)
    val avgCopyMs = statsWindowCopyMs.toFloat() / samples.toFloat()
    val avgEncodeMs = statsWindowEncodeMs.toFloat() / samples.toFloat()
    val avgSendMs = statsWindowSendMs.toFloat() / samples.toFloat()
    val avgTotalMs = statsWindowTotalMs.toFloat() / samples.toFloat()
    val avgScaleMs = statsWindowScaleMs.toFloat() / samples.toFloat()
    val avgPreviewMs = statsWindowPreviewMs.toFloat() / samples.toFloat()
    val avgPreprocessMs = statsWindowPreprocessMs.toFloat() / samples.toFloat()
    val avgRoiDiffMs = statsWindowRoiDiffMs.toFloat() / samples.toFloat()
    val avgRoiCropMs = statsWindowRoiCropMs.toFloat() / samples.toFloat()
    val cfg = config
    val fullPixels = cfg?.let { it.width.toLong() * it.height.toLong() } ?: 0L
    val roiAreaPct = if (fullPixels > 0L && statsWindowRoiSourceFrames > 0L) {
        (statsWindowRoiAreaPixels.toDouble() * 100.0) /
            (fullPixels.toDouble() * statsWindowRoiSourceFrames.toDouble())
    } else {
        0.0
    }
    ScreencastSession.updateStats(
        ScreencastStats(
            fps = fps,
            kbps = kbps,
            lastFrameBytes = statsLastFrameBytes,
            totalFrames = statsTotalFrames,
            totalBytes = statsTotalBytes,
            avgCopyMs = avgCopyMs,
            avgEncodeMs = avgEncodeMs,
            avgSendMs = avgSendMs,
            avgTotalMs = avgTotalMs,
            sendFails = statsSendFails,
            lastError = lastError
        )
    )
    GtLog.i(
        PIPELINE_TAG,
        String.format(
            Locale.US,
            "CAST perf fps=%.1f kbps=%.0f copy=%.1f scale=%.1f preview=%.1f prep=%.1f roiDiff=%.1f crop=%.1f enc=%.1f send=%.1f total=%.1f roiAllowed=%d roiFrames=%d full=%d tiles=%d area=%.1f%% bytes=%d skip=%d noImage=%d fails=%d",
            fps,
            kbps,
            avgCopyMs,
            avgScaleMs,
            avgPreviewMs,
            avgPreprocessMs,
            avgRoiDiffMs,
            avgRoiCropMs,
            avgEncodeMs,
            avgSendMs,
            avgTotalMs,
            statsWindowRoiAllowedSamples,
            statsWindowRoiSourceFrames,
            statsWindowFullSourceFrames,
            statsWindowRoiTiles,
            roiAreaPct,
            statsWindowBytes,
            statsWindowNoChangeSkips,
            statsWindowNoImageLoops,
            statsSendFails
        )
    )
    statsWindowStartMs = nowMs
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
}

internal fun ScreenCaptureService.imageToBitmap(image: Image, width: Int, height: Int): Bitmap? {
    val plane = image.planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    val pixelStride = plane.pixelStride
    val rowStride = plane.rowStride
    if (pixelStride <= 0 || rowStride <= 0) return null
    val rowBytes = width * pixelStride
    if (rowBytes > rowStride) return null
    val needed = rowBytes * height
    val target = captureBitmap?.takeIf { it.width == width && it.height == height }
        ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { captureBitmap = it }

    val row = rowBuffer?.takeIf { it.size >= rowStride } ?: ByteArray(rowStride).also { rowBuffer = it }
    val out = rgbaBuffer?.takeIf { it.capacity() >= needed } ?: ByteBuffer.allocateDirect(needed).also {
        rgbaBuffer = it
    }
    out.clear()
    var rowOffset = 0
    while (rowOffset < height) {
        buffer.position(rowOffset * rowStride)
        buffer.get(row, 0, rowStride)
        out.put(row, 0, rowBytes)
        rowOffset++
    }
    out.flip()
    target.copyPixelsFromBuffer(out)
    return target
}

internal fun ScreenCaptureService.scaleStretch(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
    if (src.width == targetW && src.height == targetH) {
        return src
    }
    return Bitmap.createScaledBitmap(src, targetW, targetH, true)
}

internal fun ScreenCaptureService.preprocessFrame(bitmap: Bitmap, cfg: ScreencastConfig, needRgba: Boolean): ByteArray? {
    val width = bitmap.width
    val height = bitmap.height
    val pixelCount = width * height
    if (pixelCount <= 0) return null
    val posterizeStep = cfg.preprocessPosterizeStep.coerceIn(0, 32)
    val contrastPercent = cfg.preprocessContrastPercent.coerceIn(0, 220)
    val saturationPercent = cfg.preprocessSaturationPercent.coerceIn(0, 180)
    val sharpenPercent = cfg.preprocessSharpenPercent.coerceIn(0, 100)

    val pixels = preprocessPixels?.takeIf { it.size >= pixelCount } ?: IntArray(pixelCount).also {
        preprocessPixels = it
    }
    val scratch = preprocessScratch?.takeIf { it.size >= pixelCount } ?: IntArray(pixelCount).also {
        preprocessScratch = it
    }
    val rgbaOut = if (needRgba) {
        rgbaScratch?.takeIf { it.size >= pixelCount * 4 } ?: ByteArray(pixelCount * 4).also {
            rgbaScratch = it
        }
    } else {
        null
    }

    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

    for (index in 0 until pixelCount) {
        val color = pixels[index]
        val alpha = color ushr 24
        val red = (color ushr 16) and 0xFF
        val green = (color ushr 8) and 0xFF
        val blue = color and 0xFF

        var outRed = if (posterizeStep > 0) quantizeChannel(red, posterizeStep) else red
        var outGreen = if (posterizeStep > 0) quantizeChannel(green, posterizeStep) else green
        var outBlue = if (posterizeStep > 0) quantizeChannel(blue, posterizeStep) else blue

        if (contrastPercent > 0 && contrastPercent != 100) {
            outRed = applyContrastChannel(outRed, contrastPercent)
            outGreen = applyContrastChannel(outGreen, contrastPercent)
            outBlue = applyContrastChannel(outBlue, contrastPercent)
        }

        if (!cfg.grayscaleMode && saturationPercent > 0 && saturationPercent != 100) {
            val gray = ((outRed * 77) + (outGreen * 150) + (outBlue * 29)) shr 8
            outRed = clampToByte(gray + (((outRed - gray) * saturationPercent) / 100))
            outGreen = clampToByte(gray + (((outGreen - gray) * saturationPercent) / 100))
            outBlue = clampToByte(gray + (((outBlue - gray) * saturationPercent) / 100))
        }

        scratch[index] = (alpha shl 24) or (outRed shl 16) or (outGreen shl 8) or outBlue
    }

    if (width > 2 && height > 2 && sharpenPercent > 0) {
        for (x in 0 until width) {
            pixels[x] = scratch[x]
            pixels[(height - 1) * width + x] = scratch[(height - 1) * width + x]
        }
        for (y in 1 until height - 1) {
            pixels[y * width] = scratch[y * width]
            pixels[y * width + width - 1] = scratch[y * width + width - 1]
        }

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val center = scratch[idx]
                val left = scratch[idx - 1]
                val right = scratch[idx + 1]
                val up = scratch[idx - width]
                val down = scratch[idx + width]

                val centerRed = (center ushr 16) and 0xFF
                val centerGreen = (center ushr 8) and 0xFF
                val centerBlue = center and 0xFF
                val centerLuma = ((centerRed * 77) + (centerGreen * 150) + (centerBlue * 29)) shr 8

                val blurRed = (((left ushr 16) and 0xFF) + ((right ushr 16) and 0xFF) +
                    ((up ushr 16) and 0xFF) + ((down ushr 16) and 0xFF) + (centerRed shl 2)) shr 3
                val blurGreen = (((left ushr 8) and 0xFF) + ((right ushr 8) and 0xFF) +
                    ((up ushr 8) and 0xFF) + ((down ushr 8) and 0xFF) + (centerGreen shl 2)) shr 3
                val blurBlue = ((left and 0xFF) + (right and 0xFF) +
                    (up and 0xFF) + (down and 0xFF) + (centerBlue shl 2)) shr 3
                val blurLuma = ((blurRed * 77) + (blurGreen * 150) + (blurBlue * 29)) shr 8
                val delta = centerLuma - blurLuma

                if (abs(delta) < ScreenCaptureService.PREPROCESS_SHARPEN_THRESHOLD) {
                    pixels[idx] = center
                    continue
                }

                val adjust = (delta * sharpenPercent) / 100
                val sharpenRed = clampToByte(centerRed + adjust)
                val sharpenGreen = clampToByte(centerGreen + adjust)
                val sharpenBlue = clampToByte(centerBlue + adjust)
                pixels[idx] = ((center ushr 24) shl 24) or (sharpenRed shl 16) or (sharpenGreen shl 8) or sharpenBlue
            }
        }
    } else {
        for (index in 0 until pixelCount) {
            pixels[index] = scratch[index]
        }
    }

    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)

    var rgbaIndex = 0
    if (rgbaOut != null) {
        for (index in 0 until pixelCount) {
            val color = pixels[index]
            rgbaOut[rgbaIndex++] = ((color ushr 16) and 0xFF).toByte()
            rgbaOut[rgbaIndex++] = ((color ushr 8) and 0xFF).toByte()
            rgbaOut[rgbaIndex++] = (color and 0xFF).toByte()
            rgbaOut[rgbaIndex++] = ((color ushr 24) and 0xFF).toByte()
        }
    }
    return rgbaOut
}

internal fun ScreenCaptureService.encodeJpeg(bitmap: Bitmap, quality: Int): ByteArray {
    val stream = ReusableByteArrayOutputStream.obtain()
    stream.reset()
    bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(0, 100), stream)
    return stream.toByteArray()
}

internal fun ScreenCaptureService.maybePublishPreview(bitmap: Bitmap, nowMs: Long) {
    if (nowMs - previewLastPublishMs < ScreenCaptureService.PREVIEW_PUBLISH_INTERVAL_MS) {
        return
    }
    previewLastPublishMs = nowMs
    val previewBitmap = if (bitmap.width == ScreenCaptureService.PREVIEW_WIDTH && bitmap.height == ScreenCaptureService.PREVIEW_HEIGHT) {
        bitmap
    } else {
        Bitmap.createScaledBitmap(bitmap, ScreenCaptureService.PREVIEW_WIDTH, ScreenCaptureService.PREVIEW_HEIGHT, true)
    }
    val previewBytes = encodeJpeg(previewBitmap, ScreenCaptureService.PREVIEW_JPEG_QUALITY)
    if (previewBitmap !== bitmap) {
        previewBitmap.recycle()
    }
    ScreencastSession.updatePreview(previewBytes)
}

internal fun ScreenCaptureService.resetAdaptiveBudget(cfg: ScreencastConfig) {
    adaptiveQuality = cfg.jpegQuality.coerceIn(ScreenCaptureService.ADAPTIVE_QUALITY_MIN, ScreenCaptureService.ADAPTIVE_QUALITY_MAX)
    budgetWarmupStartMs = 0L
    budgetWarmupFrames.clear()
    budgetReady = false
    budgetBytesPerSecond = 0.0
    budgetTokens = 0.0
    budgetLastRefillMs = 0L
    budgetEstimatedFrameBytes = 48_000.0
    qualityTuneCounter = 0
}

internal fun ScreenCaptureService.refillBudgetTokens(nowMs: Long) {
    if (!budgetReady) {
        budgetLastRefillMs = nowMs
        return
    }
    if (budgetLastRefillMs == 0L) {
        budgetLastRefillMs = nowMs
        return
    }
    val deltaMs = nowMs - budgetLastRefillMs
    budgetLastRefillMs = nowMs
    if (deltaMs <= 0) return
    val refill = budgetBytesPerSecond * (deltaMs.toDouble() / 1000.0)
    val cap = budgetBytesPerSecond * ScreenCaptureService.BUDGET_TOKEN_BURST_SECONDS
    budgetTokens = min(cap, budgetTokens + refill)
}

internal fun ScreenCaptureService.onEncodedFrame(frameBytes: Int, nowMs: Long, fpsSetting: Int) {
    if (frameBytes <= 0) return
}

internal fun ScreenCaptureService.captureRgbaBytes(width: Int, height: Int): ByteArray? {
    val buffer = rgbaBuffer ?: return null
    val needed = width * height * 4
    if (buffer.capacity() < needed) return null
    val out = rgbaScratch?.takeIf { it.size >= needed } ?: ByteArray(needed)
    buffer.rewind()
    buffer.get(out, 0, needed)
    return out
}

internal fun ScreenCaptureService.isRoiAllowedForFrame(cfg: ScreencastConfig, nowMs: Long): Boolean {
    if (!cfg.roiEnabled) return false
    val started = streamStartedMs
    if (started == 0L || nowMs - started < ScreenCaptureService.ROI_STARTUP_FULL_FRAME_MS) return false
    return nowMs - started >= ScreenCaptureService.ROI_LOCAL_FALLBACK_ENABLE_MS
}

private const val MAX_ROI_TILES = 4
private const val ROI_BLOCK_FULL_THRESHOLD_RATIO = 0.95f
private const val ROI_TILE_FULL_AREA_THRESHOLD_RATIO = 0.95

internal fun computeRoiPlan(
    current: ByteArray,
    previous: ByteArray,
    width: Int,
    height: Int,
    blockW: Int,
    blockH: Int
): RoiPlan {
    val needed = width * height * 4
    if (current.size < needed || previous.size < needed) {
        return RoiPlan(
            fullFrame = true,
            hasChange = true,
            tiles = listOf(RoiTile(0, 0, width, height, false))
        )
    }
    val stride = width * 4
    val blocksX = (width + blockW - 1) / blockW
    val blocksY = (height + blockH - 1) / blockH
    val totalBlocks = max(1, blocksX * blocksY)
    val fullBlockThreshold = (totalBlocks * ROI_BLOCK_FULL_THRESHOLD_RATIO).toInt().coerceAtLeast(1)
    val changed = BooleanArray(totalBlocks)
    var changedBlocks = 0

    val step = if (blockW <= 16 && blockH <= 16) 2 else 4
    val diffThreshold = if (step <= 2) 36 else 45
    val hitLimit = if (step <= 2) 1 else 2

    fun blockChanged(x0: Int, y0: Int, bw: Int, bh: Int): Boolean {
        var hits = 0
        var y = 0
        while (y < bh) {
            val row = (y0 + y) * stride + x0 * 4
            var x = 0
            while (x < bw) {
                val idx = row + x * 4
                val r = current[idx].toInt() and 0xFF
                val g = current[idx + 1].toInt() and 0xFF
                val b = current[idx + 2].toInt() and 0xFF
                val pr = previous[idx].toInt() and 0xFF
                val pg = previous[idx + 1].toInt() and 0xFF
                val pb = previous[idx + 2].toInt() and 0xFF
                val diff = abs(r - pr) + abs(g - pg) + abs(b - pb)
                if (diff > diffThreshold) {
                    hits++
                    if (hits >= hitLimit) return true
                }
                x += step
            }
            y += step
        }
        return false
    }

    for (by in 0 until blocksY) {
        val y0 = by * blockH
        val bh = min(blockH, height - y0)
        for (bx in 0 until blocksX) {
            val x0 = bx * blockW
            val bw = min(blockW, width - x0)
            if (blockChanged(x0, y0, bw, bh)) {
                val idx = by * blocksX + bx
                changed[idx] = true
                changedBlocks++
                if (changedBlocks >= fullBlockThreshold) {
                    return RoiPlan(
                        fullFrame = true,
                        hasChange = true,
                        tiles = listOf(RoiTile(0, 0, width, height, false))
                    )
                }
            }
        }
    }

    if (changedBlocks == 0) {
        return RoiPlan(fullFrame = false, hasChange = false, tiles = emptyList())
    }

    val visited = BooleanArray(totalBlocks)
    val queue = IntArray(totalBlocks)
    val components = ArrayList<RoiTile>(MAX_ROI_TILES + 2)

    for (idx in changed.indices) {
        if (!changed[idx] || visited[idx]) continue
        var qHead = 0
        var qTail = 0
        queue[qTail++] = idx
        visited[idx] = true

        var minBx = Int.MAX_VALUE
        var minBy = Int.MAX_VALUE
        var maxBxEx = 0
        var maxByEx = 0

        while (qHead < qTail) {
            val cur = queue[qHead++]
            val bx = cur % blocksX
            val by = cur / blocksX
            if (bx < minBx) minBx = bx
            if (by < minBy) minBy = by
            if (bx + 1 > maxBxEx) maxBxEx = bx + 1
            if (by + 1 > maxByEx) maxByEx = by + 1

            val left = if (bx > 0) cur - 1 else -1
            val right = if (bx < blocksX - 1) cur + 1 else -1
            val up = if (by > 0) cur - blocksX else -1
            val down = if (by < blocksY - 1) cur + blocksX else -1
            if (left >= 0 && changed[left] && !visited[left]) {
                visited[left] = true
                queue[qTail++] = left
            }
            if (right >= 0 && changed[right] && !visited[right]) {
                visited[right] = true
                queue[qTail++] = right
            }
            if (up >= 0 && changed[up] && !visited[up]) {
                visited[up] = true
                queue[qTail++] = up
            }
            if (down >= 0 && changed[down] && !visited[down]) {
                visited[down] = true
                queue[qTail++] = down
            }
        }

        var x = minBx * blockW
        var y = minBy * blockH
        val x2 = min(width, maxBxEx * blockW)
        val y2 = min(height, maxByEx * blockH)
        x = (x / 16) * 16
        y = (y / 16) * 16
        var w = ((x2 - x + 15) / 16) * 16
        var h = ((y2 - y + 15) / 16) * 16
        if (x + w > width) w = width - x
        if (y + h > height) h = height - y
        if (w > 0 && h > 0) {
            components.add(RoiTile(x, y, w, h, true))
        }
    }

    if (components.isEmpty()) {
        return RoiPlan(fullFrame = false, hasChange = false, tiles = emptyList())
    }

    val sorted = components.sortedByDescending { it.w * it.h }.toMutableList()
    val tiles = if (sorted.size <= MAX_ROI_TILES) {
        sorted
    } else {
        val headCount = max(1, MAX_ROI_TILES - 1)
        val head = sorted.take(headCount).toMutableList()
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = 0
        var maxY = 0
        for (tile in sorted.drop(headCount)) {
            if (tile.x < minX) minX = tile.x
            if (tile.y < minY) minY = tile.y
            val tx2 = tile.x + tile.w
            val ty2 = tile.y + tile.h
            if (tx2 > maxX) maxX = tx2
            if (ty2 > maxY) maxY = ty2
        }
        if (maxX > minX && maxY > minY) {
            head.add(RoiTile(minX, minY, maxX - minX, maxY - minY, true))
        }
        head
    }

    val totalTileArea = tiles.sumOf { it.w * it.h }
    val fullArea = width * height
    if (totalTileArea >= (fullArea * ROI_TILE_FULL_AREA_THRESHOLD_RATIO)) {
        return RoiPlan(
            fullFrame = true,
            hasChange = true,
            tiles = listOf(RoiTile(0, 0, width, height, false))
        )
    }

    return RoiPlan(fullFrame = false, hasChange = true, tiles = tiles.take(MAX_ROI_TILES))
}



data class ScreencastStats(
    val fps: Float = 0f,
    val kbps: Float = 0f,

    val lastFrameBytes: Int = 0,
    val totalFrames: Long = 0,
    val totalBytes: Long = 0,
    val avgCopyMs: Float = 0f,
    val avgEncodeMs: Float = 0f,
    val avgSendMs: Float = 0f,
    val avgTotalMs: Float = 0f,
    val sendFails: Long = 0,
    val lastError: String? = null
)

object ScreencastSession {
    private val _running = MutableStateFlow(false)
    val running = _running.asStateFlow()

    private val _stats = MutableStateFlow(ScreencastStats())
    val stats = _stats.asStateFlow()

    private val _previewJpeg = MutableStateFlow<ByteArray?>(null)
    val previewJpeg = _previewJpeg.asStateFlow()

    fun setRunning(value: Boolean) {
        _running.value = value
        if (!value) {
            _stats.value = ScreencastStats()
            _previewJpeg.value = null
        }
    }

    fun updateStats(stats: ScreencastStats) {
        _stats.value = stats
    }

    fun updatePreview(jpegBytes: ByteArray?) {
        _previewJpeg.value = jpegBytes
    }
}

internal data class RoiTile(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val roiEnabled: Boolean
    )

internal data class RoiPlan(
        val fullFrame: Boolean,
        val hasChange: Boolean,
        val tiles: List<RoiTile>
    )


data class ScreenCaptureToken(
    val resultCode: Int,
    val data: Intent
)

internal fun getParcelableIntentExtra(intent: Intent, key: String): Intent? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(key, Intent::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(key)
    }
}

internal class ReusableByteArrayOutputStream private constructor() : java.io.ByteArrayOutputStream() {
    companion object {
        private val threadLocal = ThreadLocal<ReusableByteArrayOutputStream>()

        fun obtain(): ReusableByteArrayOutputStream {
            val existing = threadLocal.get()
            return if (existing != null) {
                existing
            } else {
                ReusableByteArrayOutputStream().also { threadLocal.set(it) }
            }
        }
    }
}


internal fun quantizeChannel(value: Int, step: Int): Int {
    if (step <= 1) return value
    val rounded = ((value + (step / 2)) / step) * step
    return clampToByte(rounded)
}

internal fun applyContrastChannel(value: Int, contrastPercent: Int): Int {
    val centered = value - 128
    return clampToByte(128 + ((centered * contrastPercent) / 100))
}

internal fun clampToByte(value: Int): Int {
    return when {
        value < 0 -> 0
        value > 255 -> 255
        else -> value
    }
}

internal fun normalizeRoiBlock(value: Int, limit: Int): Int {
    val aligned = ((value.coerceAtLeast(16) + 15) / 16) * 16
    val maxAligned = max(16, (limit / 16) * 16)
    return min(aligned, maxAligned)
}

object ScreencastProtocol {
    // TCP
    const val TCP_PORT = 63333
    val REQUEST_BYTES = byteArrayOf(
        'J'.code.toByte(),
        'P'.code.toByte(),
        'G'.code.toByte(),
        '\n'.code.toByte()
    )

    // Display
    const val TARGET_WIDTH = 800
    const val TARGET_HEIGHT = 480

    // UDP (GTJP v1)
    const val UDP_DATA_PORT = 37020
    const val KCP_DATA_PORT = 37021
    const val KCP_CONTROL_PORT = 37024
    const val UDP_MAX_PAYLOAD = 1400
    const val UDP_MAX_CHUNKS = 1024
    // UDP实时档：按FEC组节流，压住Wi-Fi短突发，同时把一帧内人为等待控制在约5-7ms。
    const val UDP_PACE_EVERY_PACKETS = 0
    const val UDP_PACE_EVERY_FEC_GROUP = true
    const val UDP_PACE_DELAY_MS = 1L

    val MAGIC_PACKET = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'J'.code.toByte(), 'P'.code.toByte())
    val MAGIC_FRAME = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'J'.code.toByte(), 'F'.code.toByte())
    val MAGIC_KCP = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'J'.code.toByte(), 'K'.code.toByte())
    val MAGIC_CONTROL = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'J'.code.toByte(), 'C'.code.toByte())

    const val VERSION_JPEG: Byte = 1
    const val FLAG_FIRST: Byte = 1
    const val FLAG_LAST: Byte = 2
    const val FLAG_FEC: Byte = 4
    const val FRAME_FLAG_GRAYSCALE: Byte = 1
    const val FRAME_FLAG_ROI: Byte = 2
    const val KCP_FLAG_GRAYSCALE: Byte = 1
    const val KCP_FLAG_ROI: Byte = 2
    const val CONTROL_TYPE_ROI: Byte = 1
    const val CONTROL_TYPE_KCP_RESET: Byte = 2
    const val CONTROL_ROI_DISABLE: Byte = 0
    const val CONTROL_ROI_ENABLE: Byte = 1
    const val CONTROL_KCP_RESET_REQUEST: Byte = 1
    const val CONTROL_KCP_RESET_ACK: Byte = 2

    const val COLORSPACE_RGB565: Byte = 0
    const val TCP_LEN_FLAG_GRAYSCALE = 0x80000000.toInt()
 
    const val PACKET_HEADER_BYTES = 18
    const val FRAME_HEADER_BYTES = 18
    const val FEC_HEADER_BYTES = 4
    const val KCP_HEADER_BYTES = 12
    const val CONTROL_HEADER_BYTES = 8
    const val ROI_HEADER_BYTES = 8
    const val KCP_CONV = 0x11223344

    const val FEC_DATA_SHARDS = 4
    const val FEC_PARITY_SHARDS = 1
}
