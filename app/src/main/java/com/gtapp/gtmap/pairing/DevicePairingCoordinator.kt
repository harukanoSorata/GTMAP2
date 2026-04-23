package com.gtapp.gtmap.pairing

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.gtapp.gtmap.screencast.ScreencastProtocol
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
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

enum class PairingStatus {
    Idle,
    StartingHotspot,
    ConnectingBluetooth,
    ProvisioningDevice,
    WaitingForDevice,
    DeviceReady,
    Error,
}

enum class RemoteDisplayMode(val wireValue: String) {
    Stream("stream"),
    Dashboard("lvgl"),
}

data class PairingUiState(
    val status: PairingStatus = PairingStatus.Idle,
    val deviceId: String = "",
    val wifiMac: String = "",
    val bleMac: String = "",
    val hotspotSsid: String = "",
    val hotspotPassword: String = "",
    val discoveredIp: String? = null,
    val discoveredPort: Int = ScreencastProtocol.KCP_DATA_PORT,
    val discoveryGeneration: Long = 0L,
    val errorDetail: String? = null,
)

object DevicePairingCoordinator {
    private const val DISCOVERY_PORT = 37022
    private const val CONTROL_PORT = 37023
    private const val SOCKET_TIMEOUT_MS = 1000
    private const val BLE_CHUNK_DATA_BYTES = 14

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val callbackHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(PairingUiState())

    @Volatile
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    @Volatile
    private var discoverySocket: DatagramSocket? = null

    @Volatile
    private var bluetoothGatt: BluetoothGatt? = null

    private var discoveryJob: Job? = null
    private var discoveryGenerationCounter = 0L
    private var hotspotGenerationCounter = 0L
    private var expectedDeviceId: String? = null
    private var expectedSessionToken: String? = null

    private val serviceUuid: UUID = UUID.fromString("9d0a0001-7b4f-4ce6-9f7d-1d71b2b1a001")
    private val provisionUuid: UUID = UUID.fromString("9d0a0002-7b4f-4ce6-9f7d-1d71b2b1a001")

    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    fun sendDisplayMode(mode: RemoteDisplayMode): Boolean {
        val snapshot = _state.value
        val targetIp = snapshot.discoveredIp ?: return false
        val deviceId = snapshot.deviceId.takeIf { it.isNotBlank() } ?: return false
        scope.launch {
            repeat(3) { attempt ->
                runCatching {
                    DatagramSocket().use { socket ->
                        val payload = "GTCMD;1;device_id=$deviceId;mode=${mode.wireValue}"
                        val bytes = payload.toByteArray(Charsets.UTF_8)
                        val packet = DatagramPacket(
                            bytes,
                            bytes.size,
                            InetSocketAddress(targetIp, CONTROL_PORT)
                        )
                        socket.send(packet)
                    }
                }
                if (attempt < 2) {
                    delay(80)
                }
            }
        }
        return true
    }

    fun start(context: Context, payload: PairingQrPayload) {
        stop(clearState = false)
        hotspotGenerationCounter += 1
        val hotspotGeneration = hotspotGenerationCounter

        val appContext = context.applicationContext
        val wifiManager = appContext.getSystemService(WifiManager::class.java)
        if (wifiManager == null) {
            emitError(payload, "WifiManager unavailable")
            return
        }

        val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)
        val bluetoothAdapter = bluetoothManager?.adapter
        if (bluetoothAdapter == null) {
            emitError(payload, "Bluetooth unavailable")
            return
        }
        if (!bluetoothAdapter.isEnabled) {
            emitError(payload, "Bluetooth is turned off")
            return
        }

        expectedDeviceId = payload.deviceId
        expectedSessionToken = randomSessionToken()
        _state.value = PairingUiState(
            status = PairingStatus.StartingHotspot,
            deviceId = payload.deviceId,
            wifiMac = payload.wifiMac,
            bleMac = payload.bleMac,
        )

        try {
            wifiManager.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                        if (hotspotGeneration != hotspotGenerationCounter) {
                            runCatching { reservation.close() }
                            return
                        }
                        this@DevicePairingCoordinator.reservation = reservation
                        val config = reservation.softApConfiguration
                        val hotspotSsid = config.ssid.orEmpty()
                        val hotspotPassword = config.passphrase.orEmpty()
                        if (hotspotSsid.isBlank()) {
                            emitError(payload, "Hotspot SSID unavailable")
                            return
                        }

                        _state.value = _state.value.copy(
                            status = PairingStatus.ConnectingBluetooth,
                            hotspotSsid = hotspotSsid,
                            hotspotPassword = hotspotPassword,
                            errorDetail = null,
                        )
                        startDiscoveryListener(payload.deviceId, expectedSessionToken.orEmpty())
                        scope.launch {
                            provisionDeviceOverBle(
                                appContext = appContext,
                                adapter = bluetoothAdapter,
                                payload = payload,
                                hotspotSsid = hotspotSsid,
                                hotspotPassword = hotspotPassword,
                                sessionToken = expectedSessionToken.orEmpty(),
                            )
                        }
                    }

