package com.gtapp.gtmap.screencast

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val MAX_ROI_TILES = 4
private const val ROI_BLOCK_FULL_THRESHOLD_RATIO = 0.95f
private const val ROI_TILE_FULL_AREA_THRESHOLD_RATIO = 0.95

internal fun computeRoiPlan(
    current: ByteArray,
    previous: ByteArray,
    width: Int,
    height: Int,
    blockW: Int,
    blockH: Int
): RoiPlan {
    val needed = width * height * 4
    if (current.size < needed || previous.size < needed) {
        return RoiPlan(
            fullFrame = true,
            hasChange = true,
            tiles = listOf(RoiTile(0, 0, width, height, false))
        )
    }
    val stride = width * 4
    val blocksX = (width + blockW - 1) / blockW
    val blocksY = (height + blockH - 1) / blockH
    val totalBlocks = max(1, blocksX * blocksY)
    val fullBlockThreshold = (totalBlocks * ROI_BLOCK_FULL_THRESHOLD_RATIO).toInt().coerceAtLeast(1)
    val changed = BooleanArray(totalBlocks)
    var changedBlocks = 0

    val step = if (blockW <= 16 && blockH <= 16) 2 else 4
    val diffThreshold = if (step <= 2) 36 else 45
    val hitLimit = if (step <= 2) 1 else 2

    fun blockChanged(x0: Int, y0: Int, bw: Int, bh: Int): Boolean {
        var hits = 0
        var y = 0
        while (y < bh) {
            val row = (y0 + y) * stride + x0 * 4
            var x = 0
            while (x < bw) {
                val idx = row + x * 4
                val r = current[idx].toInt() and 0xFF
                val g = current[idx + 1].toInt() and 0xFF
                val b = current[idx + 2].toInt() and 0xFF
                val pr = previous[idx].toInt() and 0xFF
                val pg = previous[idx + 1].toInt() and 0xFF
                val pb = previous[idx + 2].toInt() and 0xFF
                val diff = abs(r - pr) + abs(g - pg) + abs(b - pb)
                if (diff > diffThreshold) {
                    hits++
                    if (hits >= hitLimit) return true
                }
                x += step
            }
            y += step
        }
        return false
    }

    for (by in 0 until blocksY) {
        val y0 = by * blockH
        val bh = min(blockH, height - y0)
        for (bx in 0 until blocksX) {
            val x0 = bx * blockW
            val bw = min(blockW, width - x0)
            if (blockChanged(x0, y0, bw, bh)) {
                val idx = by * blocksX + bx
                changed[idx] = true
                changedBlocks++
                if (changedBlocks >= fullBlockThreshold) {
                    return RoiPlan(
                        fullFrame = true,
                        hasChange = true,
                        tiles = listOf(RoiTile(0, 0, width, height, false))
                    )
                }
            }
        }
    }

    if (changedBlocks == 0) {
        return RoiPlan(fullFrame = false, hasChange = false, tiles = emptyList())
    }

    val visited = BooleanArray(totalBlocks)
    val queue = IntArray(totalBlocks)
    val components = ArrayList<RoiTile>(MAX_ROI_TILES + 2)

    for (idx in changed.indices) {
        if (!changed[idx] || visited[idx]) continue
        var qHead = 0
        var qTail = 0
        queue[qTail++] = idx
        visited[idx] = true

        var minBx = Int.MAX_VALUE
        var minBy = Int.MAX_VALUE
        var maxBxEx = 0
        var maxByEx = 0

        while (qHead < qTail) {
            val cur = queue[qHead++]
            val bx = cur % blocksX
            val by = cur / blocksX
            if (bx < minBx) minBx = bx
            if (by < minBy) minBy = by
            if (bx + 1 > maxBxEx) maxBxEx = bx + 1
            if (by + 1 > maxByEx) maxByEx = by + 1

            val left = if (bx > 0) cur - 1 else -1
            val right = if (bx < blocksX - 1) cur + 1 else -1
            val up = if (by > 0) cur - blocksX else -1
            val down = if (by < blocksY - 1) cur + blocksX else -1
            if (left >= 0 && changed[left] && !visited[left]) {
                visited[left] = true
                queue[qTail++] = left
            }
            if (right >= 0 && changed[right] && !visited[right]) {
                visited[right] = true
                queue[qTail++] = right
            }
            if (up >= 0 && changed[up] && !visited[up]) {
                visited[up] = true
                queue[qTail++] = up
            }
            if (down >= 0 && changed[down] && !visited[down]) {
                visited[down] = true
                queue[qTail++] = down
            }
        }

        var x = minBx * blockW
        var y = minBy * blockH
        val x2 = min(width, maxBxEx * blockW)
        val y2 = min(height, maxByEx * blockH)
        x = (x / 16) * 16
        y = (y / 16) * 16
        var w = ((x2 - x + 15) / 16) * 16
        var h = ((y2 - y + 15) / 16) * 16
        if (x + w > width) w = width - x
        if (y + h > height) h = height - y
        if (w > 0 && h > 0) {
            components.add(RoiTile(x, y, w, h, true))
        }
    }

    if (components.isEmpty()) {
        return RoiPlan(fullFrame = false, hasChange = false, tiles = emptyList())
    }

    val sorted = components.sortedByDescending { it.w * it.h }.toMutableList()
    val tiles = if (sorted.size <= MAX_ROI_TILES) {
        sorted
    } else {
        val headCount = max(1, MAX_ROI_TILES - 1)
        val head = sorted.take(headCount).toMutableList()
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = 0
        var maxY = 0
        for (tile in sorted.drop(headCount)) {
            if (tile.x < minX) minX = tile.x
            if (tile.y < minY) minY = tile.y
            val tx2 = tile.x + tile.w
            val ty2 = tile.y + tile.h
            if (tx2 > maxX) maxX = tx2
            if (ty2 > maxY) maxY = ty2
        }
        if (maxX > minX && maxY > minY) {
            head.add(RoiTile(minX, minY, maxX - minX, maxY - minY, true))
        }
        head
    }

    val totalTileArea = tiles.sumOf { it.w * it.h }
    val fullArea = width * height
    if (totalTileArea >= (fullArea * ROI_TILE_FULL_AREA_THRESHOLD_RATIO)) {
        return RoiPlan(
            fullFrame = true,
            hasChange = true,
            tiles = listOf(RoiTile(0, 0, width, height, false))
        )
    }

    return RoiPlan(fullFrame = false, hasChange = true, tiles = tiles.take(MAX_ROI_TILES))
}

