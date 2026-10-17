package com.gtapp.gtmap.device.instrument.connection.internal

import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.screencast.ScreencastProtocol
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface

private const val TAG = "GtPairing"
private const val LAN_CONTROL_PORT = 37023
private const val LAN_PROBE_TIMEOUT_MS = 300
private const val LAN_PROBE_RESPONSE_BYTES = 512

internal fun probeLanTarget(target: LanProbeTarget, expectedDeviceId: String): DiscoveredDevice? {
    val seq = System.currentTimeMillis()
    val payload = "GTCMD;1;device_id=$expectedDeviceId;cmd=status_get;src=probe;seq=$seq"
    val bytes = payload.toByteArray(Charsets.UTF_8)
    return runCatching {
        DatagramSocket(null).use { socket ->
            socket.reuseAddress = true
            socket.broadcast = target.broadcast
            socket.soTimeout = LAN_PROBE_TIMEOUT_MS
            socket.bind(InetSocketAddress(0))
            socket.send(
                DatagramPacket(
                    bytes,
                    bytes.size,
                    target.address,
                    LAN_CONTROL_PORT,
                )
            )

            val buffer = ByteArray(LAN_PROBE_RESPONSE_BYTES)
            val deadline = System.currentTimeMillis() + LAN_PROBE_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                val received = try {
                    socket.receive(packet)
                    packet
                } catch (_: java.net.SocketTimeoutException) {
                    break
                }
                val body = String(received.data, 0, received.length, Charsets.UTF_8)
                val device = parseLanProbeResponse(
                    body = body,
                    fallbackIp = received.address.hostAddress.orEmpty(),
                    expectedDeviceId = expectedDeviceId,
                    streamPort = target.streamPort,
                )
                if (device != null) {
                    return@runCatching device
                }
            }
            null
        }
    }.onFailure { error ->
        GtLog.d(TAG, "LAN probe failed: ${error.message ?: error.javaClass.simpleName}")
    }.getOrNull()
}

internal fun parseLanProbeResponse(
    body: String,
    fallbackIp: String,
    expectedDeviceId: String,
    streamPort: Int,
): DiscoveredDevice? {
    if (!body.startsWith("GTSTAT;1;")) {
        return null
    }
    val fields = parseControlFields(body)
    if (fields["device_id"] != expectedDeviceId) {
        return null
    }
    val ip = fallbackIp.takeIf(::isValidIpv4) ?: return null
    val port = streamPort.takeIf { it in 1..65535 } ?: ScreencastProtocol.UDP_DATA_PORT
    return DiscoveredDevice(
        ip = ip,
        port = port,
        firmwareVersion = parseDeviceFirmwareVersion(fields),
        firmwareBuild = parseDeviceFirmwareBuild(fields),
        displayMode = fields["mode"]?.trim()?.takeIf { it.isNotBlank() },
        brightness = fields["brightness"]?.toIntOrNull(),
    )
}

internal fun getLanProbeBroadcastAddresses(seedIps: Set<String>): List<InetAddress> {
    val addresses = linkedSetOf<InetAddress>()
    seedIps.mapNotNull(::subnetBroadcastFromIpv4).forEach(addresses::add)
    runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces()
        while (interfaces.hasMoreElements()) {
            val iface = interfaces.nextElement()
            if (!iface.isUp || iface.isLoopback) {
                continue
            }
            iface.interfaceAddresses.forEach { address ->
                address.broadcast?.let(addresses::add)
            }
        }
    }
    runCatching {
        addresses += InetAddress.getByName("255.255.255.255")
    }
    return addresses.toList()
}

internal fun subnetBroadcastFromIpv4(ip: String): InetAddress? {
    val parts = ip.split(".")
    if (parts.size != 4) {
        return null
    }
    val bytes = ByteArray(4)
    for (index in 0..2) {
        val value = parts[index].toIntOrNull() ?: return null
        if (value !in 0..255) {
            return null
        }
        bytes[index] = value.toByte()
    }
    bytes[3] = 255.toByte()
    return runCatching { InetAddress.getByAddress(bytes) }.getOrNull()
}

internal data class DiscoveredDevice(
    val ip: String,
    val port: Int,
    val firmwareVersion: String? = null,
    val firmwareBuild: Int? = null,
    val displayMode: String? = null,
    val brightness: Int? = null,
)

internal data class LanProbeTarget(
    val address: InetAddress,
    val streamPort: Int,
    val broadcast: Boolean,
)

internal fun parseDiscoveryPacket(
    body: String,
    fallbackIp: String,
    expectedDeviceId: String,
    expectedSessionToken: String,
): DiscoveredDevice? {
    val trimmed = body.trim()
    if (!trimmed.startsWith("GTDISC;")) {
        return null
    }

    val values = trimmed
        .split(';')
        .drop(2)
        .mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq <= 0 || eq >= part.lastIndex) {
                return@mapNotNull null
            }
            part.substring(0, eq) to part.substring(eq + 1)
        }
        .toMap()

    if (values["device_id"] != expectedDeviceId || values["session"] != expectedSessionToken) {
        return null
    }

    val ip = values["ip"]?.takeIf(::isValidIpv4) ?: fallbackIp.takeIf(::isValidIpv4) ?: return null
    val port = values["port"]?.toIntOrNull()?.takeIf { it in 1..65535 }
        ?: ScreencastProtocol.UDP_DATA_PORT
    return DiscoveredDevice(ip = ip, port = port)
}
