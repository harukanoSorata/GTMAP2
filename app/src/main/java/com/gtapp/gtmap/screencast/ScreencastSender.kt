/**
 * 投屏帧发送器（UDP/KCP）。
 *
 * 边界：投屏逻辑；采集与发送独立于 UI。
 */
package com.gtapp.gtmap.screencast

import android.os.SystemClock
import io.netty.buffer.Unpooled
import kcp.ChannelConfig
import kcp.KcpClient
import kcp.KcpListener
import kcp.Ukcp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

enum class TransportMode {
    TCP,
    UDP,
    KCP
}

enum class CaptureMode {
    MEDIA_PROJECTION,
    SECONDARY_NAV_DISPLAY
}

data class ScreencastConfig(
    val targetIp: String,
    val targetPort: Int,
    // width/height 是 APP 侧 JPEG 编码尺寸。低分辨率投屏暂时搁置，默认仍保持 800x480。
    val width: Int = ScreencastProtocol.TARGET_WIDTH,
    val height: Int = ScreencastProtocol.TARGET_HEIGHT,
    // displayWidth/displayHeight 是 ESP32S3 面板目标尺寸，目前固定为 800x480。
    val displayWidth: Int = ScreencastProtocol.TARGET_WIDTH,
    val displayHeight: Int = ScreencastProtocol.TARGET_HEIGHT,
    val renderWidth: Int = width,
    val renderHeight: Int = height,
    val fps: Int = 30,
    val jpegQuality: Int = 70,
    val transport: TransportMode = TransportMode.UDP,
    val captureMode: CaptureMode = CaptureMode.SECONDARY_NAV_DISPLAY,
    val grayscaleMode: Boolean = false,
    val roiEnabled: Boolean = false,
    val roiBlockWidth: Int = 16,
    val roiBlockHeight: Int = 16,
    val preprocessPosterizeStep: Int = 0,
    val preprocessContrastPercent: Int = 0,
    val preprocessSaturationPercent: Int = 0,
    val preprocessSharpenPercent: Int = 0
)

data class ScreencastFrame(
    val jpegBytes: ByteArray,
    val roiX: Int = 0,
    val roiY: Int = 0,
    val roiW: Int = 0,
    val roiH: Int = 0,
    val roiEnabled: Boolean = false
)

class ScreencastSender {
    private val tcp = TcpSender()
    private val udp = UdpSender()
    private val kcp = KcpSender()

    @Volatile
    private var transport: TransportMode = TransportMode.UDP

    fun start(config: ScreencastConfig) {
        transport = config.transport
        when (config.transport) {
            TransportMode.TCP -> {
                udp.stop()
                kcp.stop()
                tcp.start(config)
            }
            TransportMode.UDP -> {
                tcp.stop()
                kcp.stop()
                udp.start(config)
            }
            TransportMode.KCP -> {
                tcp.stop()
                udp.stop()
                kcp.start(config)
            }
        }
    }

    fun updateConfig(config: ScreencastConfig) {
        if (transport != config.transport) {
            start(config)
            return
        }
        when (config.transport) {
            TransportMode.TCP -> tcp.updateConfig(config)
            TransportMode.UDP -> udp.updateConfig(config)
            TransportMode.KCP -> kcp.updateConfig(config)
        }
    }

    fun stop() {
        tcp.stop()
        udp.stop()
        kcp.stop()
    }

    fun tryAcquirePermit(): Boolean {
        return when (transport) {
            TransportMode.TCP -> tcp.tryAcquirePermit()
            TransportMode.UDP,
            TransportMode.KCP -> true
        }
    }

    fun sendJpegFrame(jpegBytes: ByteArray): Boolean {
        return sendFrame(ScreencastFrame(jpegBytes))
    }

    fun sendFrame(frame: ScreencastFrame): Boolean {
        return when (transport) {
            TransportMode.TCP -> tcp.sendFrame(frame)
            TransportMode.UDP -> udp.sendFrame(frame)
            TransportMode.KCP -> kcp.sendFrame(frame)
        }
    }
}

private class TcpSender {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendLock = Any()
    private val requestCredits = AtomicInteger(0)
    private val lastProbeMs = AtomicLong(0)

