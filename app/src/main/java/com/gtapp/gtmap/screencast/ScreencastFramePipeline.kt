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

