package com.gtapp.gtmap.screencast

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlin.math.max

data class SpeedTestReport(
    val upKbps: Float,
    val downKbps: Float,
    val upBytes: Int,
    val downBytes: Int,
    val upMs: Int,
    val downMs: Int
)

class SpeedTestClient {
    private val dataPrefix = "GT_SPD_DATA".toByteArray(Charsets.US_ASCII)
    private val resultPrefix = "GT_SPD_RESULT".toByteArray(Charsets.US_ASCII)

    suspend fun run(
        targetIp: String,
        controlPort: Int,
        durationMs: Int,
        payloadSize: Int
    ): SpeedTestReport = withContext(Dispatchers.IO) {
        val address = InetAddress.getByName(targetIp)
        val safeDuration = durationMs.coerceIn(200, 10_000)
        val safePayload = payloadSize.coerceIn(64, 1400)
        DatagramSocket().use { socket ->
            socket.soTimeout = 200
            val down = runDownlink(socket, address, controlPort, safeDuration, safePayload)
            val up = runUplink(socket, address, controlPort, safeDuration, safePayload)
            SpeedTestReport(
                upKbps = calcKbps(up.bytes, up.ms),
                downKbps = calcKbps(down.bytes, down.ms),
                upBytes = up.bytes,
                downBytes = down.bytes,
                upMs = up.ms,
                downMs = down.ms
            )
        }
    }

    private fun runDownlink(
        socket: DatagramSocket,
        address: InetAddress,
        controlPort: Int,
        durationMs: Int,
        payloadSize: Int
    ): TestResult {
        val command = "GT_SPD_DOWN,$durationMs,$payloadSize"
        sendCommand(socket, address, controlPort, command)
        val endTime = SystemClock.elapsedRealtime() + durationMs
        var bytes = 0
        val buffer = ByteArray(dataPrefix.size + payloadSize + 64)
        val packet = DatagramPacket(buffer, buffer.size)
        while (SystemClock.elapsedRealtime() < endTime) {
            try {
                socket.receive(packet)
                val len = packet.length
                if (len > dataPrefix.size && startsWith(buffer, len, dataPrefix)) {
                    bytes += (len - dataPrefix.size)
                }
            } catch (_: SocketTimeoutException) {
            } finally {
                packet.length = buffer.size
            }
        }
        drainSocket(socket, 200)
        return TestResult(bytes, durationMs)
    }

    private fun runUplink(
        socket: DatagramSocket,
        address: InetAddress,
        controlPort: Int,
        durationMs: Int,
        payloadSize: Int
    ): TestResult {
        val command = "GT_SPD_UP,$durationMs,$payloadSize"
        sendCommand(socket, address, controlPort, command)
        val payload = ByteArray(dataPrefix.size + payloadSize)
        System.arraycopy(dataPrefix, 0, payload, 0, dataPrefix.size)
        for (i in dataPrefix.size until payload.size) {
            payload[i] = (i and 0xFF).toByte()
        }
        val packet = DatagramPacket(payload, payload.size, address, controlPort)
        val startTime = SystemClock.elapsedRealtime()
        var bytesSent = 0
        while (SystemClock.elapsedRealtime() - startTime < durationMs) {
            socket.send(packet)
            bytesSent += payloadSize
        }
        val result = waitForResult(socket, "UP", 1500)
        return if (result != null) {
            TestResult(result.bytes, result.ms)
        } else {
            TestResult(bytesSent, durationMs)
        }
    }

    private fun sendCommand(
        socket: DatagramSocket,
        address: InetAddress,
        controlPort: Int,
        command: String
    ) {
        val payload = command.toByteArray(Charsets.US_ASCII)
        socket.send(DatagramPacket(payload, payload.size, address, controlPort))
    }

    private fun waitForResult(
        socket: DatagramSocket,
        direction: String,
        timeoutMs: Int
    ): ResultPayload? {
        val endTime = SystemClock.elapsedRealtime() + timeoutMs
        val buffer = ByteArray(256)
        val packet = DatagramPacket(buffer, buffer.size)
        while (SystemClock.elapsedRealtime() < endTime) {
            try {
                socket.receive(packet)
                val len = packet.length
                val result = parseResult(buffer, len)
                if (result != null && result.direction == direction) {
                    return result
                }
            } catch (_: SocketTimeoutException) {
            } finally {
                packet.length = buffer.size
            }
        }
        return null
    }

    private fun parseResult(buffer: ByteArray, len: Int): ResultPayload? {
        if (len <= resultPrefix.size || !startsWith(buffer, len, resultPrefix)) {
            return null
        }
        val text = String(buffer, 0, len, Charsets.US_ASCII)
        val parts = text.split(",")
        val dir = parts.getOrNull(1) ?: return null
        val bytes = parts.getOrNull(2)?.toIntOrNull() ?: return null
        val ms = parts.getOrNull(3)?.toIntOrNull() ?: return null
        return ResultPayload(dir, bytes, ms)
    }

    private fun drainSocket(socket: DatagramSocket, timeoutMs: Int) {
        val endTime = SystemClock.elapsedRealtime() + timeoutMs
        val buffer = ByteArray(256)
        val packet = DatagramPacket(buffer, buffer.size)
        while (SystemClock.elapsedRealtime() < endTime) {
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) {
                break
            } finally {
                packet.length = buffer.size
            }
        }
    }

    private fun startsWith(buffer: ByteArray, len: Int, prefix: ByteArray): Boolean {
        if (len < prefix.size) return false
        for (i in prefix.indices) {
            if (buffer[i] != prefix[i]) return false
        }
        return true
    }

    private fun calcKbps(bytes: Int, ms: Int): Float {
        if (bytes <= 0 || ms <= 0) return 0f
        return bytes * 8f / max(1, ms)
    }

    private data class TestResult(val bytes: Int, val ms: Int)
    private data class ResultPayload(val direction: String, val bytes: Int, val ms: Int)
}
 