    @Volatile
    private var targetIp: String = ""
    @Volatile
    private var targetPort: Int = 0
    @Volatile
    private var grayscaleMode: Boolean = false

    @Volatile
    private var socket: Socket? = null

    private var ioJob: Job? = null

    fun start(config: ScreencastConfig) {
        updateConfig(config)
        if (ioJob == null) {
            ioJob = scope.launch { ioLoop() }
        }
    }

    fun updateConfig(config: ScreencastConfig) {
        val changed = config.targetIp != targetIp || config.targetPort != targetPort
        targetIp = config.targetIp
        targetPort = config.targetPort
        grayscaleMode = config.grayscaleMode
        if (changed) {
            closeSocket()
        }
    }

    fun stop() {
        ioJob?.cancel()
        ioJob = null
        closeSocket()
        requestCredits.set(0)
        lastProbeMs.set(0)
    }

    fun tryAcquirePermit(): Boolean {
        while (true) {
            val cur = requestCredits.get()
            if (cur <= 0) break
            if (requestCredits.compareAndSet(cur, cur - 1)) return true
        }
        val now = SystemClock.elapsedRealtime()
        val last = lastProbeMs.get()
        if (now - last >= 1000 && lastProbeMs.compareAndSet(last, now)) {
            return true
        }
        return false
    }

    fun sendJpegFrame(jpegBytes: ByteArray): Boolean {
        return sendFrame(ScreencastFrame(jpegBytes))
    }

    fun sendFrame(frame: ScreencastFrame): Boolean {
        val sock = socket ?: return false
        if (!sock.isConnected) return false
        if (frame.jpegBytes.isEmpty()) return false
        if (frame.roiEnabled) return false

        val len = frame.jpegBytes.size
        var lenField = len
        if (grayscaleMode) {
            lenField = lenField or ScreencastProtocol.TCP_LEN_FLAG_GRAYSCALE
        }
        val header = ByteArray(7)
        header[0] = 'J'.code.toByte()
        header[1] = 'P'.code.toByte()
        header[2] = 'G'.code.toByte()
        header[3] = (lenField and 0xFF).toByte()
        header[4] = ((lenField ushr 8) and 0xFF).toByte()
        header[5] = ((lenField ushr 16) and 0xFF).toByte()
        header[6] = ((lenField ushr 24) and 0xFF).toByte()

        return try {
            synchronized(sendLock) {
                val out = sock.getOutputStream()
                out.write(header)
                out.write(frame.jpegBytes)
                out.flush()
            }
            true
        } catch (_: Exception) {
            closeSocket()
            false
        }
    }

    private suspend fun ioLoop() {
        while (scope.isActive) {
            val ip = targetIp
            val port = targetPort
            if (ip.isBlank() || port <= 0) {
                delay(300)
                continue
            }
            try {
                val sock = Socket()
                sock.tcpNoDelay = true
                sock.soTimeout = 2000
                sock.connect(InetSocketAddress(ip, port), 2000)
                socket = sock
                requestCredits.set(1)
                readRequests(sock)
            } catch (_: Exception) {
                closeSocket()
                delay(500)
            }
        }
    }

    private suspend fun readRequests(sock: Socket) {
        val input = sock.getInputStream()
        val request = ScreencastProtocol.REQUEST_BYTES
        val buffer = ByteArray(256)
        var match = 0

        while (scope.isActive && sock.isConnected) {
            val read = try {
                input.read(buffer)
            } catch (_: Exception) {
                -1
            }
            if (read <= 0) break
            for (i in 0 until read) {
                val b = buffer[i]
                if (b == request[match]) {
                    match++
                    if (match == request.size) {
                        requestCredits.updateAndGet { cur -> if (cur < 2) cur + 1 else 2 }
                        match = 0
                    }
                } else {
                    match = if (b == request[0]) 1 else 0
                }
            }
        }
        closeSocket()
    }

    private fun closeSocket() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }
}

