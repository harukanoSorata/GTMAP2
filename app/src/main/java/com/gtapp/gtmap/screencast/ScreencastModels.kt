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
