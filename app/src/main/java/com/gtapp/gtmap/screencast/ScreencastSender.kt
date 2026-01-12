package com.gtapp.gtmap.screencast

import android.graphics.Bitmap
import android.graphics.Point
import android.os.SystemClock
import com.amap.api.maps.AMap
import com.amap.api.maps.model.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.CRC32
import kotlin.math.max
import kotlin.math.min
import kotlin.coroutines.resume

data class ScreencastConfig(
    val targetIp: String,
    val targetPort: Int,
    val width: Int = 480,
    val height: Int = 320,
    val fps: Int = 12,
    val tileSize: Int = 16,
    val maxPayloadBytes: Int = 1200,
    val keyFrameIntervalFrames: Int = 30,
    val alwaysKeyFrame: Boolean = false,
    val forceRle: Boolean = true,
    val deltaDiffDivisor: Int = 32,
    val fullFrameMode: Boolean = false,
    val fullFrameCodec: Byte = ScreencastProtocol.FRAME_CODEC_QOI_PAL,
    val paletteSize: Int = 32,
    val paletteSampleStep: Int = 2,
    val ditherEnabled: Boolean = false,
    val frameCacheSize: Int = 20,
    val frameIntervalMsOverride: Long? = null,
    val packetPaceMs: Long = 0L,
    val packetBurstSize: Int = 4,
    val packetBurstDelayMs: Long = 1L
)

data class ScreencastStats(
    val fps: Float,
    val kbps: Float,
    val lastFrameBytes: Int,
    val lastTiles: Int,
    val keyFrame: Boolean
)

class ScreencastSender {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var nackJob: Job? = null
    private var socket: DatagramSocket? = null
    private var previousFrame: ByteArray? = null
    private val frameId = AtomicLong(1)
    private val sendLock = Any()
    private val frameCache = LinkedHashMap<Int, FrameCache>(8, 0.75f, true)
    @Volatile
    private var cacheLimit = 4
    @Volatile
    private var currentAddress: InetAddress? = null
    @Volatile
    private var currentTargetPort: Int = 0
    @Volatile
    private var packetPaceMs = 0L
    @Volatile
    private var packetBurstSize = 0
    @Volatile
    private var packetBurstDelayMs = 0L
    @Volatile
    private var statsListener: ((ScreencastStats) -> Unit)? = null
    private var statsFrameCount = 0
    private var statsBytes = 0
    private var statsStartMs = 0L
    private var lastFrameBytes = 0
    private var lastTiles = 0
    private var lastKeyFrame = false
    @Volatile
    private var forceKeyFrame = false
    private var forceKeyFrameRemaining = 0
    @Volatile
    private var focusLat: Double? = null
    @Volatile
    private var focusLng: Double? = null
    private var captureSource: CaptureSource? = null

    private fun computeFullFrameChunkSize(frameSize: Int, config: ScreencastConfig): Int {
        val maxChunks = 512
        val minChunkSize = (frameSize + maxChunks - 1) / maxChunks
        val requested = max(config.maxPayloadBytes, minChunkSize)
        return requested.coerceIn(200, 1400)
    }

    fun setStatsListener(listener: ((ScreencastStats) -> Unit)?) {
        statsListener = listener
    }

    fun requestKeyFrame() {
        forceKeyFrame = true
    }

    fun updateFocusLocation(lat: Double?, lng: Double?) {
        focusLat = lat
        focusLng = lng
    }

    fun start(amap: AMap, config: ScreencastConfig, captureSource: CaptureSource? = null) {
        stop()
        this.captureSource = captureSource
        if (captureSource != null) {
            try {
                captureSource.start()
            } catch (_: Throwable) {
                this.captureSource = null
            }
        }
        val address = InetAddress.getByName(config.targetIp)
        val socket = DatagramSocket().apply {
            soTimeout = 120
            runCatching { sendBufferSize = 1 shl 20 }
            runCatching { receiveBufferSize = 1 shl 20 }
        }
        this.socket = socket
        currentAddress = address
        currentTargetPort = config.targetPort
        cacheLimit = config.frameCacheSize.coerceIn(1, 32)
        packetPaceMs = config.packetPaceMs
        packetBurstSize = config.packetBurstSize
        packetBurstDelayMs = config.packetBurstDelayMs
        statsStartMs = SystemClock.elapsedRealtime()
        statsFrameCount = 0
        statsBytes = 0
        forceKeyFrameRemaining = 3
        if (config.fullFrameMode) {
            nackJob = scope.launch {
                listenForNack(socket)
            }
        }
        job = scope.launch {
            val frameIntervalMs = config.frameIntervalMsOverride
                ?: max(1, 1000 / max(1, config.fps)).toLong()
            var frameCount = 0L
            while (isActive) {
                val startTime = SystemClock.elapsedRealtime()
                val frame = try {
                    this@ScreencastSender.captureSource?.capture()
                } catch (_: Throwable) {
                    null
                } ?: captureMap(amap)
                if (frame == null) {
                    delay(frameIntervalMs)
                    continue
                }
                processAndSend(frame, config, address, socket, frameCount)
                val elapsed = SystemClock.elapsedRealtime() - startTime
                val delayMs = frameIntervalMs - elapsed
                if (delayMs > 0) {
                    delay(delayMs)
                }
                frameCount++
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        nackJob?.cancel()
        nackJob = null
        socket?.close()
        socket = null
        previousFrame = null
        captureSource?.stop()
        captureSource = null
        packetPaceMs = 0L
        packetBurstSize = 0
        packetBurstDelayMs = 0L
        synchronized(frameCache) {
            frameCache.clear()
        }
        statsFrameCount = 0
        statsBytes = 0
        forceKeyFrameRemaining = 0
    }

    private suspend fun captureMap(amap: AMap): CaptureFrame? {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                var done = false
                amap.getMapScreenShot(object : AMap.OnMapScreenShotListener {
                    override fun onMapScreenShot(bitmap: Bitmap?) {
                        if (done) return
                        done = true
                        cont.resume(wrapFrame(amap, bitmap)) {}
                    }

                    override fun onMapScreenShot(bitmap: Bitmap?, status: Int) {
                        if (done) return
                        done = true
                        cont.resume(wrapFrame(amap, bitmap)) {}
                    }
                })
            }
        }
    }

