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

