package com.gtapp.gtmap.screencast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread

class ScreenCaptureSource(
    private val context: Context,
    private val mediaProjection: MediaProjection,
    private val cropRectProvider: () -> Rect?
) : CaptureSource {
    private val bufferLock = Any()
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null
    private var latestImage: android.media.Image? = null
    private var width = 0
    private var height = 0
    private var densityDpi = 0

    override fun start() {
        if (imageReader != null) return
        try {
            val metrics = context.resources.displayMetrics
            width = metrics.widthPixels
            height = metrics.heightPixels
            densityDpi = metrics.densityDpi
            handlerThread = HandlerThread("ScreenCaptureSource").apply { start() }
            handler = Handler(handlerThread!!.looper)
            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).also { reader ->
                reader.setOnImageAvailableListener({ source ->
                    val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                    synchronized(bufferLock) {
                        latestImage?.close()
                        latestImage = image
                    }
                }, handler)
            }
            virtualDisplay = mediaProjection.createVirtualDisplay(
                "GT-ScreenCapture",
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface,
                null,
                handler
            )
        } catch (_: Throwable) {
            imageReader?.close()
            imageReader = null
            handlerThread?.quitSafely()
            handlerThread = null
            handler = null
            mediaProjection.stop()
        }
    }

    override suspend fun capture(): CaptureFrame? {
        if (imageReader == null) return null
        val image = synchronized(bufferLock) {
            val current = latestImage
            latestImage = null
            current
        } ?: return null

        return try {
            val planes = image.planes
            if (planes.isEmpty()) return null
            val plane = planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width
            buffer.rewind()
            val bitmap = Bitmap.createBitmap(
                width + rowPadding / pixelStride,
                height,
                Bitmap.Config.ARGB_8888
            )
            bitmap.copyPixelsFromBuffer(buffer)
            val cropRect = cropRectProvider()
            val cropped = if (cropRect != null && cropRect.width() > 0 && cropRect.height() > 0) {
                val left = cropRect.left.coerceIn(0, bitmap.width - 1)
                val top = cropRect.top.coerceIn(0, bitmap.height - 1)
                val right = cropRect.right.coerceIn(left + 1, bitmap.width)
                val bottom = cropRect.bottom.coerceIn(top + 1, bitmap.height)
                Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top).also {
                    bitmap.recycle()
                }
            } else {
                bitmap
            }
            CaptureFrame(cropped, null)
        } catch (_: Throwable) {
            null
        } finally {
            image.close()
        }
    }

    override fun stop() {
        synchronized(bufferLock) {
            latestImage?.close()
            latestImage = null
        }
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        handlerThread?.quitSafely()
        handlerThread = null
        handler = null
        mediaProjection.stop()
    }
}
