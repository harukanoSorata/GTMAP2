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
import android.util.Log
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
    DiscoveringBluetoothService,
    ProvisioningDevice,
    BluetoothHandover,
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
    val phaseDetail: String? = null,
    val deviceStatusText: String? = null,
    val rememberedDevices: List<RememberedPairingDevice> = emptyList(),
)

object DevicePairingCoordinator {
    private const val TAG = "GtPairing"
    private const val DISCOVERY_PORT = 37022
    private const val CONTROL_PORT = 37023
    private const val SOCKET_TIMEOUT_MS = 1000
    private const val DISCOVERY_WAIT_TIMEOUT_MS = 45000L
    private const val BLE_STATUS_READ_TIMEOUT_MS = 8000L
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
    private var expectedDeviceId: String? = null
    private var expectedSessionToken: String? = null

    private val serviceUuid: UUID = UUID.fromString("9d0a0001-7b4f-4ce6-9f7d-1d71b2b1a001")
    private val provisionUuid: UUID = UUID.fromString("9d0a0002-7b4f-4ce6-9f7d-1d71b2b1a001")
    private val statusUuid: UUID = UUID.fromString("9d0a0003-7b4f-4ce6-9f7d-1d71b2b1a001")

    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    fun ensureRememberedDevicesLoaded(context: Context) {
        val remembered = PairingDeviceStore.load(context.applicationContext)
        Log.d(TAG, "Loaded remembered pairing devices: ${remembered.size}")
        _state.value = _state.value.copy(rememberedDevices = remembered)
    }

    fun sendDisplayMode(mode: RemoteDisplayMode): Boolean {
        val snapshot = _state.value
        val targetIp = snapshot.discoveredIp ?: run {
            Log.w(TAG, "sendDisplayMode ignored: no discovered IP, mode=${mode.wireValue}")
            return false
        }
        val deviceId = snapshot.deviceId.takeIf { it.isNotBlank() } ?: run {
            Log.w(TAG, "sendDisplayMode ignored: no device ID, mode=${mode.wireValue}")
            return false
        }
        Log.i(TAG, "sendDisplayMode mode=${mode.wireValue} target=$targetIp:$CONTROL_PORT")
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

        val appContext = context.applicationContext
        val remembered = PairingDeviceStore.load(appContext)
        Log.i(
            TAG,
            "Start provisioning deviceId=${payload.deviceId} wifiMac=${payload.wifiMac} bleMac=${payload.bleMac}"
        )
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
            phaseDetail = "准备创建手机本地热点",
            rememberedDevices = remembered,
        )

        try {
            wifiManager.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                        this@DevicePairingCoordinator.reservation = reservation
                        val config = reservation.softApConfiguration
                        val hotspotSsid = config.ssid.orEmpty()
                        val hotspotPassword = config.passphrase.orEmpty()
                        if (hotspotSsid.isBlank()) {
                            emitError(payload, "Hotspot SSID unavailable")
                            return
                        }

                        Log.i(TAG, "LocalOnlyHotspot started ssid=$hotspotSsid")
                        _state.value = _state.value.copy(
                            status = PairingStatus.ConnectingBluetooth,
                            hotspotSsid = hotspotSsid,
                            hotspotPassword = hotspotPassword,
                            errorDetail = null,
                            phaseDetail = "热点已创建，准备连接设备 BLE",
                            deviceStatusText = null,
                        )
                        startDiscoveryListener(
                            appContext = appContext,
                            adapter = bluetoothAdapter,
                            payload = payload,
                            sessionToken = expectedSessionToken.orEmpty(),
                        )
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
                        stopGatt()
                        stopDiscoveryListener()
                        val current = _state.value
                        Log.w(TAG, "LocalOnlyHotspot stopped while status=${current.status}")
                        if (current.status != PairingStatus.DeviceReady) {
                            _state.value = current.copy(
                                status = PairingStatus.Error,
                                errorDetail = "Local-only hotspot stopped",
                                phaseDetail = "手机本地热点已停止",
                            )
                        }
                        this@DevicePairingCoordinator.reservation = null
                    }

