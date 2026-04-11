package com.gtapp.gtmap.screencast

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.view.Surface

class VirtualDisplayCaptureSource(
    private val width: Int,
    private val height: Int
) : CaptureSource {
    private val bufferLock = Any()
    private var imageReader: ImageReader? = null
    private var latestImage: android.media.Image? = null

    val surface: Surface
        get() {
            ensureReader()
            return requireNotNull(imageReader).surface
        }

    override fun start() {
        ensureReader()
    }

    override suspend fun capture(): CaptureFrame? {
        val image = synchronized(bufferLock) {
            val current = latestImage
            latestImage = null
            current
        } ?: return null

        return try {
            val plane = image.planes.firstOrNull() ?: return null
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
            val cropped = if (bitmap.width == width && bitmap.height == height) {
                bitmap
            } else {
                Bitmap.createBitmap(bitmap, 0, 0, width, height).also { bitmap.recycle() }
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
        imageReader?.close()
        imageReader = null
    }

    private fun ensureReader() {
        if (imageReader != null) {
            return
        }
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).also { reader ->
            reader.setOnImageAvailableListener({ source ->
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                synchronized(bufferLock) {
                    latestImage?.close()
                    latestImage = image
                }
            }, null)
        }
    }
}
