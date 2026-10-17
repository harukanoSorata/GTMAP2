package com.gtapp.gtmap.screencast

import android.content.Intent
import android.os.Build
import kotlin.math.max
import kotlin.math.min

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