                    override fun onFailed(reason: Int) {
                        stopGatt()
                        stopDiscoveryListener()
                        this@DevicePairingCoordinator.reservation = null
                        Log.w(TAG, "LocalOnlyHotspot failed reason=$reason")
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
        stopGatt()
        stopDiscoveryListener()
        runCatching { reservation?.close() }
        reservation = null
        expectedDeviceId = null
        expectedSessionToken = null
        if (clearState) {
            _state.value = PairingUiState(rememberedDevices = _state.value.rememberedDevices)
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
        Log.i(TAG, "BLE provisioning connect mac=${payload.bleMac} chunks=${chunkSequence.size}")
        var completed = false
        var handoverExpected = false

        val callback = object : BluetoothGattCallback() {
            private var provisionCharacteristic: BluetoothGattCharacteristic? = null
            private var nextChunkIndex = 0

            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                Log.d(TAG, "BLE connection status=$status newState=$newState handoverExpected=$handoverExpected")
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    if (handoverExpected) {
                        markBleHandoverWaiting()
                        closeGatt(gatt)
                        return
                    }
                    handleProvisioningFailure(payload, "Bluetooth connect failed ($status)", gatt)
                    return
                }
                if (newState == BluetoothGatt.STATE_CONNECTED) {
                    bluetoothGatt = gatt
                    Log.i(TAG, "BLE connected; discovering services")
                    _state.value = _state.value.copy(
                        status = PairingStatus.DiscoveringBluetoothService,
                        errorDetail = null,
                        phaseDetail = "BLE 已连接，正在发现配网服务",
                    )
                    if (!gatt.discoverServices()) {
                        handleProvisioningFailure(payload, "Bluetooth service discovery failed", gatt)
                    }
                    return
                }
                if (!completed && newState == BluetoothGatt.STATE_DISCONNECTED) {
                    if (handoverExpected) {
                        markBleHandoverWaiting()
                        closeGatt(gatt)
                        return
                    }
                    handleProvisioningFailure(payload, "Bluetooth disconnected before provisioning completed", gatt)
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                Log.d(TAG, "BLE services discovered status=$status")
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    handleProvisioningFailure(payload, "Bluetooth services unavailable ($status)", gatt)
                    return
                }
                val service = gatt.getService(serviceUuid)
                provisionCharacteristic = service?.getCharacteristic(provisionUuid)
                if (provisionCharacteristic == null) {
                    Log.w(TAG, "Provisioning characteristic not found")
                    handleProvisioningFailure(payload, "Provisioning characteristic not found", gatt)
                    return
                }
                Log.i(TAG, "Provisioning characteristic found; writing chunks")
                _state.value = _state.value.copy(
                    status = PairingStatus.ProvisioningDevice,
                    phaseDetail = "已发现配网服务，正在写入热点信息",
                    errorDetail = null,
                )
                writeNextChunk(gatt)
            }

            @Deprecated("Deprecated in Android 13, kept for older devices")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (characteristic.uuid == statusUuid && status == BluetoothGatt.GATT_SUCCESS) {
                    updateDeviceStatus(characteristic.value)
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                if (characteristic.uuid == statusUuid && status == BluetoothGatt.GATT_SUCCESS) {
                    updateDeviceStatus(value)
                }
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
                    if (handoverExpected || _state.value.status == PairingStatus.DeviceReady) {
                        Log.i(
                            TAG,
                            "Ignoring BLE write status=$status after Wi-Fi handover has started"
                        )
                        markBleHandoverWaiting()
                        closeGatt(gatt)
                        return
                    }
                    Log.w(TAG, "BLE write failed status=$status")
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
                    markBleHandoverWaiting()
                    stopGatt()
                    return
                }

                val chunkText = chunkSequence[nextChunkIndex]
                val chunk = chunkText.toByteArray(Charsets.UTF_8)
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
                    Log.w(TAG, "BLE write request rejected result=$result index=$nextChunkIndex")
                    handleProvisioningFailure(payload, "Bluetooth write request rejected ($result)", gatt)
                    return
                }
                val sentIndex = nextChunkIndex + 1
                nextChunkIndex += 1
                if (chunkText == "END") {
                    handoverExpected = true
                    Log.i(TAG, "BLE provisioning END written; waiting for ESP32 Wi-Fi handover")
                    _state.value = _state.value.copy(
                        status = PairingStatus.BluetoothHandover,
                        phaseDetail = "配网信息已写入，等待 ESP32 关闭 BLE 并拉起 Wi-Fi",
                        errorDetail = null,
                    )
                } else {
                    Log.d(TAG, "BLE provisioning chunk written $sentIndex/${chunkSequence.size}")
                    _state.value = _state.value.copy(
                        status = PairingStatus.ProvisioningDevice,
                        phaseDetail = "正在写入配网数据 $sentIndex/${chunkSequence.size}",
                        errorDetail = null,
                    )
                }
            }
        }

        val gatt = connectGattCompat(appContext, device, callback)
        if (gatt == null) {
            emitError(payload, "Unable to open Bluetooth GATT")
            return
        }
        bluetoothGatt = gatt
    }

    private fun markBleHandoverWaiting() {
        if (_state.value.status == PairingStatus.DeviceReady) {
            Log.d(TAG, "Handover wait ignored because device is already ready")
            return
        }
        Log.i(TAG, "Waiting for ESP32 Wi-Fi discovery packet")
        _state.value = _state.value.copy(
            status = PairingStatus.WaitingForDevice,
            phaseDetail = "ESP32 已接收配网信息，正在连接手机热点并等待发现包",
            errorDetail = null,
        )
    }

    private fun readDeviceStatusAfterHandover(
        appContext: Context,
        adapter: BluetoothAdapter,
        payload: PairingQrPayload,
        fallbackDetail: String,
    ) {
        val device = runCatching { adapter.getRemoteDevice(payload.bleMac) }.getOrNull()
        if (device == null) {
            Log.w(TAG, "Unable to resolve BLE device while reading handover status")
            emitError(payload, fallbackDetail)
            return
        }
        Log.i(TAG, "Discovery timed out; reconnect BLE to read ESP32 status")

        var finished = false
        var statusGatt: BluetoothGatt? = null
        fun finish(detail: String) {
            if (finished) {
                return
            }
            finished = true
            runCatching { statusGatt?.disconnect() }
            runCatching { statusGatt?.close() }
            if (bluetoothGatt === statusGatt) {
                bluetoothGatt = null
            }
            Log.w(TAG, "Handover status read finished: $detail")
            emitError(payload, detail)
        }

        scope.launch {
            delay(BLE_STATUS_READ_TIMEOUT_MS)
            if (!finished) {
                finish(fallbackDetail)
            }
        }

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (finished) {
                    return
                }
                Log.d(TAG, "Status BLE connection status=$status newState=$newState")
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    finish(fallbackDetail)
                    return
                }
                if (newState == BluetoothGatt.STATE_CONNECTED) {
                    statusGatt = gatt
                    bluetoothGatt = gatt
                    _state.value = _state.value.copy(
                        status = PairingStatus.WaitingForDevice,
                        phaseDetail = "已重新连接 BLE，正在读取 ESP32 配网状态",
                    )
                    if (!gatt.discoverServices()) {
                        finish(fallbackDetail)
                    }
                    return
                }
                if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                    finish(fallbackDetail)
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (finished) {
                    return
                }
                Log.d(TAG, "Status BLE services discovered status=$status")
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    finish(fallbackDetail)
                    return
                }
                val characteristic = gatt.getService(serviceUuid)?.getCharacteristic(statusUuid)
                if (characteristic == null) {
                    Log.w(TAG, "Status characteristic not found after handover timeout")
                    finish(fallbackDetail)
                    return
                }
                if (!gatt.readCharacteristic(characteristic)) {
                    finish(fallbackDetail)
                }
            }

            @Deprecated("Deprecated in Android 13, kept for older devices")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (characteristic.uuid == statusUuid && status == BluetoothGatt.GATT_SUCCESS) {
                    finishWithDeviceStatus(payload, characteristic.value, fallbackDetail)
                } else {
                    finish(fallbackDetail)
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                if (characteristic.uuid == statusUuid && status == BluetoothGatt.GATT_SUCCESS) {
                    finishWithDeviceStatus(payload, value, fallbackDetail)
                } else {
                    finish(fallbackDetail)
                }
            }

            private fun finishWithDeviceStatus(
                payload: PairingQrPayload,
                value: ByteArray,
                fallbackDetail: String,
            ) {
                val parsed = updateDeviceStatus(value)
                val deviceDetail = parsed?.toUserFacingText()
                finish(deviceDetail ?: fallbackDetail)
            }
        }

        statusGatt = connectGattCompat(appContext, device, callback)
        if (statusGatt == null) {
            emitError(payload, fallbackDetail)
        } else {
            bluetoothGatt = statusGatt
        }
    }

    private fun updateDeviceStatus(value: ByteArray): DeviceProvisioningStatus? {
        val raw = String(value, Charsets.UTF_8)
        val parsed = parseDeviceStatus(raw) ?: run {
            Log.w(TAG, "Unable to parse ESP32 status: $raw")
            return null
        }
        Log.i(TAG, "ESP32 status state=${parsed.state} error=${parsed.error} detail=${parsed.detail}")
        _state.value = _state.value.copy(
            deviceStatusText = parsed.toUserFacingText(),
            phaseDetail = parsed.toPhaseText(),
        )
        return parsed
    }

    private fun parseDeviceStatus(raw: String): DeviceProvisioningStatus? {
        val values = raw
            .trim()
            .split(';')
            .mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0 || eq > part.lastIndex) {
                    return@mapNotNull null
                }
                part.substring(0, eq) to part.substring(eq + 1)
            }
            .toMap()
        val state = values["state"].orEmpty()
        if (state.isBlank()) {
            return null
        }
        return DeviceProvisioningStatus(
            state = state,
            error = values["error"].orEmpty(),
            session = values["session"].orEmpty(),
            detail = values["detail"].orEmpty(),
        )
    }

    private fun DeviceProvisioningStatus.toPhaseText(): String {
        return when (state) {
            "BLE_ADVERTISING" -> "设备 BLE 正在等待配网"
            "BLE_CONNECTED" -> "设备 BLE 已连接"
            "RECEIVING" -> "设备正在接收配网数据"
            "RECEIVED" -> "设备已收到配网信息"
            "BLE_STOPPING" -> "设备正在关闭 BLE，准备连接 Wi-Fi"
            "LAST_WIFI_ERROR", "WIFI_FAILED" -> "设备 Wi-Fi 连接失败，已回退 BLE"
            else -> detail.ifBlank { "设备状态：$state" }
        }
    }

    private fun DeviceProvisioningStatus.toUserFacingText(): String {
        val readableError = error.takeIf { it.isNotBlank() && it != "NONE" }
        val readableDetail = detail.takeIf { it.isNotBlank() }
        return when {
            state == "LAST_WIFI_ERROR" || state == "WIFI_FAILED" -> buildString {
                append("ESP32 Wi-Fi 连接失败")
                if (readableError != null) {
                    append("：")
                    append(readableError)
                }
                if (readableDetail != null) {
                    append("（")
                    append(readableDetail)
                    append("）")
                }
            }
            readableError != null -> "ESP32 状态 $state：$readableError"
            readableDetail != null -> "ESP32 状态 $state：$readableDetail"
            else -> "ESP32 状态：$state"
        }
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

    private fun startDiscoveryListener(
        appContext: Context,
        adapter: BluetoothAdapter,
        payload: PairingQrPayload,
        sessionToken: String,
    ) {
        stopDiscoveryListener()
        Log.i(TAG, "Start UDP discovery listener port=$DISCOVERY_PORT deviceId=${payload.deviceId}")
        discoveryJob = scope.launch {
            val startedAt = System.currentTimeMillis()
            val socket = runCatching {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    soTimeout = SOCKET_TIMEOUT_MS
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
            }.getOrElse { error ->
                Log.w(TAG, "Discovery listener failed: ${error.message ?: error.javaClass.simpleName}")
                _state.value = _state.value.copy(
                    status = PairingStatus.Error,
                    errorDetail = error.message ?: error.javaClass.simpleName,
                    phaseDetail = "无法监听 ESP32 发现包",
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
                }.getOrNull()
                if (received == null) {
                    if (System.currentTimeMillis() - startedAt >= DISCOVERY_WAIT_TIMEOUT_MS) {
                        Log.w(TAG, "Discovery timed out after ${DISCOVERY_WAIT_TIMEOUT_MS}ms")
                        _state.value = _state.value.copy(
                            phaseDetail = "等待发现包超时，正在回连 BLE 读取设备错误状态",
                        )
                        stopDiscoveryListener()
                        readDeviceStatusAfterHandover(
                            appContext = appContext,
                            adapter = adapter,
                            payload = payload,
                            fallbackDetail = "等待 ESP32 接入热点超时",
                        )
                        return@launch
                    }
                    continue
                }

                val body = String(received.data, 0, received.length, Charsets.UTF_8)
                Log.d(TAG, "Discovery packet from ${received.address.hostAddress}: $body")
                val device = parseDiscoveryPacket(
                    body = body,
                    fallbackIp = received.address.hostAddress.orEmpty(),
                    expectedDeviceId = payload.deviceId,
                    expectedSessionToken = sessionToken,
                ) ?: continue
                discoveryGenerationCounter += 1
                Log.i(TAG, "Discovery accepted ip=${device.ip} port=${device.port}")
                val remembered = PairingDeviceStore.upsert(
                    appContext,
                    RememberedPairingDevice(
                        deviceId = payload.deviceId,
                        wifiMac = payload.wifiMac,
                        bleMac = payload.bleMac,
                        ip = device.ip,
                        port = device.port,
                        lastSeenAtMillis = System.currentTimeMillis(),
                    )
                )
                _state.value = _state.value.copy(
                    status = PairingStatus.DeviceReady,
                    discoveredIp = device.ip,
                    discoveredPort = device.port,
                    discoveryGeneration = discoveryGenerationCounter,
                    errorDetail = null,
                    phaseDetail = "设备已接入热点，配网完成",
                    rememberedDevices = remembered,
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
        val gatt = bluetoothGatt
        bluetoothGatt = null
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
    }

    private fun closeGatt(gatt: BluetoothGatt) {
        runCatching { gatt.disconnect() }
        runCatching { gatt.close() }
        if (bluetoothGatt === gatt) {
            bluetoothGatt = null
        }
    }

    private fun emitError(payload: PairingQrPayload, detail: String) {
        val current = _state.value
        Log.w(TAG, "Provisioning error deviceId=${payload.deviceId}: $detail")
        _state.value = PairingUiState(
            status = PairingStatus.Error,
            deviceId = payload.deviceId,
            wifiMac = payload.wifiMac,
            bleMac = payload.bleMac,
            hotspotSsid = current.hotspotSsid,
            hotspotPassword = current.hotspotPassword,
            errorDetail = detail,
            phaseDetail = current.phaseDetail,
            deviceStatusText = current.deviceStatusText,
            rememberedDevices = current.rememberedDevices,
        )
    }

    private fun handleProvisioningFailure(
        payload: PairingQrPayload,
        detail: String,
        gatt: BluetoothGatt,
    ) {
        if (_state.value.status == PairingStatus.DeviceReady) {
            Log.i(TAG, "Ignoring provisioning failure after DeviceReady: $detail")
            closeGatt(gatt)
            return
        }
        closeGatt(gatt)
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

    private data class DeviceProvisioningStatus(
        val state: String,
        val error: String,
        val session: String,
        val detail: String,
    )
}
