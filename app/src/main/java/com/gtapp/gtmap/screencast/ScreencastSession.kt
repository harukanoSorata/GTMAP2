package com.gtapp.gtmap.screencast

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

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
