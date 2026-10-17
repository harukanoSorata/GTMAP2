package com.gtapp.gtmap.screencast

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

