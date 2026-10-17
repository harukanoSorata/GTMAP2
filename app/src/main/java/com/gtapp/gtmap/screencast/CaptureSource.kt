package com.gtapp.gtmap.screencast

import android.graphics.Bitmap
import android.graphics.Point

data class CaptureFrame(
    val bitmap: Bitmap,
    val focusPoint: Point? = null,
    val preScaled: Boolean = false,
    val recycleBitmap: Boolean = true
)

interface CaptureSource {
    fun start()
    fun stop()
    suspend fun capture(): CaptureFrame?


}

