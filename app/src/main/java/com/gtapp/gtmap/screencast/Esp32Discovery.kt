package com.gtapp.gtmap.screencast

import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

data class Esp32DiscoveryResult(
    val ip: String,
    val port: Int,
    val name: String?,
    val width: Int? = null,
    val height: Int? = null
)

class Esp32Discovery(private val context: Context) {
    suspend fun discover(timeoutMs: Long = 1500L): List<Esp32DiscoveryResult> {
        return withContext(Dispatchers.IO) {
            val results = mutableListOf<Esp32DiscoveryResult>()
            val socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 300
            }
            val payload = "GT_DSC_1".toByteArray(Charsets.US_ASCII)
            val addresses = getBroadcastAddresses()
            for (address in addresses) {
                try {
                    socket.send(DatagramPacket(payload, payload.size, address, 37021))
                } catch (_: Exception) {
                }
            }

            val endTime = SystemClock.elapsedRealtime() + timeoutMs
            while (SystemClock.elapsedRealtime() < endTime) {
                try {
                    val buf = ByteArray(256)
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val text = String(packet.data, 0, packet.length, Charsets.US_ASCII)
                    val senderIp = packet.address?.hostAddress ?: continue
                    val result = parseResponse(text, senderIp)
                    if (result != null) {
                        results.add(result)
                    }
                } catch (_: SocketTimeoutException) {
                }
            }
            socket.close()
            results
        }
    }

    private fun parseResponse(message: String, senderIp: String): Esp32DiscoveryResult? {
        if (!message.startsWith("GT_DSC_ACK")) return null
        val parts = message.split(",")
        val port = parts.getOrNull(1)?.toIntOrNull() ?: 37020
        val name = parts.getOrNull(2)
        val width = parts.getOrNull(3)?.toIntOrNull()
        val height = parts.getOrNull(4)?.toIntOrNull()
        return Esp32DiscoveryResult(senderIp, port, name, width, height)
    }

    private fun getBroadcastAddress(): InetAddress? {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val dhcp = wifiManager?.dhcpInfo ?: return null
        val ip = dhcp.ipAddress
        val mask = dhcp.netmask
        val broadcast = (ip and mask) or mask.inv()
        val bytes = byteArrayOf(
            (broadcast and 0xFF).toByte(),
            (broadcast shr 8 and 0xFF).toByte(),
            (broadcast shr 16 and 0xFF).toByte(),
            (broadcast shr 24 and 0xFF).toByte()
        )
        return InetAddress.getByAddress(bytes)
    }

    private fun getBroadcastAddresses(): List<InetAddress> {
        val addresses = LinkedHashSet<InetAddress>()
        val fromWifi = getBroadcastAddress()
        if (fromWifi != null) {
            addresses.add(fromWifi)
        }
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val it = iface.interfaceAddresses.iterator()
                while (it.hasNext()) {
                    val addr = it.next()
                    val broadcast = addr.broadcast
                    if (broadcast != null) {
                        addresses.add(broadcast)
                    }
                }
            }
        } catch (_: Exception) {
        }
        try {
            addresses.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {
        }
        return addresses.toList()
    }
}