    private fun processAndSend(
        frame: CaptureFrame,
        config: ScreencastConfig,
        address: InetAddress,
        socket: DatagramSocket,
        frameCount: Long
    ) {
        val sourceBitmap = frame.bitmap
        var sourceRecycled = false
        val scaled = if (frame.preScaled &&
            sourceBitmap.width == config.width &&
            sourceBitmap.height == config.height
        ) {
            sourceBitmap
        } else {
            val cropped = cropBitmap(sourceBitmap, config.width, config.height, frame.focusPoint)
            if (frame.recycleBitmap && cropped !== sourceBitmap) {
                sourceBitmap.recycle()
                sourceRecycled = true
            }
            if (cropped.width == config.width && cropped.height == config.height) {
                cropped
            } else {
                Bitmap.createScaledBitmap(cropped, config.width, config.height, true).also { scaledBitmap ->
                    if (scaledBitmap !== cropped) {
                        cropped.recycle()
                    }
                }
            }
        }
        val pixels = IntArray(config.width * config.height)
        scaled.getPixels(pixels, 0, config.width, 0, 0, config.width, config.height)
        if (scaled !== sourceBitmap) {
            scaled.recycle()
        } else if (frame.recycleBitmap && !sourceRecycled) {
            sourceBitmap.recycle()
        }

        val intervalFrames = max(1, config.keyFrameIntervalFrames)
        val isKeyFrame = config.alwaysKeyFrame || forceKeyFrame || previousFrame == null ||
            (frameCount % intervalFrames == 0L) || forceKeyFrameRemaining > 0
        forceKeyFrame = false
        if (forceKeyFrameRemaining > 0) {
            forceKeyFrameRemaining--
        }

        if (config.fullFrameMode) {
            val payload = if (config.fullFrameCodec == ScreencastProtocol.FRAME_CODEC_QOI_PAL) {
                encodeQoiPal(
                    pixels = pixels,
                    width = config.width,
                    height = config.height,
                    paletteSize = config.paletteSize,
                    sampleStep = config.paletteSampleStep,
                    ditherEnabled = config.ditherEnabled
                )
            } else {
                quantizeRgb332FromPixels(pixels, config.width, config.height)
            }
            sendFullFrame(
                payload = payload,
                config = config,
                address = address,
                socket = socket,
                codec = config.fullFrameCodec,
                pixelFormat = if (config.fullFrameCodec == ScreencastProtocol.FRAME_CODEC_QOI_PAL) {
                    ScreencastProtocol.PIXEL_INDEXED
                } else {
                    ScreencastProtocol.PIXEL_RGB332
                }
            )
            return
        }

        val rgb332 = quantizeRgb332FromPixels(pixels, config.width, config.height)

        val tileRecords = buildTileRecords(
            currentFrame = rgb332,
            previousFrame = previousFrame,
            keyFrame = isKeyFrame,
            width = config.width,
            height = config.height,
            tileSize = config.tileSize,
            forceRle = config.forceRle,
            deltaDiffDivisor = config.deltaDiffDivisor
        )

        previousFrame = rgb332
        if (tileRecords.isEmpty()) {
            return
        }

        sendFrame(
            tileRecords = tileRecords,
            isKeyFrame = isKeyFrame,
            config = config,
            address = address,
            socket = socket
        )
    }

    private fun wrapFrame(amap: AMap, bitmap: Bitmap?): CaptureFrame? {
        if (bitmap == null) return null
        val focusPoint = getFocusPoint(amap)
        return CaptureFrame(bitmap, focusPoint)
    }

    private fun getFocusPoint(amap: AMap): Point? {
        val lat = focusLat
        val lng = focusLng
        if (lat == null || lng == null) return null
        return try {
            amap.projection?.toScreenLocation(LatLng(lat, lng))
        } catch (_: Exception) {
            null
        }
    }

