package com.gtapp.gtmap.screencast

import android.content.Intent
import android.os.Build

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