private class KcpSender {
    companion object {
        private const val KCP_KEEPALIVE_CHECK_MS = 250L
        private const val KCP_KEEPALIVE_RESEND_MS = 1000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendLock = Any()

    @Volatile
    private var targetIp: String = ""
    @Volatile
    private var targetPort: Int = 0
    @Volatile
    private var grayscaleMode: Boolean = false

    @Volatile
    private var ukcp: Ukcp? = null
    private var client: KcpClient? = null
    private var ioJob: Job? = null
    private var controlJob: Job? = null
    private var keepaliveJob: Job? = null
    @Volatile
    private var lastFullFramePayload: ByteArray? = null
    private val lastKcpWriteMs = AtomicLong(0)
    private val channelConfig = ChannelConfig().apply {
        setConv(ScreencastProtocol.KCP_CONV)
        nodelay(true, 10, 2, true)
        setAckNoDelay(true)
        setFastFlush(true)
        setMtu(ScreencastProtocol.UDP_MAX_PAYLOAD)
        setSndwnd(256)
        setRcvwnd(256)
        setUseConvChannel(true)
    }

    private val listener = object : KcpListener {
        override fun onConnected(ukcp: Ukcp) {
            this@KcpSender.ukcp = ukcp
        }

        override fun handleReceive(byteBuf: io.netty.buffer.ByteBuf, ukcp: Ukcp) {
            byteBuf.release()
        }

        override fun handleException(ex: Throwable, ukcp: Ukcp?) {
            try {
                ukcp?.close()
            } catch (_: Exception) {
            }
            if (this@KcpSender.ukcp == ukcp) {
                this@KcpSender.ukcp = null
            }
        }

        override fun handleClose(ukcp: Ukcp) {
            if (this@KcpSender.ukcp == ukcp) {
                this@KcpSender.ukcp = null
            }
        }
    }

    fun start(config: ScreencastConfig) {
        updateConfig(config)
        if (ioJob == null) {
            ioJob = scope.launch { ioLoop() }
        }
        if (controlJob == null) {
            controlJob = scope.launch { controlLoop() }
        }
        if (keepaliveJob == null) {
            keepaliveJob = scope.launch { keepaliveLoop() }
        }
    }

    fun updateConfig(config: ScreencastConfig) {
        val changed = config.targetIp != targetIp || config.targetPort != targetPort
        targetIp = config.targetIp
        targetPort = config.targetPort
        grayscaleMode = config.grayscaleMode
        if (changed) {
            closeClient()
            lastKcpWriteMs.set(0)
            lastFullFramePayload = null
        }
    }

    fun stop() {
        ioJob?.cancel()
        ioJob = null
        controlJob?.cancel()
        controlJob = null
        keepaliveJob?.cancel()
        keepaliveJob = null
        lastKcpWriteMs.set(0)
        lastFullFramePayload = null
        closeClient()
    }

    fun sendJpegFrame(jpegBytes: ByteArray): Boolean {
        return sendFrame(ScreencastFrame(jpegBytes))
    }

    fun sendFrame(frame: ScreencastFrame): Boolean {
        val conn = ukcp ?: return false
        if (frame.jpegBytes.isEmpty()) return false
        val payload = buildKcpFrame(frame)
        return sendPayload(payload, rememberFullFrame = !frame.roiEnabled)
    }

    private fun sendPayload(payload: ByteArray, rememberFullFrame: Boolean): Boolean {
        val conn = ukcp ?: return false
        val buf = Unpooled.wrappedBuffer(payload)
        return try {
            synchronized(sendLock) {
                val ok = conn.write(buf)
                buf.release()
                if (ok) {
                    lastKcpWriteMs.set(SystemClock.elapsedRealtime())
                    if (rememberFullFrame) {
                        lastFullFramePayload = payload
                    }
                }
                ok
            }
        } catch (_: Exception) {
            buf.release()
            false
        }
    }

    private suspend fun keepaliveLoop() {
        while (scope.isActive) {
            delay(KCP_KEEPALIVE_CHECK_MS)
            val payload = lastFullFramePayload ?: continue
            if (ukcp == null) continue
            val now = SystemClock.elapsedRealtime()
            if (now - lastKcpWriteMs.get() >= KCP_KEEPALIVE_RESEND_MS) {
                sendPayload(payload, rememberFullFrame = false)
            }
        }
    }

    private suspend fun ioLoop() {
        while (scope.isActive) {
            val ip = targetIp
            val port = targetPort
            if (ip.isBlank() || port <= 0) {
                delay(300)
                continue
            }
            try {
                val client = ensureClient()
                val remote = InetSocketAddress(ip, port)
                val connection = client.connect(remote, channelConfig, listener)
                ukcp = connection
                while (scope.isActive && ukcp == connection) {
                    delay(500)
                }
            } catch (_: Exception) {
                closeClient()
                delay(500)
            }
        }
    }

    private fun ensureClient(): KcpClient {
        val existing = client
        if (existing != null) return existing
        val created = KcpClient()
        created.init(channelConfig)
        client = created
        return created
    }

    private suspend fun controlLoop() {
        while (scope.isActive) {
            val socket = try {
                DatagramSocket(ScreencastProtocol.KCP_CONTROL_PORT).apply {
                    soTimeout = 500
                }
            } catch (_: Exception) {
                delay(500)
                continue
            }

            socket.use { sock ->
                val buffer = ByteArray(64)
                while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        sock.receive(packet)
                    } catch (_: java.net.SocketTimeoutException) {
                        continue
                    } catch (_: Exception) {
                        break
                    }
                    handleControlPacket(sock, packet)
                }
            }
        }
    }

    private fun handleControlPacket(sock: DatagramSocket, packet: DatagramPacket) {
        if (packet.length < ScreencastProtocol.CONTROL_HEADER_BYTES) return
        val data = packet.data
        val offset = packet.offset
        if (!startsWith(data, offset, ScreencastProtocol.MAGIC_CONTROL)) return
        if (data[offset + 4] != ScreencastProtocol.VERSION_JPEG) return
        if (data[offset + 5] != ScreencastProtocol.CONTROL_TYPE_KCP_RESET) return
        if (data[offset + 6] != ScreencastProtocol.CONTROL_KCP_RESET_REQUEST) return

        closeClient()
        val ack = ByteArray(ScreencastProtocol.CONTROL_HEADER_BYTES)
        System.arraycopy(ScreencastProtocol.MAGIC_CONTROL, 0, ack, 0, ScreencastProtocol.MAGIC_CONTROL.size)
        ack[4] = ScreencastProtocol.VERSION_JPEG
        ack[5] = ScreencastProtocol.CONTROL_TYPE_KCP_RESET
        ack[6] = ScreencastProtocol.CONTROL_KCP_RESET_ACK
        try {
            val reply = DatagramPacket(ack, ack.size, packet.address, targetPort)
            sock.send(reply)
        } catch (_: Exception) {
        }
    }

    private fun startsWith(data: ByteArray, offset: Int, prefix: ByteArray): Boolean {
        if (offset < 0 || data.size - offset < prefix.size) return false
        for (i in prefix.indices) {
            if (data[offset + i] != prefix[i]) return false
        }
        return true
    }

    private fun buildKcpFrame(frame: ScreencastFrame): ByteArray {
        val roiEnabled = frame.roiEnabled && frame.roiW > 0 && frame.roiH > 0
        val headerSize = ScreencastProtocol.KCP_HEADER_BYTES +
            (if (roiEnabled) ScreencastProtocol.ROI_HEADER_BYTES else 0)
        val header = ByteArray(headerSize)
        System.arraycopy(ScreencastProtocol.MAGIC_KCP, 0, header, 0, 4)
        header[4] = ScreencastProtocol.VERSION_JPEG
        var flags = 0
        if (grayscaleMode) {
            flags = flags or ScreencastProtocol.KCP_FLAG_GRAYSCALE.toInt()
        }
        if (roiEnabled) {
            flags = flags or ScreencastProtocol.KCP_FLAG_ROI.toInt()
        }
        header[5] = flags.toByte()
        putUInt32LE(header, 8, frame.jpegBytes.size)
        var roiOffset = ScreencastProtocol.KCP_HEADER_BYTES
        if (roiEnabled) {
            writeRoiHeader(header, roiOffset, frame.roiX, frame.roiY, frame.roiW, frame.roiH)
            roiOffset += ScreencastProtocol.ROI_HEADER_BYTES
        }
        val out = ByteArray(header.size + frame.jpegBytes.size)
        System.arraycopy(header, 0, out, 0, header.size)
        System.arraycopy(frame.jpegBytes, 0, out, header.size, frame.jpegBytes.size)
        return out
    }

    private fun writeRoiHeader(buffer: ByteArray, offset: Int, x: Int, y: Int, w: Int, h: Int) {
        putUInt16LE(buffer, offset, x)
        putUInt16LE(buffer, offset + 2, y)
        putUInt16LE(buffer, offset + 4, w)
        putUInt16LE(buffer, offset + 6, h)
    }

    private fun putUInt16LE(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun putUInt32LE(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buffer[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buffer[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun closeClient() {
        try {
            ukcp?.close()
        } catch (_: Exception) {
        }
        ukcp = null
        try {
            client?.stop()
        } catch (_: Exception) {
        }
        client = null
    }
}

private class UdpSender {
    private val frameId = AtomicInteger(1)

    @Volatile
    private var socket: DatagramSocket? = null
    @Volatile
    private var address: InetAddress? = null
    @Volatile
    private var port: Int = 0
    @Volatile
    private var width: Int = ScreencastProtocol.TARGET_WIDTH
    @Volatile
    private var height: Int = ScreencastProtocol.TARGET_HEIGHT
    @Volatile
    private var quality: Int = 70
    @Volatile
    private var grayscaleMode: Boolean = false

    fun start(config: ScreencastConfig) {
        updateConfig(config)
        if (socket == null) {
            socket = DatagramSocket().apply {
                runCatching { sendBufferSize = 1 shl 20 }
            }
        }
    }

    fun updateConfig(config: ScreencastConfig) {
        address = runCatching { InetAddress.getByName(config.targetIp) }.getOrNull()
        port = config.targetPort
        width = config.width
        height = config.height
        quality = config.jpegQuality.coerceIn(0, 100)
        grayscaleMode = config.grayscaleMode
    }

    fun stop() {
        socket?.close()
        socket = null
        address = null
        port = 0
    }

    fun sendJpegFrame(jpegBytes: ByteArray): Boolean {
        return sendFrame(ScreencastFrame(jpegBytes))
    }

    fun sendFrame(frame: ScreencastFrame): Boolean {
        val sock = socket ?: return false
        val addr = address ?: return false
        if (port <= 0) return false
        if (frame.jpegBytes.isEmpty()) return false

        val frameSize = frame.jpegBytes.size
        val roiEnabled = frame.roiEnabled && frame.roiW > 0 && frame.roiH > 0
        val frameWidth = if (roiEnabled) frame.roiW else width
        val frameHeight = if (roiEnabled) frame.roiH else height
        val maxChunks = ScreencastProtocol.UDP_MAX_CHUNKS
        val chunkSize = ScreencastProtocol.UDP_MAX_PAYLOAD
        val chunkCount = (frameSize + chunkSize - 1) / chunkSize
        if (chunkCount <= 0 || chunkCount > maxChunks) return false
        val fecEnabled = ScreencastProtocol.FEC_DATA_SHARDS > 0 && ScreencastProtocol.FEC_PARITY_SHARDS > 0
        val fecGroupSize = ScreencastProtocol.FEC_DATA_SHARDS
        val fecParityShards = ScreencastProtocol.FEC_PARITY_SHARDS
        val fecHeaderBytes = if (fecEnabled) ScreencastProtocol.FEC_HEADER_BYTES else 0
        val baseHeaderBytes = ScreencastProtocol.PACKET_HEADER_BYTES + fecHeaderBytes
        val roiHeaderBytes = if (roiEnabled) ScreencastProtocol.ROI_HEADER_BYTES else 0

        val frameIdValue = frameId.getAndIncrement()
        val dataHeaderBytes = baseHeaderBytes + ScreencastProtocol.FRAME_HEADER_BYTES + roiHeaderBytes
        val dataBuffer = ByteArray(dataHeaderBytes + chunkSize)
        val dataPacket = DatagramPacket(dataBuffer, dataBuffer.size, addr, port)
        val parityBuffer = if (fecEnabled) ByteArray(chunkSize) else null
        val parityPacketBuffer = if (fecEnabled) ByteArray(baseHeaderBytes + chunkSize) else null
        val parityPacket =
            if (fecEnabled) DatagramPacket(parityPacketBuffer!!, parityPacketBuffer.size, addr, port) else null
        val groupCount = if (fecEnabled) (chunkCount + fecGroupSize - 1) / fecGroupSize else 0

        var packetCounter = 0
        fun paceUdpBurst() {
            val delayMs = ScreencastProtocol.UDP_PACE_DELAY_MS
            if (delayMs > 0) {
                SystemClock.sleep(delayMs)
            } else {
                Thread.yield()
            }
        }

        for (groupIndex in 0 until (if (fecEnabled) groupCount else 1)) {
            if (fecEnabled) {
                java.util.Arrays.fill(parityBuffer!!, 0.toByte())
            }
            val groupStart = if (fecEnabled) groupIndex * fecGroupSize else 0
            val groupEnd = if (fecEnabled) min(groupStart + fecGroupSize, chunkCount) else chunkCount
            for (chunkIndex in groupStart until groupEnd) {
                val isFirst = chunkIndex == 0
                val isLast = chunkIndex == (chunkCount - 1)
                val offset = chunkIndex * chunkSize
                val remaining = frameSize - offset
                val payloadLen = min(remaining, chunkSize)
                val headerBytes = dataHeaderBytes
                val buffer = dataBuffer
                val packet = dataPacket

                writePacketHeader(
                    buffer = buffer,
                    flags = buildFlags(isFirst, isLast, fecEnabled),
                    headerBytes = headerBytes,
                    frameId = frameIdValue,
                    packetId = chunkIndex,
                    packetCount = chunkCount,
                    payloadLen = payloadLen
                )
                if (fecEnabled) {
                    writeFecHeader(
                        buffer = buffer,
                        offset = ScreencastProtocol.PACKET_HEADER_BYTES,
                        dataShards = fecGroupSize,
                        parityShards = fecParityShards,
                        shardIndex = (chunkIndex - groupStart)
                    )
                }
                // UDP重组自救：每个数据分片都带帧元数据，避免第0包丢失时整帧无法建档。
                writeFrameHeader(
                    buffer = buffer,
                    offset = ScreencastProtocol.PACKET_HEADER_BYTES + fecHeaderBytes,
                    width = frameWidth,
                    height = frameHeight,
                    jpegBytes = frameSize,
                    chunkSize = chunkSize,
                    quality = quality,
                    grayscaleMode = grayscaleMode,
                    roiEnabled = roiEnabled
                )
                if (roiEnabled) {
                    writeRoiHeader(
                        buffer = buffer,
                        offset = ScreencastProtocol.PACKET_HEADER_BYTES + fecHeaderBytes +
                            ScreencastProtocol.FRAME_HEADER_BYTES,
                        x = frame.roiX,
                        y = frame.roiY,
                        w = frame.roiW,
                        h = frame.roiH
                    )
                }
                System.arraycopy(frame.jpegBytes, offset, buffer, headerBytes, payloadLen)
                if (fecEnabled && parityBuffer != null) {
                    for (i in 0 until payloadLen) {
                        parityBuffer[i] = (parityBuffer[i].toInt() xor frame.jpegBytes[offset + i].toInt()).toByte()
                    }
                }
                packet.length = headerBytes + payloadLen
                try {
                    sock.send(packet)
                } catch (_: Exception) {
                    return false
                }
                packetCounter++
                if (ScreencastProtocol.UDP_PACE_EVERY_PACKETS > 0 &&
                    packetCounter % ScreencastProtocol.UDP_PACE_EVERY_PACKETS == 0) {
                    paceUdpBurst()
                }
            }
            if (fecEnabled && parityBuffer != null && parityPacketBuffer != null && parityPacket != null) {
                val headerBytes = baseHeaderBytes
                writePacketHeader(
                    buffer = parityPacketBuffer,
                    flags = ScreencastProtocol.FLAG_FEC,
                    headerBytes = headerBytes,
                    frameId = frameIdValue,
                    packetId = groupIndex,
                    packetCount = chunkCount,
                    payloadLen = chunkSize
                )
                writeFecHeader(
                    buffer = parityPacketBuffer,
                    offset = ScreencastProtocol.PACKET_HEADER_BYTES,
                    dataShards = fecGroupSize,
                    parityShards = fecParityShards,
                    shardIndex = fecGroupSize
                )
                System.arraycopy(parityBuffer, 0, parityPacketBuffer, headerBytes, chunkSize)
                parityPacket.length = headerBytes + chunkSize
                try {
                    sock.send(parityPacket)
                } catch (_: Exception) {
                    return false
                }
                packetCounter++
                if (ScreencastProtocol.UDP_PACE_EVERY_PACKETS > 0 &&
                    packetCounter % ScreencastProtocol.UDP_PACE_EVERY_PACKETS == 0) {
                    paceUdpBurst()
                }
            }
            if (fecEnabled && ScreencastProtocol.UDP_PACE_EVERY_FEC_GROUP && groupIndex < groupCount - 1) {
                // UDP帧内节流点：一个FEC组(4个数据分片+1个校验分片)发完再让出1ms，降低协议栈突发压力。
                paceUdpBurst()
            }
            if (!fecEnabled) {
                break
            }
        }
        return true
    }

    private fun buildFlags(isFirst: Boolean, isLast: Boolean, fecEnabled: Boolean): Byte {
        var flags = 0
        if (isFirst) flags = flags or ScreencastProtocol.FLAG_FIRST.toInt()
        if (isLast) flags = flags or ScreencastProtocol.FLAG_LAST.toInt()
        if (fecEnabled) flags = flags or ScreencastProtocol.FLAG_FEC.toInt()
        return flags.toByte()
    }

    private fun writePacketHeader(
        buffer: ByteArray,
        flags: Byte,
        headerBytes: Int,
        frameId: Int,
        packetId: Int,
        packetCount: Int,
        payloadLen: Int
    ) {
        System.arraycopy(ScreencastProtocol.MAGIC_PACKET, 0, buffer, 0, 4)
        buffer[4] = ScreencastProtocol.VERSION_JPEG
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
        width: Int,
        height: Int,
        jpegBytes: Int,
        chunkSize: Int,
        quality: Int,
        grayscaleMode: Boolean,
        roiEnabled: Boolean,
    ) {
        System.arraycopy(ScreencastProtocol.MAGIC_FRAME, 0, buffer, offset, 4)
        buffer[offset + 4] = ScreencastProtocol.VERSION_JPEG
        buffer[offset + 5] = ScreencastProtocol.COLORSPACE_RGB565
        putUInt16LE(buffer, offset + 6, width)
        putUInt16LE(buffer, offset + 8, height)
        putUInt32LE(buffer, offset + 10, jpegBytes)
        putUInt16LE(buffer, offset + 14, chunkSize)
        buffer[offset + 16] = quality.toByte()
        var reserved = 0
        if (grayscaleMode) {
            reserved = reserved or ScreencastProtocol.FRAME_FLAG_GRAYSCALE.toInt()
        }
        if (roiEnabled) {
            reserved = reserved or ScreencastProtocol.FRAME_FLAG_ROI.toInt()
        }
        buffer[offset + 17] = reserved.toByte()
    }

    private fun writeRoiHeader(
        buffer: ByteArray,
        offset: Int,
        x: Int,
        y: Int,
        w: Int,
        h: Int
    ) {
        putUInt16LE(buffer, offset, x)
        putUInt16LE(buffer, offset + 2, y)
        putUInt16LE(buffer, offset + 4, w)
        putUInt16LE(buffer, offset + 6, h)
    }

    private fun writeFecHeader(
        buffer: ByteArray,
        offset: Int,
        dataShards: Int,
        parityShards: Int,
        shardIndex: Int
    ) {
        buffer[offset] = dataShards.toByte()
        buffer[offset + 1] = parityShards.toByte()
        buffer[offset + 2] = shardIndex.toByte()
        buffer[offset + 3] = 0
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
}
