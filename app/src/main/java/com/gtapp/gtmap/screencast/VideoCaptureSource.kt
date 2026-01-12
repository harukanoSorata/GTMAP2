package com.gtapp.gtmap.screencast

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class VideoCaptureSource(
    private val context: Context,
    private val uri: Uri,
    private val targetWidth: Int,
    private val targetHeight: Int,
    private val fps: Int,
    private val loop: Boolean = true
) : CaptureSource {
    private var retriever: MediaMetadataRetriever? = null
    private var durationMs: Long = 0
    private var nextFrameUs: Long = 0
    private var frameStepUs: Long = 0
    private val cachedFrames = ArrayList<Bitmap>()
    private var cacheIndex = 0
    private var cacheReady = false
    private var cacheLimit = 0

    override fun start() {
        if (retriever != null) return
        val safeFps = max(1, fps)
        frameStepUs = 1_000_000L / safeFps
        cacheLimit = (safeFps * 2).coerceIn(MIN_CACHE_FRAMES, MAX_CACHE_FRAMES)
        resetCache()
        retriever = MediaMetadataRetriever().apply {
            setDataSource(context, uri)
        }
        val durationStr = retriever?.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
        durationMs = durationStr?.toLongOrNull() ?: 0
        nextFrameUs = 0
    }

    override suspend fun capture(): CaptureFrame? {
        val retriever = retriever ?: return null
        val durationUs = max(1L, durationMs * 1000L)
        ensureCache(retriever, durationUs)
        if (cachedFrames.isNotEmpty()) {
            val index = cacheIndex
            val frame = cachedFrames[index]
            cacheIndex = if (index + 1 >= cachedFrames.size) 0 else index + 1
            return CaptureFrame(frame, null, preScaled = true, recycleBitmap = false)
        }
        var timeUs = nextFrameUs
        if (timeUs >= durationUs) {
            if (!loop) return null
            timeUs = 0
            nextFrameUs = 0
        }
        nextFrameUs += frameStepUs
        val frame = try {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
        } catch (_: Throwable) {
            null
        } ?: return null

        val scaled = scaleCenterCrop(frame, targetWidth, targetHeight)
        if (scaled !== frame) {
            frame.recycle()
        }
        return CaptureFrame(scaled, null, preScaled = true)
    }

    override fun stop() {
        retriever?.release()
        retriever = null
        resetCache()
    }

    private fun scaleCenterCrop(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        if (src.width == targetW && src.height == targetH) return src
        val scale = max(targetW / src.width.toFloat(), targetH / src.height.toFloat())
        val scaledW = max(targetW, (src.width * scale).roundToInt())
        val scaledH = max(targetH, (src.height * scale).roundToInt())
        val scaled = Bitmap.createScaledBitmap(src, scaledW, scaledH, true)
        if (scaledW == targetW && scaledH == targetH) return scaled
        val x = max(0, (scaledW - targetW) / 2)
        val y = max(0, (scaledH - targetH) / 2)
        val cropW = min(targetW, scaledW - x)
        val cropH = min(targetH, scaledH - y)
        val cropped = Bitmap.createBitmap(scaled, x, y, cropW, cropH)
        if (scaled !== src) {
            scaled.recycle()
        }
        return cropped
    }

    private fun resetCache() {
        for (frame in cachedFrames) {
            frame.recycle()
        }
        cachedFrames.clear()
        cacheIndex = 0
        cacheReady = false
    }

    private fun ensureCache(retriever: MediaMetadataRetriever, durationUs: Long) {
        if (cacheReady) return
        cacheReady = true
        cachedFrames.clear()
        cacheIndex = 0
        if (cacheLimit <= 0) return
        val frameCount = min(
            cacheLimit,
            max(1, (durationUs / max(1L, frameStepUs)).toInt())
        )
        var timeUs = 0L
        for (i in 0 until frameCount) {
            val safeTimeUs = if (timeUs >= durationUs) durationUs - 1 else timeUs
            val frame = try {
                retriever.getFrameAtTime(safeTimeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            } catch (_: Throwable) {
                null
            }
            if (frame != null) {
                val scaled = scaleCenterCrop(frame, targetWidth, targetHeight)
                if (scaled !== frame) {
                    frame.recycle()
                }
                cachedFrames.add(scaled)
            }
            timeUs += frameStepUs
            if (timeUs >= durationUs) {
                if (!loop) {
                    break
                }
                timeUs %= durationUs
            }
        }
    }

    private companion object {
        const val MIN_CACHE_FRAMES = 4
        const val MAX_CACHE_FRAMES = 24
    }
}