    private fun cropBitmap(
        bitmap: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        focusPoint: Point?
    ): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val useFullHeight = width * targetHeight >= height * targetWidth
        val cropWidth = if (useFullHeight) {
            min(width, (height * targetWidth) / targetHeight)
        } else {
            width
        }
        val cropHeight = if (useFullHeight) {
            height
        } else {
            min(height, (width * targetHeight) / targetWidth)
        }
        val centerX = focusPoint?.x ?: width / 2
        val centerY = focusPoint?.y ?: height / 2
        val left = (centerX - cropWidth / 2).coerceIn(0, width - cropWidth)
        val top = (centerY - cropHeight / 2).coerceIn(0, height - cropHeight)
        return Bitmap.createBitmap(bitmap, left, top, cropWidth, cropHeight)
    }

    private fun quantizeRgb332(bitmap: Bitmap, width: Int, height: Int): ByteArray {
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return quantizeRgb332FromPixels(pixels, width, height)
    }

    private fun quantizeRgb332FromPixels(pixels: IntArray, width: Int, height: Int): ByteArray {
        val out = ByteArray(width * height)
        for (i in pixels.indices) {
            val color = pixels[i]
            val a = (color ushr 24) and 0xFF
            if (a < 10) {
                out[i] = 0
                continue
            }
            val r = (color ushr 16) and 0xFF
            val g = (color ushr 8) and 0xFF
            val b = color and 0xFF
            val r3 = r shr 5
            val g3 = g shr 5
            val b2 = b shr 6
            out[i] = ((r3 shl 5) or (g3 shl 2) or b2).toByte()
        }
        return out
    }

    private fun encodeQoiPal(
        pixels: IntArray,
        width: Int,
        height: Int,
        paletteSize: Int,
        sampleStep: Int,
        ditherEnabled: Boolean
    ): ByteArray {
        val normalizedPalette = when {
            paletteSize <= 16 -> 16
            paletteSize <= 32 -> 32
            else -> 64
        }
        val indexBits = when (normalizedPalette) {
            16 -> 4
            32 -> 5
            else -> 6
        }
        val paletteRgb = buildPaletteMedianCut(pixels, normalizedPalette, sampleStep)
        val palette565 = IntArray(normalizedPalette)
        for (i in 0 until normalizedPalette) {
            palette565[i] = rgbTo565(paletteRgb[i])
        }
        val indices = mapPixelsToPaletteIndices(pixels, paletteRgb)
        val tokens = encodeQoiTokens(indices, normalizedPalette, indexBits)
        val headerSize = 8 + normalizedPalette * 2
        val payload = ByteArray(headerSize + tokens.size)
        System.arraycopy(ScreencastProtocol.QOI_MAGIC, 0, payload, 0, 4)
        payload[4] = normalizedPalette.toByte()
        payload[5] = indexBits.toByte()
        payload[6] = if (ditherEnabled) {
            ScreencastProtocol.QOI_FLAG_DITHER
        } else {
            0
        }
        payload[7] = 0
        var offset = 8
        for (i in 0 until normalizedPalette) {
            val value = palette565[i]
            payload[offset++] = (value and 0xFF).toByte()
            payload[offset++] = ((value shr 8) and 0xFF).toByte()
        }
        System.arraycopy(tokens, 0, payload, offset, tokens.size)
        return payload
    }

    private fun buildPaletteMedianCut(
        pixels: IntArray,
        paletteSize: Int,
        sampleStep: Int
    ): IntArray {
        val step = max(1, sampleStep)
        val maxSamples = (pixels.size + step - 1) / step
        val samples = IntArray(maxSamples)
        var count = 0
        var i = 0
        while (i < pixels.size) {
            val color = pixels[i]
            val a = (color ushr 24) and 0xFF
            val rgb = if (a < 10) {
                0
            } else {
                color and 0xFFFFFF
            }
            samples[count++] = rgb
            i += step
        }
        if (count == 0) {
            return IntArray(paletteSize)
        }
        if (count <= paletteSize) {
            val palette = IntArray(paletteSize)
            for (idx in 0 until paletteSize) {
                palette[idx] = samples[idx % count]
            }
            return palette
        }
        val boxes = ArrayList<IntArray>()
        boxes.add(samples.copyOf(count))
        while (boxes.size < paletteSize) {
            var bestIndex = -1
            var bestRange = -1
            var bestChannel = 0
            for (b in boxes.indices) {
                val colors = boxes[b]
                if (colors.size <= 1) continue
                val ranges = computeChannelRanges(colors)
                val range = max(ranges[0], max(ranges[1], ranges[2]))
                if (range > bestRange) {
                    bestRange = range
                    bestIndex = b
                    bestChannel = if (ranges[0] >= ranges[1] && ranges[0] >= ranges[2]) {
                        0
                    } else if (ranges[1] >= ranges[2]) {
                        1
                    } else {
                        2
                    }
                }
            }
            if (bestIndex < 0) break
            val colors = boxes.removeAt(bestIndex)
            val sorted = sortColorsByChannel(colors, bestChannel)
            val mid = sorted.size / 2
            if (mid <= 0 || mid >= sorted.size) {
                boxes.add(sorted)
                break
            }
            boxes.add(sorted.copyOfRange(0, mid))
            boxes.add(sorted.copyOfRange(mid, sorted.size))
        }
        val palette = IntArray(paletteSize)
        for (idx in 0 until paletteSize) {
            palette[idx] = if (idx < boxes.size) {
                averageColor(boxes[idx])
            } else {
                palette[boxes.size - 1]
            }
        }
        return palette
    }

    private fun computeChannelRanges(colors: IntArray): IntArray {
        var rMin = 255
        var rMax = 0
        var gMin = 255
        var gMax = 0
        var bMin = 255
        var bMax = 0
        for (color in colors) {
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            if (r < rMin) rMin = r
            if (r > rMax) rMax = r
            if (g < gMin) gMin = g
            if (g > gMax) gMax = g
            if (b < bMin) bMin = b
            if (b > bMax) bMax = b
        }
        return intArrayOf(rMax - rMin, gMax - gMin, bMax - bMin)
    }

    private fun sortColorsByChannel(colors: IntArray, channel: Int): IntArray {
        val sortable = IntArray(colors.size)
        for (i in colors.indices) {
            val color = colors[i]
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            val key = when (channel) {
                0 -> r
                1 -> g
                else -> b
            }
            sortable[i] = (key shl 24) or (color and 0xFFFFFF)
        }
        sortable.sort()
        for (i in sortable.indices) {
            sortable[i] = sortable[i] and 0xFFFFFF
        }
        return sortable
    }

    private fun averageColor(colors: IntArray): Int {
        if (colors.isEmpty()) return 0
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (color in colors) {
            rSum += (color shr 16) and 0xFF
            gSum += (color shr 8) and 0xFF
            bSum += color and 0xFF
        }
        val count = colors.size
        val r = rSum / count
        val g = gSum / count
        val b = bSum / count
        return (r shl 16) or (g shl 8) or b
    }

    private fun mapPixelsToPaletteIndices(pixels: IntArray, paletteRgb: IntArray): ByteArray {
        val size = paletteRgb.size
        val paletteR = IntArray(size)
        val paletteG = IntArray(size)
        val paletteB = IntArray(size)
        for (i in 0 until size) {
            val color = paletteRgb[i]
            paletteR[i] = (color shr 16) and 0xFF
            paletteG[i] = (color shr 8) and 0xFF
            paletteB[i] = color and 0xFF
        }
        val indices = ByteArray(pixels.size)
        for (i in pixels.indices) {
            val color = pixels[i]
            val a = (color ushr 24) and 0xFF
            val r = if (a < 10) 0 else (color ushr 16) and 0xFF
            val g = if (a < 10) 0 else (color ushr 8) and 0xFF
            val b = if (a < 10) 0 else color and 0xFF
            var best = 0
            var bestDist = Int.MAX_VALUE
            for (p in 0 until size) {
                val dr = r - paletteR[p]
                val dg = g - paletteG[p]
                val db = b - paletteB[p]
                val dist = dr * dr * 30 + dg * dg * 59 + db * db * 11
                if (dist < bestDist) {
                    bestDist = dist
                    best = p
                }
            }
            indices[i] = best.toByte()
        }
        return indices
    }

    private fun encodeQoiTokens(indices: ByteArray, paletteSize: Int, indexBits: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var i = 0
        var prev = 0
        var hasPrev = false
        val litBuf = IntArray(64)
        while (i < indices.size) {
            val value = indices[i].toInt() and 0xFF
            if (hasPrev && value == prev) {
                var run = 0
                while (i < indices.size && (indices[i].toInt() and 0xFF) == prev && run < 64) {
                    run++
                    i++
                }
                out.write((run - 1) and 0x3F)
                continue
            }
            var litCount = 0
            while (i < indices.size && litCount < 64) {
                val idx = indices[i].toInt() and 0xFF
                if (hasPrev && idx == prev) break
                if (idx >= paletteSize) {
                    break
                }
                litBuf[litCount++] = idx
                prev = idx
                hasPrev = true
                i++
            }
            if (litCount == 0) continue
            out.write((1 shl 6) or (litCount - 1))
            writeLitIndices(out, litBuf, litCount, indexBits)
        }
        return out.toByteArray()
    }

    private fun writeLitIndices(
        out: ByteArrayOutputStream,
        indices: IntArray,
        count: Int,
        indexBits: Int
    ) {
        var current = 0
        var bitsInByte = 0
        for (i in 0 until count) {
            var value = indices[i]
            for (bit in 0 until indexBits) {
                val bitValue = value and 1
                current = current or (bitValue shl bitsInByte)
                bitsInByte++
                if (bitsInByte == 8) {
                    out.write(current)
                    current = 0
                    bitsInByte = 0
                }
                value = value shr 1
            }
        }
        if (bitsInByte > 0) {
            out.write(current)
        }
    }

    private fun rgbTo565(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val r5 = (r * 31 + 127) / 255
        val g6 = (g * 63 + 127) / 255
        val b5 = (b * 31 + 127) / 255
        return (r5 shl 11) or (g6 shl 5) or b5
    }

    private fun buildTileRecords(
        currentFrame: ByteArray,
        previousFrame: ByteArray?,
        keyFrame: Boolean,
        width: Int,
        height: Int,
        tileSize: Int,
        forceRle: Boolean,
        deltaDiffDivisor: Int
    ): List<TileRecord> {
        val tilesX = width / tileSize
        val tilesY = height / tileSize
        val tilePixelCount = tileSize * tileSize
        val divisor = max(1, deltaDiffDivisor)
        val minChangedPixels = max(1, tilePixelCount / divisor)
        val records = ArrayList<TileRecord>(min(tilesX * tilesY, 300))
        val tileBuffer = ByteArray(tilePixelCount)

        for (ty in 0 until tilesY) {
            for (tx in 0 until tilesX) {
                val startIndex = (ty * tileSize * width) + (tx * tileSize)
                var changed = keyFrame || previousFrame == null
                if (!changed && previousFrame != null) {
                    var diffCount = 0
                    for (row in 0 until tileSize) {
                        val rowStart = startIndex + row * width
                        for (col in 0 until tileSize) {
                            val index = rowStart + col
                            if (currentFrame[index] != previousFrame[index]) {
                                diffCount++
                                if (diffCount >= minChangedPixels) {
                                    changed = true
                                    break
                                }
                            }
                        }
                        if (changed) break
                    }
                }
                if (!changed) continue

                for (row in 0 until tileSize) {
                    val rowStart = startIndex + row * width
                    System.arraycopy(
                        currentFrame,
                        rowStart,
                        tileBuffer,
                        row * tileSize,
                        tileSize
                    )
                }

                val rawData = tileBuffer.copyOf()
                val rleData = rleEncode(rawData)
                val useRle = forceRle || rleData.size < rawData.size
                val codec = if (useRle) ScreencastProtocol.TILE_CODEC_RLE else ScreencastProtocol.TILE_CODEC_RAW
                val data = if (useRle) rleData else rawData
                records.add(TileRecord(tx, ty, codec, data))
            }
        }
        return records
    }

    private fun rleEncode(raw: ByteArray): ByteArray {
        val out = ByteArray(raw.size * 2)
        var outIndex = 0
        var i = 0
        while (i < raw.size) {
            val value = raw[i]
            var count = 1
            while (i + count < raw.size && raw[i + count] == value && count < 255) {
                count++
            }
            out[outIndex++] = count.toByte()
            out[outIndex++] = value
            i += count
        }
        return out.copyOf(outIndex)
    }

    private fun sendFrame(
        tileRecords: List<TileRecord>,
        isKeyFrame: Boolean,
        config: ScreencastConfig,
        address: InetAddress,
        socket: DatagramSocket
    ) {
        val payloads = buildPacketPayloads(tileRecords, config.maxPayloadBytes)
        val packetCount = payloads.size
        val frameIdValue = frameId.getAndIncrement().toInt()
        val timestamp = (SystemClock.elapsedRealtime() and 0xFFFFFFFFL).toInt()
        var bytesSent = 0
        var burstCount = 0

        for (packetId in payloads.indices) {
            val payload = payloads[packetId]
            val isFirst = packetId == 0
            val isLast = packetId == packetCount - 1
            val headerBytes =
                ScreencastProtocol.PACKET_HEADER_BYTES + if (isFirst) ScreencastProtocol.FRAME_HEADER_BYTES else 0
            val packetBytes = ByteArray(headerBytes + payload.size)

            writePacketHeader(
                buffer = packetBytes,
                version = ScreencastProtocol.VERSION_V1,
                flags = buildFlags(isFirst, isLast),
                headerBytes = headerBytes,
                frameId = frameIdValue,
                packetId = packetId,
                packetCount = packetCount,
                payloadLen = payload.size
            )
            if (isFirst) {
                writeFrameHeader(
                    buffer = packetBytes,
                    offset = ScreencastProtocol.PACKET_HEADER_BYTES,
                    frameType = if (isKeyFrame) ScreencastProtocol.FRAME_TYPE_KEY else ScreencastProtocol.FRAME_TYPE_DELTA,
                    width = config.width,
                    height = config.height,
                    tileSize = config.tileSize,
                    tilesInFrame = tileRecords.size,
                    timestampMs = timestamp,
                    tileDefault = if (config.forceRle) {
                        ScreencastProtocol.TILE_CODEC_RLE
                    } else {
                        ScreencastProtocol.TILE_CODEC_RAW
                    }
                )
            }
            System.arraycopy(payload, 0, packetBytes, headerBytes, payload.size)
            try {
                synchronized(sendLock) {
                    socket.send(DatagramPacket(packetBytes, packetBytes.size, address, config.targetPort))
                }
            } catch (_: Exception) {
                return
            }
            if (config.packetPaceMs > 0) {
                try {
                    Thread.sleep(config.packetPaceMs)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
            if (config.packetBurstSize > 0) {
                burstCount++
                if (burstCount >= config.packetBurstSize) {
                    burstCount = 0
                    if (config.packetBurstDelayMs > 0) {
                        try {
                            Thread.sleep(config.packetBurstDelayMs)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return
                        }
                    }
                }
            }
            bytesSent += packetBytes.size
        }
        updateStats(bytesSent, tileRecords.size, isKeyFrame)
    }

    private fun sendFullFrame(
        payload: ByteArray,
        config: ScreencastConfig,
        address: InetAddress,
        socket: DatagramSocket,
        codec: Byte,
        pixelFormat: Byte
    ) {
        val frameIdValue = frameId.getAndIncrement().toInt()
        val crc32 = calcCrc32(payload)
        val frameSize = payload.size
        val chunkSize = computeFullFrameChunkSize(frameSize, config)
        val chunkCount = (frameSize + chunkSize - 1) / chunkSize
        cacheFrame(
            frameIdValue = frameIdValue,
            frameBytes = payload,
            chunkSize = chunkSize,
            chunkCount = chunkCount,
            crc32 = crc32,
            width = config.width,
            height = config.height,
            codec = codec,
            pixelFormat = pixelFormat
        )
        val timestamp = (SystemClock.elapsedRealtime() and 0xFFFFFFFFL).toInt()
        var bytesSent = 0
        var burstCount = 0
        for (chunkIndex in 0 until chunkCount) {
            val isFirst = chunkIndex == 0
            val isLast = chunkIndex == chunkCount - 1
            val headerBytes = ScreencastProtocol.PACKET_HEADER_BYTES +
                if (isFirst) ScreencastProtocol.FRAME_HEADER_V2_BYTES else 0
            val offset = chunkIndex * chunkSize
            val remaining = frameSize - offset
            val payloadLen = if (remaining > chunkSize) chunkSize else remaining
            val packetBytes = ByteArray(headerBytes + payloadLen)
            writePacketHeader(
                buffer = packetBytes,
                version = ScreencastProtocol.VERSION_V2,
                flags = buildFlags(isFirst, isLast),
                headerBytes = headerBytes,
                frameId = frameIdValue,
                packetId = chunkIndex,
                packetCount = chunkCount,
                payloadLen = payloadLen
            )
            if (isFirst) {
                writeFrameHeaderV2(
                    buffer = packetBytes,
                    offset = ScreencastProtocol.PACKET_HEADER_BYTES,
                    width = config.width,
                    height = config.height,
                    frameBytes = frameSize,
                    chunkSize = chunkSize,
                    chunkCount = chunkCount,
                    crc32 = crc32,
                    timestampMs = timestamp,
                    pixelFormat = pixelFormat,
                    codec = codec
                )
            }
            System.arraycopy(payload, offset, packetBytes, headerBytes, payloadLen)
            try {
                synchronized(sendLock) {
                    socket.send(DatagramPacket(packetBytes, packetBytes.size, address, config.targetPort))
                }
            } catch (_: Exception) {
                return
            }
            if (config.packetPaceMs > 0) {
                try {
                    Thread.sleep(config.packetPaceMs)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
            if (config.packetBurstSize > 0) {
                burstCount++
                if (burstCount >= config.packetBurstSize) {
                    burstCount = 0
                    if (config.packetBurstDelayMs > 0) {
                        try {
                            Thread.sleep(config.packetBurstDelayMs)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return
                        }
                    }
                }
            }
            bytesSent += packetBytes.size
        }
        updateStats(bytesSent, chunkCount, true)
    }

    private fun buildPacketPayloads(
        tileRecords: List<TileRecord>,
        maxPayloadBytes: Int
    ): List<ByteArray> {
        val payloads = ArrayList<ByteArray>()
        var stream = ByteArrayOutputStream()
        for (record in tileRecords) {
            val recordSize = 6 + record.data.size
            if (recordSize > maxPayloadBytes) {
                continue
            }
            if (stream.size() + recordSize > maxPayloadBytes && stream.size() > 0) {
                payloads.add(stream.toByteArray())
                stream = ByteArrayOutputStream()
            }
            stream.write(record.x and 0xFF)
            stream.write(record.y and 0xFF)
            stream.write(record.codec.toInt())
            stream.write(0)
            writeUInt16LE(stream, record.data.size)
            stream.write(record.data)
        }
        if (stream.size() > 0) {
            payloads.add(stream.toByteArray())
        }
        return payloads
    }

    private fun writePacketHeader(
        buffer: ByteArray,
        version: Byte,
        flags: Byte,
        headerBytes: Int,
        frameId: Int,
        packetId: Int,
        packetCount: Int,
        payloadLen: Int
    ) {
        System.arraycopy(ScreencastProtocol.MAGIC_PACKET, 0, buffer, 0, 4)
        buffer[4] = version
        buffer[5] = flags
        putUInt16LE(buffer, 6, headerBytes)
        putUInt32LE(buffer, 8, frameId)
        putUInt16LE(buffer, 12, packetId)
        putUInt16LE(buffer, 14, packetCount)
        putUInt16LE(buffer, 16, payloadLen)
    }

    private fun writeFrameHeader(
        buffer: ByteArray,
        offset: Int,
        frameType: Byte,
        width: Int,
        height: Int,
        tileSize: Int,
        tilesInFrame: Int,
        timestampMs: Int,
        tileDefault: Byte
    ) {
        System.arraycopy(ScreencastProtocol.MAGIC_FRAME, 0, buffer, offset, 4)
        buffer[offset + 4] = ScreencastProtocol.VERSION_V1
        buffer[offset + 5] = frameType
        buffer[offset + 6] = ScreencastProtocol.PIXEL_RGB332
        buffer[offset + 7] = tileDefault
        putUInt16LE(buffer, offset + 8, width)
        putUInt16LE(buffer, offset + 10, height)
        buffer[offset + 12] = tileSize.toByte()
        buffer[offset + 13] = tileSize.toByte()
        putUInt16LE(buffer, offset + 14, tilesInFrame)
        putUInt32LE(buffer, offset + 16, timestampMs)
    }

    private fun writeFrameHeaderV2(
        buffer: ByteArray,
        offset: Int,
        width: Int,
        height: Int,
        frameBytes: Int,
        chunkSize: Int,
        chunkCount: Int,
        crc32: Int,
        timestampMs: Int,
        pixelFormat: Byte,
        codec: Byte
    ) {
        System.arraycopy(ScreencastProtocol.MAGIC_FRAME, 0, buffer, offset, 4)
        buffer[offset + 4] = ScreencastProtocol.VERSION_V2
        buffer[offset + 5] = ScreencastProtocol.FRAME_TYPE_FULL
        buffer[offset + 6] = pixelFormat
        buffer[offset + 7] = codec
        putUInt16LE(buffer, offset + 8, width)
        putUInt16LE(buffer, offset + 10, height)
        putUInt32LE(buffer, offset + 12, frameBytes)
        putUInt16LE(buffer, offset + 16, chunkSize)
        putUInt16LE(buffer, offset + 18, chunkCount)
        putUInt32LE(buffer, offset + 20, crc32)
        putUInt32LE(buffer, offset + 24, timestampMs)
    }

    private fun buildFlags(isFirst: Boolean, isLast: Boolean): Byte {
        var flags = 0
        if (isFirst) flags = flags or ScreencastProtocol.FLAG_FIRST.toInt()
        if (isLast) flags = flags or ScreencastProtocol.FLAG_LAST.toInt()
        return flags.toByte()
    }

    private fun updateStats(frameBytes: Int, tileCount: Int, keyFrame: Boolean) {
        statsFrameCount++
        statsBytes += frameBytes
        lastFrameBytes = frameBytes
        lastTiles = tileCount
        lastKeyFrame = keyFrame
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - statsStartMs
        if (elapsed >= 1000) {
            val fps = statsFrameCount * 1000f / elapsed
            val kbps = statsBytes * 8f / elapsed
            statsListener?.invoke(
                ScreencastStats(
                    fps = fps,
                    kbps = kbps,
                    lastFrameBytes = lastFrameBytes,
                    lastTiles = lastTiles,
                    keyFrame = lastKeyFrame
                )
            )
            statsStartMs = now
            statsFrameCount = 0
            statsBytes = 0
        }
    }

    private fun writeUInt16LE(stream: ByteArrayOutputStream, value: Int) {
        stream.write(value and 0xFF)
        stream.write((value shr 8) and 0xFF)
    }

    private fun putUInt16LE(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun putUInt32LE(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] = ((value shr 8) and 0xFF).toByte()
        buffer[offset + 2] = ((value shr 16) and 0xFF).toByte()
        buffer[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun listenForNack(socket: DatagramSocket) {
        val buffer = ByteArray(512)
        val packet = DatagramPacket(buffer, buffer.size)
        while (true) {
            try {
                socket.receive(packet)
                val len = packet.length
                if (len < 12) {
                    packet.length = buffer.size
                    continue
                }
                if (!startsWith(buffer, len, NACK_MAGIC)) {
                    packet.length = buffer.size
                    continue
                }
                val version = buffer[4]
                if (version != ScreencastProtocol.VERSION_V2) {
                    packet.length = buffer.size
                    continue
                }
                val type = buffer[5].toInt() and 0xFF
                val frameIdValue = readU32LE(buffer, 6)
                val missingCount = readU16LE(buffer, 10)
                val missing = ArrayList<Int>(missingCount)
                var offset = 12
                for (i in 0 until missingCount) {
                    if (offset + 1 >= len) break
                    missing.add(readU16LE(buffer, offset))
                    offset += 2
                }
                handleNack(frameIdValue, type, missing)
            } catch (_: SocketTimeoutException) {
            } catch (_: Exception) {
                return
            } finally {
                packet.length = buffer.size
            }
        }
    }

    private fun handleNack(frameIdValue: Int, type: Int, missing: List<Int>) {
        val cache = synchronized(frameCache) { frameCache[frameIdValue] }
        if (cache == null) return
        val address = currentAddress ?: return
        val port = currentTargetPort
        val full = type == NACK_TYPE_FULL || missing.isEmpty()
        if (full) {
            resendFullFrame(cache, address, port)
        } else {
            resendMissingChunks(cache, missing, address, port)
        }
    }

    private fun resendFullFrame(cache: FrameCache, address: InetAddress, port: Int) {
        sendFrameChunks(cache, address, port, null)
    }

    private fun resendMissingChunks(cache: FrameCache, missing: List<Int>, address: InetAddress, port: Int) {
        val filtered = missing.filter { it in 0 until cache.chunkCount }
        if (filtered.isEmpty()) return
        sendFrameChunks(cache, address, port, filtered)
    }

    private fun sendFrameChunks(
        cache: FrameCache,
        address: InetAddress,
        port: Int,
        chunks: List<Int>?
    ) {
        val frameSize = cache.frameBytes.size
        val chunkSize = cache.chunkSize
        val chunkCount = cache.chunkCount
        val frameIdValue = cache.frameId
        val timestamp = (SystemClock.elapsedRealtime() and 0xFFFFFFFFL).toInt()
        val indices = chunks ?: (0 until chunkCount).toList()
        var burstCount = 0
        for (chunkIndex in indices) {
            if (chunkIndex < 0 || chunkIndex >= chunkCount) continue
            val isFirst = chunkIndex == 0
            val isLast = chunkIndex == chunkCount - 1
            val headerBytes = ScreencastProtocol.PACKET_HEADER_BYTES +
                if (isFirst) ScreencastProtocol.FRAME_HEADER_V2_BYTES else 0
            val offset = chunkIndex * chunkSize
            val remaining = frameSize - offset
            if (remaining <= 0) continue
            val payloadLen = if (remaining > chunkSize) chunkSize else remaining
            val packetBytes = ByteArray(headerBytes + payloadLen)
            writePacketHeader(
                buffer = packetBytes,
                version = ScreencastProtocol.VERSION_V2,
                flags = buildFlags(isFirst, isLast),
                headerBytes = headerBytes,
                frameId = frameIdValue,
                packetId = chunkIndex,
                packetCount = chunkCount,
                payloadLen = payloadLen
            )
            if (isFirst) {
                writeFrameHeaderV2(
                    buffer = packetBytes,
                    offset = ScreencastProtocol.PACKET_HEADER_BYTES,
                    width = cache.width,
                    height = cache.height,
                    frameBytes = frameSize,
                    chunkSize = chunkSize,
                    chunkCount = chunkCount,
                    crc32 = cache.crc32,
                    timestampMs = timestamp,
                    pixelFormat = cache.pixelFormat,
                    codec = cache.codec
                )
            }
            System.arraycopy(cache.frameBytes, offset, packetBytes, headerBytes, payloadLen)
            try {
                synchronized(sendLock) {
                    socket?.send(DatagramPacket(packetBytes, packetBytes.size, address, port))
                }
            } catch (_: Exception) {
                return
            }
            if (packetPaceMs > 0) {
                try {
                    Thread.sleep(packetPaceMs)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
            if (packetBurstSize > 0) {
                burstCount++
                if (burstCount >= packetBurstSize) {
                    burstCount = 0
                    if (packetBurstDelayMs > 0) {
                        try {
                            Thread.sleep(packetBurstDelayMs)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return
                        }
                    }
                }
            }
        }
    }

    private fun cacheFrame(
        frameIdValue: Int,
        frameBytes: ByteArray,
        chunkSize: Int,
        chunkCount: Int,
        crc32: Int,
        width: Int,
        height: Int,
        codec: Byte,
        pixelFormat: Byte
    ) {
        synchronized(frameCache) {
            frameCache[frameIdValue] = FrameCache(
                frameId = frameIdValue,
                frameBytes = frameBytes,
                chunkSize = chunkSize,
                chunkCount = chunkCount,
                crc32 = crc32,
                width = width,
                height = height,
                codec = codec,
                pixelFormat = pixelFormat
            )
            while (frameCache.size > cacheLimit) {
                val iterator = frameCache.entries.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                } else {
                    break
                }
            }
        }
    }

    private fun calcCrc32(data: ByteArray): Int {
        val crc = CRC32()
        crc.update(data)
        return crc.value.toInt()
    }

    private fun startsWith(buffer: ByteArray, len: Int, prefix: ByteArray): Boolean {
        if (len < prefix.size) return false
        for (i in prefix.indices) {
            if (buffer[i] != prefix[i]) return false
        }
        return true
    }

    private fun readU16LE(buffer: ByteArray, offset: Int): Int {
        return (buffer[offset].toInt() and 0xFF) or ((buffer[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readU32LE(buffer: ByteArray, offset: Int): Int {
        return (buffer[offset].toInt() and 0xFF) or
            ((buffer[offset + 1].toInt() and 0xFF) shl 8) or
            ((buffer[offset + 2].toInt() and 0xFF) shl 16) or
            ((buffer[offset + 3].toInt() and 0xFF) shl 24)
    }

    private data class FrameCache(
        val frameId: Int,
        val frameBytes: ByteArray,
        val chunkSize: Int,
        val chunkCount: Int,
        val crc32: Int,
        val width: Int,
        val height: Int,
        val codec: Byte,
        val pixelFormat: Byte
    )

    private companion object {
        val NACK_MAGIC = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'R'.code.toByte(), 'N'.code.toByte())
        const val NACK_TYPE_MISSING = 0
        const val NACK_TYPE_FULL = 1
    }

    private data class TileRecord(
        val x: Int,
        val y: Int,
        val codec: Byte,
        val data: ByteArray
    )

}
