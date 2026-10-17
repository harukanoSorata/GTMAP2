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
