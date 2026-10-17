/**
 * 仪表 UDP/LAN 发现与探测。
 *
 * 边界：仪表设备域；禁止与车锁/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.instrument.connection.internal

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import com.gtapp.gtmap.device.core.BluetoothOperationGate
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import com.gtapp.gtmap.core.GtLog
import android.util.SparseIntArray
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.URLEncoder
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.random.Random

private const val DISCOVERY_TAG = "GtPairing"

internal fun DevicePairingCoordinator.startDiscoveryListener(
    appContext: Context,
    adapter: BluetoothAdapter,
    payload: InstrumentPairingCode,
    sessionToken: String,
) {
    stopDiscoveryListener()
    val generation = activeConnectionGeneration
    GtLog.i(DISCOVERY_TAG, "Start UDP discovery listener port=$DISCOVERY_PORT deviceId=${payload.deviceId}")
    discoveryJob = scope.launch {
        val startedAt = System.currentTimeMillis()
        var acceptedOnce = false
        var lastSeenAtMillis = 0L
        var linkUnstableMarked = false
        var lastRememberedStoreUpdateAtMillis = 0L
        val socket = runCatching {
            DatagramSocket(null).apply {
                reuseAddress = true
                soTimeout = SOCKET_TIMEOUT_MS
                bind(InetSocketAddress(DISCOVERY_PORT))
            }
        }.getOrElse { error ->
            GtLog.w(DISCOVERY_TAG, "Discovery listener failed: ${error.message ?: error.javaClass.simpleName}")
            _state.value = _state.value.copy(
                status = PairingStatus.Error,
                errorDetail = "无法监听投屏仪表发现包，请检查附近设备/本地网络权限后重试",
                phaseDetail = "无法监听投屏仪表发现包",
            )
            return@launch
        }

        discoverySocket = socket
        val buffer = ByteArray(256)

        while (isActive && generation == activeConnectionGeneration && expectedDeviceId == payload.deviceId) {
            val packet = DatagramPacket(buffer, buffer.size)
            val received = runCatching {
                socket.receive(packet)
                packet
            }.getOrNull()
            val now = System.currentTimeMillis()
            if (received == null) {
                continue
            }

            val body = String(received.data, 0, received.length, Charsets.UTF_8)
            GtLog.d(DISCOVERY_TAG, "Discovery packet from ${received.address.hostAddress}: $body")
            val device = parseDiscoveryPacket(
                body = body,
                fallbackIp = received.address.hostAddress.orEmpty(),
                expectedDeviceId = payload.deviceId,
                expectedSessionToken = sessionToken,
            ) ?: continue
            if (generation != activeConnectionGeneration || expectedDeviceId != payload.deviceId || expectedSessionToken != sessionToken) {
                GtLog.d(DISCOVERY_TAG, "Ignoring stale discovery evidence deviceId=${payload.deviceId} generation=$generation active=$activeConnectionGeneration")
                continue
            }
            lastSeenAtMillis = now
            if (!acceptedOnce) {
                acceptedOnce = true
                linkUnstableMarked = false
                lastRememberedStoreUpdateAtMillis = now
                discoveryGenerationCounter += 1
                clearAutoProvisioning()
                bleProvisionRetryCount = 0
                bleProvisioningInFlight = false
                stopActiveBleScan()
                GtLog.i(DISCOVERY_TAG, "Discovery accepted ip=${device.ip} port=${device.port}")
                val rememberedDevice = RememberedInstrumentDevice(
                    deviceId = payload.deviceId,
                    wifiMac = payload.wifiMac,
                    bleMac = payload.bleMac,
                    ip = device.ip,
                    port = device.port,
                    lastSeenAtMillis = now,
                )
                val remembered = if (legacyPersistenceEnabled) {
                    InstrumentSessionDeviceCache.upsert(appContext, rememberedDevice)
                } else {
                    listOf(rememberedDevice) + _state.value.rememberedDevices
                        .filterNot { it.deviceId.equals(rememberedDevice.deviceId, ignoreCase = true) }
                        .take(5)
                }
                _state.value = _state.value.copy(
                    status = PairingStatus.DeviceReady,
                    discoveredIp = device.ip,
                    discoveredPort = device.port,
                    discoveryGeneration = discoveryGenerationCounter,
                    errorDetail = null,
                    phaseDetail = "设备已接入热点，配网完成",
                    deviceStatusText = "GTDISC 心跳正常",
                    connectionRetryCount = 0,
                    lastSeenAtMillis = now,
                    rememberedDevices = remembered,
                )
                requestRemoteThemeStatus()
            } else {
                val remembered = if (now - lastRememberedStoreUpdateAtMillis >= 30000L) {
                    lastRememberedStoreUpdateAtMillis = now
                    val rememberedDevice = RememberedInstrumentDevice(
                        deviceId = payload.deviceId,
                        wifiMac = payload.wifiMac,
                        bleMac = payload.bleMac,
                        ip = device.ip,
                        port = device.port,
                        lastSeenAtMillis = now,
                    )
                    if (legacyPersistenceEnabled) {
                        InstrumentSessionDeviceCache.upsert(appContext, rememberedDevice)
                    } else {
                        listOf(rememberedDevice) + _state.value.rememberedDevices
                            .filterNot { it.deviceId.equals(rememberedDevice.deviceId, ignoreCase = true) }
                            .take(5)
                    }
                } else {
                    _state.value.rememberedDevices
                }
                if (_state.value.status != PairingStatus.DeviceReady || linkUnstableMarked) {
                    linkUnstableMarked = false
                    bleProvisionRetryCount = 0
                    bleProvisioningInFlight = false
                    stopActiveBleScan()
                    _state.value = _state.value.copy(
                        status = PairingStatus.DeviceReady,
                        discoveredIp = device.ip,
                        discoveredPort = device.port,
                        errorDetail = null,
                        phaseDetail = "设备心跳恢复",
                        deviceStatusText = "GTDISC 心跳正常",
                        connectionRetryCount = 0,
                        lastSeenAtMillis = now,
                        rememberedDevices = remembered,
                    )
                } else {
                    _state.value = _state.value.copy(
                        discoveredIp = device.ip,
                        discoveredPort = device.port,
                        errorDetail = null,
                        deviceStatusText = "GTDISC 心跳正常",
                        connectionRetryCount = 0,
                        lastSeenAtMillis = now,
                        rememberedDevices = remembered,
                    )
                }
            }
        }
    }
}

internal fun DevicePairingCoordinator.triggerAutoReprovision(
    appContext: Context,
    payload: InstrumentPairingCode,
    detail: String,
) {
    if (autoRecoveryLaunchJob?.isActive == true ||
        _state.value.status == PairingStatus.AutoReconnecting
    ) {
        GtLog.d(DISCOVERY_TAG, "Recovery already scheduled deviceId=${payload.deviceId}")
        return
    }
    val now = System.currentTimeMillis()
    if (now - lastAutoReprovisionAtMillis < AUTO_REPROVISION_COOLDOWN_MS) {
        _state.value = _state.value.copy(
            status = PairingStatus.LinkUnstable,
            phaseDetail = "$detail，等待冷却后重试",
            connectionRetryCount = currentConnectionRetryCount(),
        )
        return
    }
    lastAutoReprovisionAtMillis = now
    _state.value = _state.value.copy(
        status = PairingStatus.AutoReconnecting,
        phaseDetail = detail,
        errorDetail = null,
        connectionRetryCount = currentConnectionRetryCount(),
    )
    autoRecoveryLaunchJob = scope.launch {
        try {
            stopConnectionObservers()
            delay(250)
            hotspotBandRetryCount = 0
            hotspotStartRetryCount = 0
            bleProvisionRetryCount = 0
            startInternal(appContext, payload, autoRecovery = true, forceNewHotspot = false)
        } finally {
            autoRecoveryLaunchJob = null
        }
    }
}

internal fun DevicePairingCoordinator.stopDiscoveryListener() {
    discoveryJob?.cancel()
    discoveryJob = null
    runCatching { discoverySocket?.close() }
    discoverySocket = null
}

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