                    override fun onStopped() {
                        if (hotspotGeneration != hotspotGenerationCounter) {
                            if (this@DevicePairingCoordinator.reservation != null &&
                                hotspotGeneration <= hotspotGenerationCounter
                            ) {
                                this@DevicePairingCoordinator.reservation = null
                            }
                            return
                        }
                        stopGatt()
                        stopDiscoveryListener()
                        _state.value = _state.value.copy(
                            status = PairingStatus.Error,
                            errorDetail = "Local-only hotspot stopped",
                        )
                        this@DevicePairingCoordinator.reservation = null
                    }

                    override fun onFailed(reason: Int) {
                        if (hotspotGeneration != hotspotGenerationCounter) {
                            return
                        }
                        stopGatt()
                        stopDiscoveryListener()
                        this@DevicePairingCoordinator.reservation = null
                        emitError(payload, hotspotFailureReason(reason))
                    }
                },
                callbackHandler
            )
        } catch (t: Throwable) {
            emitError(payload, t.message ?: t.javaClass.simpleName)
        }
    }

    fun stop(clearState: Boolean = true) {
        hotspotGenerationCounter += 1
        stopGatt()
        stopDiscoveryListener()
        runCatching { reservation?.close() }
        reservation = null
        expectedDeviceId = null
        expectedSessionToken = null
        if (clearState) {
            _state.value = PairingUiState()
        }
    }

    private suspend fun provisionDeviceOverBle(
        appContext: Context,
        adapter: BluetoothAdapter,
        payload: PairingQrPayload,
        hotspotSsid: String,
        hotspotPassword: String,
        sessionToken: String,
    ) {
        val device = runCatching { adapter.getRemoteDevice(payload.bleMac) }.getOrNull()
        if (device == null) {
            emitError(payload, "Unable to resolve BLE device")
            return
        }

        val chunkSequence = buildProvisioningChunks(payload, hotspotSsid, hotspotPassword, sessionToken)
        var completed = false

        val callback = object : BluetoothGattCallback() {
            private var provisionCharacteristic: BluetoothGattCharacteristic? = null
            private var nextChunkIndex = 0

            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    handleProvisioningFailure(payload, "Bluetooth connect failed ($status)", gatt)
                    return
                }
                if (newState == BluetoothGatt.STATE_CONNECTED) {
                    bluetoothGatt = gatt
                    _state.value = _state.value.copy(
                        status = PairingStatus.ProvisioningDevice,
                        errorDetail = null,
                    )
                    if (!gatt.discoverServices()) {
                        handleProvisioningFailure(payload, "Bluetooth service discovery failed", gatt)
                    }
                    return
                }
                if (!completed && newState == BluetoothGatt.STATE_DISCONNECTED) {
                    handleProvisioningFailure(payload, "Bluetooth disconnected before provisioning completed", gatt)
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    handleProvisioningFailure(payload, "Bluetooth services unavailable ($status)", gatt)
                    return
                }
                provisionCharacteristic = gatt.getService(serviceUuid)?.getCharacteristic(provisionUuid)
                if (provisionCharacteristic == null) {
                    handleProvisioningFailure(payload, "Provisioning characteristic not found", gatt)
                    return
                }
                writeNextChunk(gatt)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (characteristic.uuid != provisionUuid) {
                    return
                }
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    handleProvisioningFailure(payload, "Bluetooth write failed ($status)", gatt)
                    return
                }
                writeNextChunk(gatt)
            }

            private fun writeNextChunk(gatt: BluetoothGatt) {
                val characteristic = provisionCharacteristic ?: run {
                    handleProvisioningFailure(payload, "Provisioning characteristic missing", gatt)
                    return
                }
                if (nextChunkIndex >= chunkSequence.size) {
                    completed = true
                    _state.value = _state.value.copy(
                        status = PairingStatus.WaitingForDevice,
                        errorDetail = null,
                    )
                    stopGatt()
                    return
                }

                val chunk = chunkSequence[nextChunkIndex].toByteArray(Charsets.UTF_8)
                val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeCharacteristic(
                        characteristic,
                        chunk,
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    )
                } else {
                    characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    characteristic.value = chunk
                    @Suppress("DEPRECATION")
                    if (gatt.writeCharacteristic(characteristic)) {
                        BluetoothStatusCodes.SUCCESS
                    } else {
                        BluetoothStatusCodes.ERROR_UNKNOWN
                    }
                }

                if (result != BluetoothStatusCodes.SUCCESS) {
                    handleProvisioningFailure(payload, "Bluetooth write request rejected ($result)", gatt)
                    return
                }
                nextChunkIndex += 1
            }
        }

        val gatt = connectGattCompat(appContext, device, callback)
        if (gatt == null) {
            emitError(payload, "Unable to open Bluetooth GATT")
            return
        }
        bluetoothGatt = gatt
    }

    private fun connectGattCompat(
        context: Context,
        device: BluetoothDevice,
        callback: BluetoothGattCallback,
    ): BluetoothGatt? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        } else {
            @Suppress("DEPRECATION")
            device.connectGatt(context, false, callback)
        }
    }

    private fun buildProvisioningChunks(
        payload: PairingQrPayload,
        hotspotSsid: String,
        hotspotPassword: String,
        sessionToken: String,
    ): List<String> {
        val body = buildString {
            append("device_id=")
            append(urlEncode(payload.deviceId))
            append("&ssid=")
            append(urlEncode(hotspotSsid))
            append("&password=")
            append(urlEncode(hotspotPassword))
            append("&session=")
            append(urlEncode(sessionToken))
        }

        val chunks = mutableListOf("BEGIN:${body.length}")
        body.chunked(BLE_CHUNK_DATA_BYTES).forEach { chunk ->
            chunks += "DATA:$chunk"
        }
        chunks += "END"
        return chunks
    }

    private fun urlEncode(value: String): String {
        return URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
    }

    private fun startDiscoveryListener(deviceId: String, sessionToken: String) {
        stopDiscoveryListener()
        discoveryJob = scope.launch {
            val socket = runCatching {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    soTimeout = SOCKET_TIMEOUT_MS
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
            }.getOrElse { error ->
                _state.value = _state.value.copy(
                    status = PairingStatus.Error,
                    errorDetail = error.message ?: error.javaClass.simpleName,
                )
                return@launch
            }

            discoverySocket = socket
            val buffer = ByteArray(256)

            while (isActive) {
                val packet = DatagramPacket(buffer, buffer.size)
                val received = runCatching {
                    socket.receive(packet)
                    packet
                }.getOrNull() ?: continue

                val body = String(received.data, 0, received.length, Charsets.UTF_8)
                val device = parseDiscoveryPacket(
                    body = body,
                    fallbackIp = received.address.hostAddress.orEmpty(),
                    expectedDeviceId = deviceId,
                    expectedSessionToken = sessionToken,
                ) ?: continue
                discoveryGenerationCounter += 1
                _state.value = _state.value.copy(
                    status = PairingStatus.DeviceReady,
                    discoveredIp = device.ip,
                    discoveredPort = device.port,
                    discoveryGeneration = discoveryGenerationCounter,
                    errorDetail = null,
                )
                stopDiscoveryListener()
                return@launch
            }
        }
    }

    private fun stopDiscoveryListener() {
        discoveryJob?.cancel()
        discoveryJob = null
        runCatching { discoverySocket?.close() }
        discoverySocket = null
    }

    private fun stopGatt() {
        runCatching { bluetoothGatt?.disconnect() }
        runCatching { bluetoothGatt?.close() }
        bluetoothGatt = null
    }

    private fun emitError(payload: PairingQrPayload, detail: String) {
        _state.value = PairingUiState(
            status = PairingStatus.Error,
            deviceId = payload.deviceId,
            wifiMac = payload.wifiMac,
            bleMac = payload.bleMac,
            errorDetail = detail,
        )
    }

    private fun handleProvisioningFailure(
        payload: PairingQrPayload,
        detail: String,
        gatt: BluetoothGatt,
    ) {
        runCatching { gatt.disconnect() }
        runCatching { gatt.close() }
        if (bluetoothGatt === gatt) {
            bluetoothGatt = null
        }
        emitError(payload, detail)
    }

    private fun hotspotFailureReason(reason: Int): String {
        return when (reason) {
            WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED -> "Hotspot disallowed by system"
            WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE -> "Incompatible Wi-Fi mode"
            WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL -> "No hotspot channel available"
            else -> "Hotspot start failed ($reason)"
        }
    }

    private fun parseDiscoveryPacket(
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
            ?: ScreencastProtocol.KCP_DATA_PORT
        return DiscoveredDevice(ip = ip, port = port)
    }

    private fun isValidIpv4(ip: String): Boolean {
        val parts = ip.trim().split(".")
        if (parts.size != 4) {
            return false
        }
        return parts.all { part ->
            val value = part.toIntOrNull() ?: return@all false
            value in 0..255 && (part == "0" || !part.startsWith("0"))
        }
    }

    private fun randomSessionToken(): String {
        val bytes = ByteArray(8)
        Random.Default.nextBytes(bytes)
        return bytes.joinToString(separator = "") { value ->
            String.format(Locale.US, "%02X", value.toInt() and 0xFF)
        }
    }

    private data class DiscoveredDevice(
        val ip: String,
        val port: Int,
    )
}
