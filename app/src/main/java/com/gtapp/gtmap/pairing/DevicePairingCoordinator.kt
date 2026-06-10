package com.gtapp.gtmap.pairing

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
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import android.util.SparseIntArray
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
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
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
    LinkUnstable,
    AutoReconnecting,
    Error,
}

enum class RemoteDisplayMode(val wireValue: String) {
    Ota("ota"),
}

enum class RemoteThemeMode(val wireValue: String) {
    Day("day"),
    Night("night"),
    Auto("auto"),
}

data class RemoteThemeStatus(
    val theme: RemoteThemeMode = RemoteThemeMode.Day,
    val effectiveNight: Boolean = false,
    val owner: String = "phone",
    val seq: Long = 0L,
    val lastUpdatedAtMillis: Long = 0L,
)

data class RemoteMapZoomStatus(
    val zoomX10: Int = 160,
    val seq: Long = 0L,
    val owner: String = "esp32",
    val lastUpdatedAtMillis: Long = 0L,
)

data class RemoteMapZoomCommand(
    val deltaX10: Int = 0,
    val seq: Long = 0L,
    val source: String = "esp32",
    val lastUpdatedAtMillis: Long = 0L,
)

data class PairingUiState(
    val status: PairingStatus = PairingStatus.Idle,
    val deviceId: String = "",
    val wifiMac: String = "",
    val bleMac: String = "",
    val hotspotSsid: String = "",
    val hotspotPassword: String = "",
    val discoveredIp: String? = null,
    val discoveredPort: Int = ScreencastProtocol.UDP_DATA_PORT,
    val discoveryGeneration: Long = 0L,
    val errorDetail: String? = null,
    val phaseDetail: String? = null,
    val deviceStatusText: String? = null,
    val connectionRetryCount: Int = 0,
    val lastSeenAtMillis: Long = 0L,
    val rememberedDevices: List<RememberedPairingDevice> = emptyList(),
    val remoteThemeStatus: RemoteThemeStatus = RemoteThemeStatus(),
    val remoteMapZoomStatus: RemoteMapZoomStatus = RemoteMapZoomStatus(),
    val remoteMapZoomCommand: RemoteMapZoomCommand = RemoteMapZoomCommand(),
    val deviceFirmwareVersion: String? = null,
    val deviceFirmwareBuild: Int? = null,
    val deviceDisplayMode: String? = null,
    val deviceBrightness: Int? = null,
)

object DevicePairingCoordinator {
    private const val TAG = "GtPairing"
    private const val DISCOVERY_PORT = 37022
    private const val CONTROL_PORT = 37023
    private const val SOCKET_TIMEOUT_MS = 1000
    private const val DISCOVERY_WAIT_TIMEOUT_MS = 7000L
    private const val LINK_UNSTABLE_TIMEOUT_MS = 3500L
    private const val LINK_LOST_TIMEOUT_MS = 7000L
    private const val LAN_PROBE_TIMEOUT_MS = 300
    private const val LAN_PROBE_RESPONSE_BYTES = 512
    private const val LAN_ONLINE_PROBE_INTERVAL_MS = 600L
    private const val LAN_ONLINE_MISSING_UNSTABLE_MS = 3000L
    private const val AUTO_REPROVISION_COOLDOWN_MS = 7000L
    private const val AUTO_REPROVISION_RETRY_DELAY_MS = 7000L
    private const val AUTO_REPROVISION_MAX_ATTEMPTS = 8
    private const val THEME_LOCAL_COMMAND_GUARD_MS = 1200L
    private const val MAP_ZOOM_X10_MIN = 141
    private const val MAP_ZOOM_X10_MAX = 205
    private const val BLE_STATUS_READ_TIMEOUT_MS = 1000L
    private const val BLE_CHUNK_DATA_BYTES = 14
    private const val BLE_SCAN_WINDOW_MS = 6000L
    private const val BLE_SCAN_PAUSE_MS = 1000L
    private const val BLE_PROVISION_COOLDOWN_MS = 2000L
    private const val HOTSPOT_24G_MAX_RETRIES = 3
    private const val HOTSPOT_24G_RETRY_DELAY_MS = 600L
    private const val HOTSPOT_START_MAX_RETRIES = 1
    private const val HOTSPOT_RELEASE_COOLDOWN_API_26_32_MS = 1200L
    private const val HOTSPOT_RELEASE_COOLDOWN_API_33_35_MS = 1800L
    private const val HOTSPOT_RELEASE_COOLDOWN_API_36_PLUS_MS = 2200L
    private const val WIFI_5GHZ_MIN_FREQUENCY_MHZ = 4900

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val callbackHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(PairingUiState())

    @Volatile
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    @Volatile
    private var discoverySocket: DatagramSocket? = null

    @Volatile
    private var controlSocket: DatagramSocket? = null

    @Volatile
    private var bluetoothGatt: BluetoothGatt? = null

    private var discoveryJob: Job? = null
    private var lanProbeJob: Job? = null
    private var bleScanJob: Job? = null
    private var controlListenerJob: Job? = null
    private var discoveryGenerationCounter = 0L
    private var themeSeqCounter = 0L
    private var expectedDeviceId: String? = null
    private var expectedSessionToken: String? = null
    private var suppressHotspotStoppedErrorUntilMillis = 0L
    private var lastAutoReprovisionAtMillis = 0L
    private var autoProvisioningActive = false
    private var autoProvisioningAttempt = 0
    private var autoProvisioningPayload: PairingQrPayload? = null
    private var autoProvisioningContext: Context? = null
    private var autoProvisioningRetryJob: Job? = null
    private var hotspotBandRetryCount = 0
    private var hotspotStartRetryCount = 0
    private var bleProvisionRetryCount = 0
    private var bleProvisioningInFlight = false
    private var lastBleProvisionAttemptAtMillis = 0L
    private var lastHotspotReservationClosedAtMillis = 0L

    @Volatile
    private var activeBleScanCallback: ScanCallback? = null

    @Volatile
    private var activeBleScanAdapter: BluetoothAdapter? = null

    private val serviceUuid: UUID = UUID.fromString("9d0a0001-7b4f-4ce6-9f7d-1d71b2b1a001")
    private val provisionUuid: UUID = UUID.fromString("9d0a0002-7b4f-4ce6-9f7d-1d71b2b1a001")
    private val statusUuid: UUID = UUID.fromString("9d0a0003-7b4f-4ce6-9f7d-1d71b2b1a001")

    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    fun prepareForAppLaunch(context: Context): Boolean {
        val appContext = context.applicationContext
        ensureControlListenerStarted()
        if (reservation != null) {
            Log.i(TAG, "Closing leftover app LocalOnlyHotspot on launch")
            stop(clearState = false)
        }
        val remembered = PairingDeviceStore.load(appContext)
        _state.value = _state.value.copy(rememberedDevices = remembered)
        if (isUserHotspotEnabled(appContext)) {
            Log.w(TAG, "System hotspot is already enabled; LocalOnlyHotspot provisioning is blocked")
            _state.value = _state.value.copy(
                status = PairingStatus.Error,
                errorDetail = "系统热点已开启，请先关闭手机系统热点后再打开 APP 配网",
                phaseDetail = "检测到系统热点占用",
                deviceStatusText = null,
                rememberedDevices = remembered,
            )
            return false
        }
        return true
    }

    fun ensureRememberedDevicesLoaded(context: Context) {
        val remembered = PairingDeviceStore.load(context.applicationContext)
        Log.d(TAG, "Loaded remembered pairing devices: ${remembered.size}")
        _state.value = _state.value.copy(rememberedDevices = remembered)
    }

    fun startRememberedAutoProvisioning(context: Context, reason: String): Boolean {
        val appContext = context.applicationContext
        val remembered = PairingDeviceStore.load(appContext)
        val device = remembered.firstOrNull() ?: run {
            _state.value = _state.value.copy(rememberedDevices = remembered)
            Log.i(TAG, "Remembered auto provisioning skipped: no remembered device")
            return false
        }
        val payload = PairingQrPayload(
            deviceId = device.deviceId,
            wifiMac = device.wifiMac,
            bleMac = device.bleMac,
            version = 2,
        )
        _state.value = _state.value.copy(
            status = PairingStatus.AutoReconnecting,
            deviceId = device.deviceId,
            wifiMac = device.wifiMac,
            bleMac = device.bleMac,
            discoveredIp = device.ip,
            discoveredPort = device.port,
            phaseDetail = reason,
            errorDetail = null,
            connectionRetryCount = currentConnectionRetryCount(),
            rememberedDevices = remembered,
        )
        Log.i(TAG, "Remembered auto provisioning start deviceId=${device.deviceId}: $reason")
        hotspotBandRetryCount = 0
        hotspotStartRetryCount = 0
        bleProvisionRetryCount = 0
        startInternal(appContext, payload, autoRecovery = true, forceNewHotspot = false)
        return true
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
                        val payload = "GTCMD;1;device_id=$deviceId;cmd=mode;mode=${mode.wireValue}"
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

    fun setLocalThemeMode(mode: RemoteThemeMode, effectiveNight: Boolean) {
        themeSeqCounter += 1
        updateThemeStatus(
            RemoteThemeStatus(
                theme = mode,
                effectiveNight = effectiveNight,
                owner = "phone",
                seq = themeSeqCounter,
                lastUpdatedAtMillis = System.currentTimeMillis(),
            )
        )
    }

    fun sendThemeMode(
        mode: RemoteThemeMode,
        effectiveNight: Boolean,
        fallbackTargetIp: String? = null,
    ): Boolean {
        setLocalThemeMode(mode, effectiveNight)
        val snapshot = _state.value
        val targetIp = resolveControlTargetIp(snapshot, fallbackTargetIp) ?: run {
            Log.w(TAG, "sendThemeMode ignored: no discovered IP, theme=${mode.wireValue}")
            return false
        }
        val deviceId = resolveControlDeviceId(snapshot, targetIp) ?: run {
            Log.w(TAG, "sendThemeMode ignored: no device ID, theme=${mode.wireValue}")
            return false
        }
        val seq = _state.value.remoteThemeStatus.seq
        Log.i(TAG, "sendThemeMode theme=${mode.wireValue} target=$targetIp:$CONTROL_PORT seq=$seq")
        scope.launch {
            repeat(3) { attempt ->
                sendControlPayload(
                    targetIp = targetIp,
                    payload = "GTCMD;1;device_id=$deviceId;cmd=theme;theme=${mode.wireValue};src=phone;seq=$seq"
                )
                if (attempt < 2) {
                    delay(80)
                }
            }
        }
        return true
    }

    fun notifyLocalMapZoomChanged(zoom: Float, owner: String, fallbackTargetIp: String? = null): Boolean {
        val zoomX10 = (zoom * 10f).roundToInt().coerceIn(MAP_ZOOM_X10_MIN, MAP_ZOOM_X10_MAX)
        val snapshot = _state.value
        val current = snapshot.remoteMapZoomStatus
        val nextSeq = current.seq + 1L
        _state.value = snapshot.copy(
            remoteMapZoomStatus = RemoteMapZoomStatus(
                zoomX10 = zoomX10,
                seq = nextSeq,
                owner = owner,
                lastUpdatedAtMillis = System.currentTimeMillis(),
            )
        )

        val updated = _state.value
        val targetIp = resolveControlTargetIp(updated, fallbackTargetIp) ?: return false
        val deviceId = resolveControlDeviceId(updated, targetIp) ?: return false
        val theme = updated.remoteThemeStatus
        val effective = if (theme.effectiveNight) "night" else "day"
        val payload =
            "GTSTAT;1;device_id=$deviceId;theme=${theme.theme.wireValue};effective=$effective;owner=${theme.owner};seq=${theme.seq};map_zoom_x10=$zoomX10;map_seq=$nextSeq;map_owner=$owner"
        scope.launch {
            sendControlPayload(targetIp, payload)
        }
        return true
    }

    fun requestRemoteThemeStatus(fallbackTargetIp: String? = null): Boolean {
        val snapshot = _state.value
        val targetIp = resolveControlTargetIp(snapshot, fallbackTargetIp) ?: run {
            Log.w(TAG, "requestRemoteThemeStatus ignored: no discovered IP")
            return false
        }
        val deviceId = resolveControlDeviceId(snapshot, targetIp) ?: run {
            Log.w(TAG, "requestRemoteThemeStatus ignored: no device ID")
            return false
        }
        val seq = snapshot.remoteThemeStatus.seq
        scope.launch {
            sendControlPayload(
                targetIp = targetIp,
                payload = "GTCMD;1;device_id=$deviceId;cmd=status_get;src=phone;seq=$seq"
            )
        }
        return true
    }

    fun probeKnownCastTarget(context: Context, targetIp: String, streamPort: Int): Boolean {
        val ip = targetIp.takeIf(::isValidIpv4) ?: return false
        val snapshot = _state.value
        val remembered = resolveRememberedDevice(snapshot, ip) ?: run {
            Log.d(TAG, "probeKnownCastTarget ignored: no remembered device for ip=$ip")
            return false
        }
        val port = streamPort.takeIf { it in 1..65535 } ?: remembered.port
        val payload = PairingQrPayload(
            deviceId = remembered.deviceId,
            wifiMac = remembered.wifiMac,
            bleMac = remembered.bleMac,
            version = 2,
        )
        scope.launch {
            val address = runCatching { InetAddress.getByName(ip) }.getOrNull() ?: return@launch
            val device = probeLanTarget(
                target = LanProbeTarget(address, port, broadcast = false),
                expectedDeviceId = remembered.deviceId,
            ) ?: return@launch
            markDeviceReadyFromLanProbe(
                appContext = context.applicationContext,
                payload = payload,
                device = device,
                phaseDetail = "投屏目标控制口确认在线",
            )
            requestRemoteThemeStatus(ip)
        }
        return true
    }

    fun start(context: Context, payload: PairingQrPayload) {
        hotspotBandRetryCount = 0
        hotspotStartRetryCount = 0
        bleProvisionRetryCount = 0
        startInternal(context, payload, autoRecovery = false, forceNewHotspot = true)
    }

    private fun sendControlPayload(targetIp: String, payload: String) {
        runCatching {
            DatagramSocket().use { socket ->
                val bytes = payload.toByteArray(Charsets.UTF_8)
                socket.send(
                    DatagramPacket(
                        bytes,
                        bytes.size,
                        InetSocketAddress(targetIp, CONTROL_PORT)
                    )
                )
            }
        }.onFailure { error ->
            Log.w(TAG, "send control failed: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun ensureControlListenerStarted() {
        if (controlListenerJob != null) {
            return
        }
        controlListenerJob = scope.launch {
            val socket = runCatching {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    soTimeout = SOCKET_TIMEOUT_MS
                    bind(InetSocketAddress(CONTROL_PORT))
                }
            }.getOrElse { error ->
                Log.w(TAG, "Control listener failed: ${error.message ?: error.javaClass.simpleName}")
                controlListenerJob = null
                return@launch
            }
            controlSocket = socket
            Log.i(TAG, "Start UDP control listener port=$CONTROL_PORT")
            val buffer = ByteArray(512)
            while (isActive) {
                val packet = DatagramPacket(buffer, buffer.size)
                val received = try {
                    socket.receive(packet)
                    packet
                } catch (error: Throwable) {
                    if (socket.isClosed || !isActive) {
                        break
                    }
                    if (error !is java.net.SocketTimeoutException) {
                        Log.w(TAG, "Control receive failed: ${error.message ?: error.javaClass.simpleName}")
                    }
                    continue
                }
                val body = String(received.data, 0, received.length, Charsets.UTF_8)
                handleControlPacket(body, received.address.hostAddress.orEmpty())
            }
            runCatching { socket.close() }
            controlSocket = null
            controlListenerJob = null
        }
    }

    private fun handleControlPacket(body: String, sourceIp: String) {
        if (body.startsWith("GTSTAT;1;")) {
            handleRemoteThemeStatus(body)
            return
        }
        if (!body.startsWith("GTCMD;1;")) {
            return
        }
        val fields = parseControlFields(body)
        if (!validateControlDevice(fields)) {
            return
        }
        when (fields["cmd"]?.lowercase(Locale.US)) {
            "status_get" -> sendLocalThemeStatus(sourceIp)
            "theme" -> handleRemoteThemeCommand(fields)
            "map_zoom_delta" -> handleRemoteMapZoomDeltaCommand(fields)
        }
    }

    private fun handleRemoteThemeCommand(fields: Map<String, String>) {
        val mode = parseRemoteThemeMode(fields["theme"]) ?: return
        val effectiveNight = when (mode) {
            RemoteThemeMode.Day -> false
            RemoteThemeMode.Night -> true
            RemoteThemeMode.Auto -> _state.value.remoteThemeStatus.effectiveNight
        }
        val seq = fields["seq"]?.toLongOrNull() ?: _state.value.remoteThemeStatus.seq
        updateThemeStatus(
            RemoteThemeStatus(
                theme = mode,
                effectiveNight = effectiveNight,
                owner = fields["src"] ?: "esp32",
                seq = seq,
                lastUpdatedAtMillis = System.currentTimeMillis(),
            )
        )
    }

    private fun handleRemoteMapZoomDeltaCommand(fields: Map<String, String>) {
        val deltaX10 = fields["delta_x10"]?.toIntOrNull()?.coerceIn(-10, 10) ?: return
        if (deltaX10 == 0) {
            return
        }
        val seq = fields["map_cmd_seq"]?.toLongOrNull() ?: (System.currentTimeMillis())
        val source = fields["src"] ?: "esp32"
        val current = _state.value.remoteMapZoomCommand
        if (source == current.source && seq <= current.seq) {
            return
        }
        _state.value = _state.value.copy(
            remoteMapZoomCommand = RemoteMapZoomCommand(
                deltaX10 = deltaX10,
                seq = seq,
                source = source,
                lastUpdatedAtMillis = System.currentTimeMillis(),
            )
        )
    }

    private fun handleRemoteThemeStatus(body: String) {
        val fields = parseControlFields(body)
        if (!validateControlDevice(fields)) {
            return
        }
        updateDeviceFirmwareInfo(fields)
        val mode = parseRemoteThemeMode(fields["theme"]) ?: return
        val effectiveNight = when (fields["effective"]?.lowercase(Locale.US)) {
            "night", "dark" -> true
            "day", "light" -> false
            else -> mode == RemoteThemeMode.Night
        }
        val seq = fields["seq"]?.toLongOrNull() ?: _state.value.remoteThemeStatus.seq
        val now = System.currentTimeMillis()
        updateRemoteMapZoomStatus(fields, now)
        val current = _state.value.remoteThemeStatus
        if (current.owner == "phone" &&
            now - current.lastUpdatedAtMillis < THEME_LOCAL_COMMAND_GUARD_MS &&
            mode != current.theme) {
            Log.i(TAG, "Ignore stale theme status theme=${mode.wireValue} after local ${current.theme.wireValue}")
            return
        }
        updateThemeStatus(
            RemoteThemeStatus(
                theme = mode,
                effectiveNight = effectiveNight,
                owner = fields["owner"] ?: "esp32",
                seq = seq,
                lastUpdatedAtMillis = now,
            )
        )
    }

    private fun sendLocalThemeStatus(targetIp: String) {
        val snapshot = _state.value
        val deviceId = snapshot.deviceId.takeIf { it.isNotBlank() } ?: return
        val status = snapshot.remoteThemeStatus
        val effective = if (status.effectiveNight) "night" else "day"
        val payload =
            "GTSTAT;1;device_id=$deviceId;theme=${status.theme.wireValue};effective=$effective;owner=${status.owner};seq=${status.seq}"
        scope.launch {
            sendControlPayload(targetIp, payload)
        }
    }

    private fun updateThemeStatus(status: RemoteThemeStatus) {
        _state.value = _state.value.copy(remoteThemeStatus = status)
    }

    private fun updateRemoteMapZoomStatus(fields: Map<String, String>, now: Long) {
        val zoomX10 = fields["map_zoom_x10"]
            ?.toIntOrNull()
            ?.coerceIn(MAP_ZOOM_X10_MIN, MAP_ZOOM_X10_MAX)
            ?: return
        val seq = fields["map_seq"]?.toLongOrNull()
        val current = _state.value.remoteMapZoomStatus
        if (seq != null) {
            if (seq <= current.seq) {
                return
            }
        } else if (current.seq > 0L) {
            return
        }

        _state.value = _state.value.copy(
            remoteMapZoomStatus = RemoteMapZoomStatus(
                zoomX10 = zoomX10,
                seq = seq ?: current.seq,
                owner = fields["map_owner"] ?: "esp32",
                lastUpdatedAtMillis = now,
            )
        )
    }

    private fun resolveControlTargetIp(snapshot: PairingUiState, fallbackTargetIp: String?): String? {
        return snapshot.discoveredIp
            ?.takeIf(::isValidIpv4)
            ?: fallbackTargetIp
                ?.trim()
                ?.takeIf(::isValidIpv4)
    }

    private fun resolveControlDeviceId(snapshot: PairingUiState, targetIp: String): String? {
        return snapshot.deviceId.takeIf { it.isNotBlank() }
            ?: resolveRememberedDevice(snapshot, targetIp)?.deviceId
    }

    private fun resolveRememberedDevice(snapshot: PairingUiState, targetIp: String): RememberedPairingDevice? {
        return snapshot.rememberedDevices.firstOrNull { it.ip == targetIp }
            ?: snapshot.rememberedDevices.firstOrNull()
    }

    private fun updateDeviceFirmwareInfo(fields: Map<String, String>) {
        _state.value = _state.value.copy(
            deviceFirmwareVersion = parseDeviceFirmwareVersion(fields),
            deviceFirmwareBuild = parseDeviceFirmwareBuild(fields),
            deviceDisplayMode = fields["mode"]?.trim()?.takeIf { it.isNotBlank() },
            deviceBrightness = fields["brightness"]?.toIntOrNull(),
        )
    }

    private fun parseDeviceFirmwareVersion(fields: Map<String, String>): String? {
        return (fields["fw_version"] ?: fields["version"])
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private fun parseDeviceFirmwareBuild(fields: Map<String, String>): Int? {
        return fields["fw_build"]?.toIntOrNull() ?: fields["build"]?.toIntOrNull()
    }

    private fun parseRemoteThemeMode(value: String?): RemoteThemeMode? {
        return when (value?.lowercase(Locale.US)) {
            "day", "light" -> RemoteThemeMode.Day
            "night", "dark" -> RemoteThemeMode.Night
            "auto", "sensor" -> RemoteThemeMode.Auto
            else -> null
        }
    }

    private fun parseControlFields(body: String): Map<String, String> {
        return body.split(';')
            .drop(2)
            .mapNotNull { field ->
                val index = field.indexOf('=')
                if (index <= 0 || index >= field.lastIndex) {
                    null
                } else {
                    field.substring(0, index) to field.substring(index + 1)
                }
            }
            .toMap()
    }

    private fun validateControlDevice(fields: Map<String, String>): Boolean {
        val expected = _state.value.deviceId.takeIf { it.isNotBlank() } ?: return false
        return fields["device_id"] == expected
    }

    private fun confirmOnlineByLanProbe(
        appContext: Context,
        payload: PairingQrPayload,
    ): DiscoveredDevice? {
        val targets = buildLanProbeTargets(appContext, payload)
        if (targets.isEmpty()) {
            return null
        }
        for (target in targets) {
            val device = probeLanTarget(target, payload.deviceId)
            if (device != null) {
                Log.i(
                    TAG,
                    "LAN probe confirmed device ip=${device.ip} port=${device.port} broadcast=${target.broadcast}"
                )
                return device
            }
        }
        return null
    }

    private fun buildLanProbeTargets(
        appContext: Context,
        payload: PairingQrPayload,
    ): List<LanProbeTarget> {
        val current = _state.value
        val remembered = (current.rememberedDevices + PairingDeviceStore.load(appContext))
            .filter { it.deviceId == payload.deviceId }
            .distinctBy { it.ip }
        val defaultStreamPort = current.discoveredPort
            .takeIf { it in 1..65535 }
            ?: remembered.firstOrNull()?.port
            ?: ScreencastProtocol.UDP_DATA_PORT
        val seedIps = linkedSetOf<String>()
        current.discoveredIp?.takeIf(::isValidIpv4)?.let(seedIps::add)
        remembered.mapNotNull { it.ip.takeIf(::isValidIpv4) }.forEach(seedIps::add)

        val targets = mutableListOf<LanProbeTarget>()
        val seen = linkedSetOf<String>()
        fun addTarget(address: InetAddress, streamPort: Int, broadcast: Boolean) {
            val key = "${address.hostAddress}:${streamPort}:$broadcast"
            if (seen.add(key)) {
                targets += LanProbeTarget(address, streamPort, broadcast)
            }
        }

        seedIps.forEach { ip ->
            val streamPort = remembered.firstOrNull { it.ip == ip }?.port ?: defaultStreamPort
            runCatching { InetAddress.getByName(ip) }
                .getOrNull()
                ?.let { addTarget(it, streamPort, broadcast = false) }
        }

        getLanProbeBroadcastAddresses(seedIps).forEach { address ->
            addTarget(address, defaultStreamPort, broadcast = true)
        }
        return targets
    }

    private fun probeLanTarget(target: LanProbeTarget, expectedDeviceId: String): DiscoveredDevice? {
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
                        CONTROL_PORT,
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
            Log.d(TAG, "LAN probe failed: ${error.message ?: error.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun parseLanProbeResponse(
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

    private fun getLanProbeBroadcastAddresses(seedIps: Set<String>): List<InetAddress> {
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

    private fun subnetBroadcastFromIpv4(ip: String): InetAddress? {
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

    private fun markDeviceReadyFromLanProbe(
        appContext: Context,
        payload: PairingQrPayload,
        device: DiscoveredDevice,
        phaseDetail: String,
    ) {
        val now = System.currentTimeMillis()
        val current = _state.value
        val shouldAdvanceGeneration =
            current.discoveryGeneration <= 0L ||
                current.discoveredIp != device.ip ||
                current.discoveredPort != device.port
        val nextGeneration = if (shouldAdvanceGeneration) {
            discoveryGenerationCounter = maxOf(discoveryGenerationCounter + 1, current.discoveryGeneration + 1)
            discoveryGenerationCounter
        } else {
            current.discoveryGeneration
        }
        clearAutoProvisioning()
        bleProvisionRetryCount = 0
        bleProvisioningInFlight = false
        stopActiveBleScan()
        val shouldStoreRememberedDevice =
            shouldAdvanceGeneration ||
                current.lastSeenAtMillis <= 0L ||
                now - current.lastSeenAtMillis >= 30000L
        val remembered = if (shouldStoreRememberedDevice) {
            PairingDeviceStore.upsert(
                appContext,
                RememberedPairingDevice(
                    deviceId = payload.deviceId,
                    wifiMac = payload.wifiMac,
                    bleMac = payload.bleMac,
                    ip = device.ip,
                    port = device.port,
                    lastSeenAtMillis = now,
                )
            )
        } else {
            current.rememberedDevices
        }
        _state.value = current.copy(
            status = PairingStatus.DeviceReady,
            deviceId = payload.deviceId,
            wifiMac = payload.wifiMac,
            bleMac = payload.bleMac,
            discoveredIp = device.ip,
            discoveredPort = device.port,
            discoveryGeneration = nextGeneration,
            errorDetail = null,
            phaseDetail = phaseDetail,
            deviceStatusText = "局域网状态查询正常",
            connectionRetryCount = 0,
            lastSeenAtMillis = now,
            rememberedDevices = remembered,
            deviceFirmwareVersion = device.firmwareVersion,
            deviceFirmwareBuild = device.firmwareBuild,
            deviceDisplayMode = device.displayMode,
            deviceBrightness = device.brightness,
        )
    }

    private fun startInternal(
        context: Context,
        payload: PairingQrPayload,
        autoRecovery: Boolean,
        forceNewHotspot: Boolean,
    ) {
        val appContext = context.applicationContext
        if (forceNewHotspot) {
            Log.i(TAG, "Force new hotspot for fresh QR provisioning")
            stop(clearState = false)
        } else {
            stopGatt()
            stopConnectionObservers()
        }
        ensureControlListenerStarted()

        if (autoRecovery) {
            autoProvisioningActive = true
            autoProvisioningAttempt += 1
            autoProvisioningPayload = payload
            autoProvisioningContext = appContext
        } else {
            clearAutoProvisioning()
        }
        val remembered = PairingDeviceStore.load(appContext)
        Log.i(
            TAG,
            "Start provisioning deviceId=${payload.deviceId} wifiMac=${payload.wifiMac} bleMac=${payload.bleMac} auto=$autoRecovery attempt=$autoProvisioningAttempt"
        )
        val wifiManager = appContext.getSystemService(WifiManager::class.java)
        if (wifiManager == null) {
            emitError(payload, "手机无线网络服务不可用，无法创建本地热点")
            return
        }
        if (!isLocalOnlyHotspotSupported()) {
            emitError(payload, unsupportedLocalOnlyHotspotText())
            return
        }
        activeWifiHotspotCompatibilityError(appContext)?.let { detail ->
            emitError(payload, detail)
            return
        }
        if (reservation == null && isUserHotspotEnabled(appContext)) {
            emitError(payload, "系统热点已开启，请先关闭手机系统热点")
            return
        }

        val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)
        val bluetoothAdapter = bluetoothManager?.adapter
        if (bluetoothAdapter == null) {
            emitError(payload, "手机蓝牙不可用，无法通过低功耗蓝牙下发配网信息")
            return
        }
        if (!bluetoothAdapter.isEnabled) {
            emitError(payload, "手机蓝牙未开启，请先开启蓝牙后重试")
            return
        }

        val reusableHotspotSsid = _state.value.hotspotSsid
        val reusableHotspotPassword = _state.value.hotspotPassword
        val currentThemeStatus = _state.value.remoteThemeStatus
        val currentMapZoomStatus = _state.value.remoteMapZoomStatus
        val currentMapZoomCommand = _state.value.remoteMapZoomCommand
        expectedDeviceId = payload.deviceId
        expectedSessionToken = randomSessionToken()
        _state.value = PairingUiState(
            status = PairingStatus.StartingHotspot,
            deviceId = payload.deviceId,
            wifiMac = payload.wifiMac,
            bleMac = payload.bleMac,
            phaseDetail = "准备创建手机本地热点",
            connectionRetryCount = currentConnectionRetryCount(),
            rememberedDevices = remembered,
            remoteThemeStatus = currentThemeStatus,
            remoteMapZoomStatus = currentMapZoomStatus,
            remoteMapZoomCommand = currentMapZoomCommand,
        )

        if (!forceNewHotspot &&
            reservation != null &&
            reusableHotspotSsid.isNotBlank()
        ) {
            Log.i(TAG, "Reusing LocalOnlyHotspot ssid=$reusableHotspotSsid for provisioning")
            _state.value = _state.value.copy(
                status = PairingStatus.ConnectingBluetooth,
                hotspotSsid = reusableHotspotSsid,
                hotspotPassword = reusableHotspotPassword,
                phaseDetail = "复用当前 APP 热点，准备连接设备 BLE",
                errorDetail = null,
                deviceStatusText = null,
                connectionRetryCount = currentConnectionRetryCount(),
            )
            startConnectionSupervisor(
                appContext = appContext,
                adapter = bluetoothAdapter,
                payload = payload,
                hotspotSsid = reusableHotspotSsid,
                hotspotPassword = reusableHotspotPassword,
                sessionToken = expectedSessionToken.orEmpty(),
            )
            return
        }

        try {
            lateinit var hotspotCallback: WifiManager.LocalOnlyHotspotCallback
            hotspotCallback = object : WifiManager.LocalOnlyHotspotCallback() {
                    private var ownedReservation: WifiManager.LocalOnlyHotspotReservation? = null

                    override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                        ownedReservation = reservation
                        this@DevicePairingCoordinator.reservation = reservation
                        val config = localOnlyHotspotConfiguration(reservation)
                        val rejectedReason = non24GHzHotspotReason(config)
                        if (rejectedReason != null) {
                            handleNon24GHzHotspot(
                                appContext = appContext,
                                payload = payload,
                                reservation = reservation,
                                reason = rejectedReason,
                                autoRecovery = autoRecovery,
                            )
                            return
                        }
                        hotspotBandRetryCount = 0
                        hotspotStartRetryCount = 0
                        val hotspotSsid = hotspotConfigSsid(config)
                        val hotspotPassword = hotspotConfigPassphrase(config)
                        if (hotspotSsid.isBlank()) {
                            emitError(payload, "手机本地热点已启动，但系统没有返回热点名称")
                            return
                        }

                        Log.i(
                            TAG,
                            "LocalOnlyHotspot started ssid=$hotspotSsid ${describeSoftApConfiguration(config)}"
                        )
                        _state.value = _state.value.copy(
                            status = PairingStatus.ConnectingBluetooth,
                            hotspotSsid = hotspotSsid,
                            hotspotPassword = hotspotPassword,
                            errorDetail = null,
                            phaseDetail = "热点已创建，准备连接设备 BLE",
                            deviceStatusText = null,
                            connectionRetryCount = currentConnectionRetryCount(),
                        )
                        startConnectionSupervisor(
                            appContext = appContext,
                            adapter = bluetoothAdapter,
                            payload = payload,
                            hotspotSsid = hotspotSsid,
                            hotspotPassword = hotspotPassword,
                            sessionToken = expectedSessionToken.orEmpty(),
                        )
                    }

                    override fun onStopped() {
                        val ownsCurrentReservation =
                            this@DevicePairingCoordinator.reservation === ownedReservation
                        if (ownsCurrentReservation) {
                            stopGatt()
                            stopConnectionObservers()
                        }
                        val current = _state.value
                        Log.w(
                            TAG,
                            "LocalOnlyHotspot stopped while status=${current.status} ownsCurrent=$ownsCurrentReservation"
                        )
                        if (System.currentTimeMillis() <= suppressHotspotStoppedErrorUntilMillis) {
                            suppressHotspotStoppedErrorUntilMillis = 0L
                        } else if (ownsCurrentReservation && current.status != PairingStatus.DeviceReady) {
                            _state.value = current.copy(
                                status = PairingStatus.Error,
                                errorDetail = "手机本地热点被系统提前关闭",
                                phaseDetail = "手机本地热点已停止",
                                connectionRetryCount = currentConnectionRetryCount(),
                            )
                        }
                        if (ownsCurrentReservation) {
                            this@DevicePairingCoordinator.reservation = null
                        }
                        ownedReservation = null
                    }

                    override fun onFailed(reason: Int) {
                        stopGatt()
                        stopConnectionObservers()
                        this@DevicePairingCoordinator.reservation = null
                        Log.w(TAG, "LocalOnlyHotspot failed reason=$reason")
                        if (scheduleHotspotStartRetry(
                                payload = payload,
                                wifiManager = wifiManager,
                                callback = hotspotCallback,
                                reason = reason,
                            )
                        ) {
                            return
                        }
                        hotspotStartRetryCount = 0
                        emitError(payload, hotspotFailureReason(reason))
                    }
                }
            requestLocalOnlyHotspotStart(
                payload = payload,
                wifiManager = wifiManager,
                callback = hotspotCallback,
                forcePlainStart = false,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "LocalOnlyHotspot start exception", t)
            emitError(payload, "手机本地热点启动异常，请关闭无线网络/系统热点后重试")
        }
    }

    fun stop(clearState: Boolean = true) {
        stopGatt()
        stopConnectionObservers()
        val currentReservation = reservation
        if (currentReservation != null) {
            suppressHotspotStoppedErrorUntilMillis = System.currentTimeMillis() + 3000L
            lastHotspotReservationClosedAtMillis = System.currentTimeMillis()
        }
        runCatching { currentReservation?.close() }
        reservation = null
        hotspotStartRetryCount = 0
        bleProvisionRetryCount = 0
        bleProvisioningInFlight = false
        expectedDeviceId = null
        expectedSessionToken = null
        if (clearState) {
            _state.value = PairingUiState(
                rememberedDevices = _state.value.rememberedDevices,
                remoteThemeStatus = _state.value.remoteThemeStatus,
                remoteMapZoomStatus = _state.value.remoteMapZoomStatus,
                remoteMapZoomCommand = _state.value.remoteMapZoomCommand,
            )
        }
    }

    private fun clearAutoProvisioning() {
        autoProvisioningActive = false
        autoProvisioningAttempt = 0
        autoProvisioningPayload = null
        autoProvisioningContext = null
        autoProvisioningRetryJob?.cancel()
        autoProvisioningRetryJob = null
    }

    private fun currentConnectionRetryCount(): Int {
        val autoRetryCount = if (autoProvisioningActive) {
            (autoProvisioningAttempt - 1).coerceAtLeast(0)
        } else {
            0
        }
        return maxOf(autoRetryCount, hotspotStartRetryCount, hotspotBandRetryCount, bleProvisionRetryCount)
    }

    private fun scheduleAutoProvisioningRetry(payload: PairingQrPayload, detail: String) {
        if (!autoProvisioningActive || autoProvisioningPayload?.deviceId != payload.deviceId) {
            return
        }
        val appContext = autoProvisioningContext ?: return
        if (autoProvisioningAttempt >= AUTO_REPROVISION_MAX_ATTEMPTS) {
            Log.w(TAG, "Auto provisioning retry exhausted deviceId=${payload.deviceId}")
            clearAutoProvisioning()
            return
        }
        if (autoProvisioningRetryJob?.isActive == true) {
            return
        }
        Log.i(
            TAG,
            "Schedule auto provisioning retry ${autoProvisioningAttempt + 1}/$AUTO_REPROVISION_MAX_ATTEMPTS after $detail"
        )
        _state.value = _state.value.copy(
            connectionRetryCount = maxOf(_state.value.connectionRetryCount, autoProvisioningAttempt),
        )
        autoProvisioningRetryJob = scope.launch {
            delay(AUTO_REPROVISION_RETRY_DELAY_MS)
            if (!autoProvisioningActive || autoProvisioningPayload?.deviceId != payload.deviceId) {
                return@launch
            }
            autoProvisioningRetryJob = null
            hotspotBandRetryCount = 0
            hotspotStartRetryCount = 0
            startInternal(appContext, payload, autoRecovery = true, forceNewHotspot = false)
        }
    }

    private fun startConnectionSupervisor(
        appContext: Context,
        adapter: BluetoothAdapter,
        payload: PairingQrPayload,
        hotspotSsid: String,
        hotspotPassword: String,
        sessionToken: String,
    ) {
        stopConnectionObservers()
        bleProvisioningInFlight = false
        lastBleProvisionAttemptAtMillis = 0L
        _state.value = _state.value.copy(
            status = PairingStatus.WaitingForDevice,
            phaseDetail = "正在检测局域网设备，并扫描仪表蓝牙",
            errorDetail = null,
            deviceStatusText = "局域网在线优先，GTDISC 心跳作为辅助",
            connectionRetryCount = currentConnectionRetryCount(),
        )
        startDiscoveryListener(
            appContext = appContext,
            adapter = adapter,
            payload = payload,
            sessionToken = sessionToken,
        )
        startLanOnlineProbeLoop(
            appContext = appContext,
            payload = payload,
        )
        startTargetBleScanLoop(
            appContext = appContext,
            adapter = adapter,
            payload = payload,
            hotspotSsid = hotspotSsid,
            hotspotPassword = hotspotPassword,
            sessionToken = sessionToken,
        )
    }

    private fun startLanOnlineProbeLoop(
        appContext: Context,
        payload: PairingQrPayload,
    ) {
        lanProbeJob?.cancel()
        lanProbeJob = scope.launch {
            while (isActive && expectedDeviceId == payload.deviceId) {
                val probedDevice = confirmOnlineByLanProbe(appContext, payload)
                val now = System.currentTimeMillis()
                if (probedDevice != null) {
                    markDeviceReadyFromLanProbe(
                        appContext = appContext,
                        payload = payload,
                        device = probedDevice,
                        phaseDetail = "局域网探测确认设备在线",
                    )
                } else {
                    val current = _state.value
                    if (current.status == PairingStatus.DeviceReady &&
                        current.lastSeenAtMillis > 0L &&
                        now - current.lastSeenAtMillis >= LAN_ONLINE_MISSING_UNSTABLE_MS
                    ) {
                        _state.value = current.copy(
                            status = PairingStatus.LinkUnstable,
                            phaseDetail = "局域网探测暂未响应，继续检测设备在线",
                            deviceStatusText = "未收到局域网状态响应",
                            connectionRetryCount = currentConnectionRetryCount(),
                        )
                    }
                }
                delay(LAN_ONLINE_PROBE_INTERVAL_MS)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startTargetBleScanLoop(
        appContext: Context,
        adapter: BluetoothAdapter,
        payload: PairingQrPayload,
        hotspotSsid: String,
        hotspotPassword: String,
        sessionToken: String,
    ) {
        stopTargetBleScanLoop()
        bleScanJob = scope.launch {
            while (isActive && expectedDeviceId == payload.deviceId) {
                if (_state.value.status == PairingStatus.DeviceReady) {
                    stopActiveBleScan()
                    delay(BLE_SCAN_PAUSE_MS)
                    continue
                }
                if (bleProvisioningInFlight) {
                    delay(300L)
                    continue
                }

                val scanner = runCatching { adapter.bluetoothLeScanner }.getOrNull()
                if (scanner == null) {
                    _state.value = _state.value.copy(
                        phaseDetail = "蓝牙扫描暂不可用，继续检测局域网设备",
                        connectionRetryCount = currentConnectionRetryCount(),
                    )
                    delay(BLE_SCAN_PAUSE_MS)
                    continue
                }

                val scanCallback = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult) {
                        handleTargetBleScanResult(
                            appContext = appContext,
                            adapter = adapter,
                            payload = payload,
                            hotspotSsid = hotspotSsid,
                            hotspotPassword = hotspotPassword,
                            sessionToken = sessionToken,
                            result = result,
                        )
                    }

                    override fun onBatchScanResults(results: MutableList<ScanResult>) {
                        results.forEach { result ->
                            handleTargetBleScanResult(
                                appContext = appContext,
                                adapter = adapter,
                                payload = payload,
                                hotspotSsid = hotspotSsid,
                                hotspotPassword = hotspotPassword,
                                sessionToken = sessionToken,
                                result = result,
                            )
                        }
                    }

                    override fun onScanFailed(errorCode: Int) {
                        Log.w(TAG, "BLE scan failed errorCode=$errorCode")
                        activeBleScanCallback = null
                        activeBleScanAdapter = null
                        _state.value = _state.value.copy(
                            phaseDetail = "蓝牙扫描失败（$errorCode），继续检测局域网设备",
                            connectionRetryCount = currentConnectionRetryCount(),
                        )
                    }
                }

                activeBleScanAdapter = adapter
                activeBleScanCallback = scanCallback
                val started = runCatching {
                    scanner.startScan(
                        buildTargetBleScanFilters(payload),
                        buildTargetBleScanSettings(),
                        scanCallback,
                    )
                }.onFailure { error ->
                    Log.w(TAG, "BLE scan start failed", error)
                    activeBleScanCallback = null
                    activeBleScanAdapter = null
                    _state.value = _state.value.copy(
                        phaseDetail = "蓝牙扫描启动失败，继续检测局域网设备",
                        connectionRetryCount = currentConnectionRetryCount(),
                    )
                }.isSuccess

                if (started) {
                    _state.value = _state.value.copy(
                        phaseDetail = "正在检测局域网设备，并扫描仪表蓝牙",
                        connectionRetryCount = currentConnectionRetryCount(),
                    )
                    delay(BLE_SCAN_WINDOW_MS)
                    stopActiveBleScan()
                }
                delay(BLE_SCAN_PAUSE_MS)
            }
            stopActiveBleScan()
        }
    }

    private fun handleTargetBleScanResult(
        appContext: Context,
        adapter: BluetoothAdapter,
        payload: PairingQrPayload,
        hotspotSsid: String,
        hotspotPassword: String,
        sessionToken: String,
        result: ScanResult,
    ) {
        if (!isTargetBleScanResult(payload, result) ||
            _state.value.status == PairingStatus.DeviceReady ||
            bleProvisioningInFlight
        ) {
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastBleProvisionAttemptAtMillis < BLE_PROVISION_COOLDOWN_MS) {
            return
        }
        lastBleProvisionAttemptAtMillis = now
        bleProvisioningInFlight = true
        stopActiveBleScan()
        val address = runCatching { result.device.address }.getOrNull().orEmpty()
        Log.i(TAG, "Target BLE scan hit address=$address; start provisioning")
        _state.value = _state.value.copy(
            status = PairingStatus.ConnectingBluetooth,
            phaseDetail = "已发现仪表蓝牙，正在连接并发送热点信息",
            errorDetail = null,
            deviceStatusText = "BLE 广播已发现",
            connectionRetryCount = currentConnectionRetryCount(),
        )
        scope.launch {
            provisionDeviceOverBle(
                appContext = appContext,
                adapter = adapter,
                payload = payload,
                hotspotSsid = hotspotSsid,
                hotspotPassword = hotspotPassword,
                sessionToken = sessionToken,
                scannedDevice = result.device,
            )
        }
    }

    private fun isTargetBleScanResult(payload: PairingQrPayload, result: ScanResult): Boolean {
        val expectedAddress = payload.bleMac.takeIf { BluetoothAdapter.checkBluetoothAddress(it) }
        val actualAddress = runCatching { result.device.address }.getOrNull()
        if (expectedAddress != null) {
            return actualAddress.equals(expectedAddress, ignoreCase = true)
        }
        return result.scanRecord?.serviceUuids?.any { it.uuid == serviceUuid } == true
    }

    private fun buildTargetBleScanFilters(payload: PairingQrPayload): List<ScanFilter> {
        val expectedAddress = payload.bleMac.takeIf { BluetoothAdapter.checkBluetoothAddress(it) }
        return if (expectedAddress != null) {
            listOf(ScanFilter.Builder().setDeviceAddress(expectedAddress).build())
        } else {
            listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(serviceUuid)).build())
        }
    }

    private fun buildTargetBleScanSettings(): ScanSettings {
        return ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0L)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun stopActiveBleScan() {
        val callback = activeBleScanCallback ?: return
        val adapter = activeBleScanAdapter
        activeBleScanCallback = null
        activeBleScanAdapter = null
        runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) }
    }

    private fun stopTargetBleScanLoop() {
        bleScanJob?.cancel()
        bleScanJob = null
        stopActiveBleScan()
    }

    private fun stopConnectionObservers() {
        stopDiscoveryListener()
        lanProbeJob?.cancel()
        lanProbeJob = null
        stopTargetBleScanLoop()
    }

    private suspend fun provisionDeviceOverBle(
        appContext: Context,
        adapter: BluetoothAdapter,
        payload: PairingQrPayload,
        hotspotSsid: String,
        hotspotPassword: String,
        sessionToken: String,
        scannedDevice: BluetoothDevice? = null,
    ) {
        val device = scannedDevice ?: runCatching { adapter.getRemoteDevice(payload.bleMac) }.getOrNull()
        if (device == null) {
            markBleProvisioningAttemptFailed(payload, "无法识别仪表蓝牙地址，请重新扫描仪表二维码")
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
                    handleProvisioningFailure(payload, "蓝牙连接仪表失败（状态码 $status）", gatt)
                    return
                }
                if (newState == BluetoothGatt.STATE_CONNECTED) {
                    bluetoothGatt = gatt
                    Log.i(TAG, "BLE connected; discovering services")
                    _state.value = _state.value.copy(
                        status = PairingStatus.DiscoveringBluetoothService,
                        errorDetail = null,
                        phaseDetail = "BLE 已连接，正在发现配网服务",
                        connectionRetryCount = currentConnectionRetryCount(),
                    )
                    if (!gatt.discoverServices()) {
                        handleProvisioningFailure(payload, "蓝牙服务发现启动失败", gatt)
                    }
                    return
                }
                if (!completed && newState == BluetoothGatt.STATE_DISCONNECTED) {
                    if (handoverExpected) {
                        markBleHandoverWaiting()
                        closeGatt(gatt)
                        return
                    }
                    handleProvisioningFailure(payload, "蓝牙在配网完成前断开", gatt)
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                Log.d(TAG, "BLE services discovered status=$status")
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    handleProvisioningFailure(payload, "仪表蓝牙服务不可用（状态码 $status）", gatt)
                    return
                }
                val service = gatt.getService(serviceUuid)
                provisionCharacteristic = service?.getCharacteristic(provisionUuid)
                if (provisionCharacteristic == null) {
                    Log.w(TAG, "Provisioning characteristic not found")
                    handleProvisioningFailure(payload, "未找到仪表配网通道", gatt)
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
                    handleProvisioningFailure(payload, "蓝牙写入配网数据失败（状态码 $status）", gatt)
                    return
                }
                writeNextChunk(gatt)
            }

            private fun writeNextChunk(gatt: BluetoothGatt) {
                val characteristic = provisionCharacteristic ?: run {
                    handleProvisioningFailure(payload, "仪表配网通道已丢失", gatt)
                    return
                }
                if (nextChunkIndex >= chunkSequence.size) {
                    completed = true
                    bleProvisioningInFlight = false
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
                    handleProvisioningFailure(payload, "手机系统拒绝发送蓝牙配网数据（状态码 $result）", gatt)
                    return
                }
                val sentIndex = nextChunkIndex + 1
                nextChunkIndex += 1
                if (chunkText == "END") {
                    handoverExpected = true
                    Log.i(TAG, "BLE provisioning END written; waiting for ESP32 Wi-Fi handover")
                    _state.value = _state.value.copy(
                        status = PairingStatus.BluetoothHandover,
                        phaseDetail = "配网信息已写入，等待 ESP32 关闭蓝牙并连接无线网络",
                        errorDetail = null,
                        connectionRetryCount = currentConnectionRetryCount(),
                    )
                } else {
                    Log.d(TAG, "BLE provisioning chunk written $sentIndex/${chunkSequence.size}")
                    _state.value = _state.value.copy(
                        status = PairingStatus.ProvisioningDevice,
                        phaseDetail = "正在写入配网数据 $sentIndex/${chunkSequence.size}",
                        errorDetail = null,
                        connectionRetryCount = currentConnectionRetryCount(),
                    )
                }
            }
        }

        val gatt = connectGattCompat(appContext, device, callback)
        if (gatt == null) {
            emitError(payload, "无法打开蓝牙连接通道")
            return
        }
        bluetoothGatt = gatt
    }

    private fun markBleHandoverWaiting() {
        bleProvisioningInFlight = false
        if (_state.value.status == PairingStatus.DeviceReady) {
            Log.d(TAG, "Handover wait ignored because device is already ready")
            return
        }
        Log.i(TAG, "Waiting for ESP32 Wi-Fi discovery packet")
        _state.value = _state.value.copy(
            status = PairingStatus.WaitingForDevice,
            phaseDetail = "ESP32 已接收配网信息，正在连接手机热点并等待发现包",
            errorDetail = null,
            connectionRetryCount = currentConnectionRetryCount(),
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
                val deviceDetail = parsed?.toHandoverFailureText(fallbackDetail)
                if (parsed?.isBleFallbackAfterHandover() == true) {
                    _state.value = _state.value.copy(
                        phaseDetail = "ESP32 已回到蓝牙，但没有发出无线网络发现包",
                        deviceStatusText = "ESP32 已回到蓝牙，无线网络未接入",
                        connectionRetryCount = currentConnectionRetryCount(),
                    )
                }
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
            "BLE_STOPPING" -> "设备正在关闭蓝牙，准备连接无线网络"
            "LAST_WIFI_ERROR", "WIFI_FAILED" -> "设备无线网络连接失败，已回退蓝牙"
            else -> detail.ifBlank { "设备状态：$state" }
        }
    }

    private fun DeviceProvisioningStatus.toUserFacingText(): String {
        val readableError = error.takeIf { it.isNotBlank() && it != "NONE" }
        val readableDetail = detail.takeIf { it.isNotBlank() }
        return when {
            state == "LAST_WIFI_ERROR" || state == "WIFI_FAILED" -> buildString {
                append("ESP32 无线网络连接失败")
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

    private fun DeviceProvisioningStatus.toHandoverFailureText(fallbackDetail: String): String {
        if (!isBleFallbackAfterHandover()) {
            return toUserFacingText()
        }
        return "$fallbackDetail；ESP32 已回到蓝牙，但无线网络没有接入手机热点。请确认手机热点为 2.4GHz，必要时先关闭手机无线网络后重试"
    }

    private fun DeviceProvisioningStatus.isBleFallbackAfterHandover(): Boolean {
        return state == "BLE_CONNECTED" || state == "BLE_ADVERTISING"
    }

    private fun requestLocalOnlyHotspotStart(
        payload: PairingQrPayload,
        wifiManager: WifiManager,
        callback: WifiManager.LocalOnlyHotspotCallback,
        forcePlainStart: Boolean,
    ) {
        if (!isLocalOnlyHotspotSupported()) {
            emitError(payload, unsupportedLocalOnlyHotspotText())
            return
        }
        val sessionToken = expectedSessionToken
        val delayMs = remainingHotspotReleaseDelayMs()
        val startRequest = fun() {
            if (expectedDeviceId != payload.deviceId || expectedSessionToken != sessionToken) {
                Log.i(TAG, "Skip stale LocalOnlyHotspot start request for deviceId=${payload.deviceId}")
                return
            }
            runCatching {
                startLocalOnlyHotspotCompat(
                    wifiManager = wifiManager,
                    callback = callback,
                    forcePlainStart = forcePlainStart,
                )
            }.onFailure { error ->
                Log.w(TAG, "LocalOnlyHotspot start exception strategy=${hotspotStrategyName(forcePlainStart)}", error)
                hotspotStartRetryCount = 0
                emitError(payload, "手机本地热点启动异常，请关闭无线网络/系统热点后重试")
            }
        }

        if (delayMs > 0L) {
            Log.i(TAG, "Delay LocalOnlyHotspot start ${delayMs}ms for ${hotspotStrategyName(forcePlainStart)}")
            _state.value = _state.value.copy(
                phaseDetail = "等待系统释放热点资源，准备创建手机本地热点",
            )
            callbackHandler.postDelayed({ startRequest() }, delayMs)
        } else {
            startRequest()
        }
    }

    private fun scheduleHotspotStartRetry(
        payload: PairingQrPayload,
        wifiManager: WifiManager,
        callback: WifiManager.LocalOnlyHotspotCallback,
        reason: Int,
    ): Boolean {
        if (!isRetryableHotspotStartFailure(reason)) {
            return false
        }
        val nextRetry = hotspotStartRetryCount + 1
        if (nextRetry > HOTSPOT_START_MAX_RETRIES) {
            return false
        }
        hotspotStartRetryCount = nextRetry
        val forcePlainStart = Build.VERSION.SDK_INT >= 36
        val delayMs = hotspotReleaseCooldownMillis()
        _state.value = _state.value.copy(
            status = PairingStatus.StartingHotspot,
            hotspotSsid = "",
            hotspotPassword = "",
            errorDetail = null,
            phaseDetail = "手机本地热点启动失败，等待系统释放后重试 ($nextRetry/$HOTSPOT_START_MAX_RETRIES)",
            deviceStatusText = null,
            connectionRetryCount = currentConnectionRetryCount(),
        )
        Log.w(
            TAG,
            "Retry LocalOnlyHotspot start reason=$reason retry=$nextRetry/$HOTSPOT_START_MAX_RETRIES delay=${delayMs}ms strategy=${hotspotStrategyName(forcePlainStart)}"
        )
        val sessionToken = expectedSessionToken
        callbackHandler.postDelayed(
            {
                if (expectedDeviceId == payload.deviceId && expectedSessionToken == sessionToken) {
                    requestLocalOnlyHotspotStart(
                        payload = payload,
                        wifiManager = wifiManager,
                        callback = callback,
                        forcePlainStart = forcePlainStart,
                    )
                }
            },
            delayMs,
        )
        return true
    }

    @SuppressLint("NewApi")
    private fun startLocalOnlyHotspotCompat(
        wifiManager: WifiManager,
        callback: WifiManager.LocalOnlyHotspotCallback,
        forcePlainStart: Boolean,
    ) {
        if (Build.VERSION.SDK_INT >= 36 && !forcePlainStart) {
            val channels = SparseIntArray().apply {
                put(SoftApConfiguration.BAND_2GHZ, 0)
            }
            val config = SoftApConfiguration.Builder()
                .setChannels(channels)
                .build()
            runCatching {
                wifiManager.startLocalOnlyHotspotWithConfiguration(
                    config,
                    { command -> callbackHandler.post(command) },
                    callback,
                )
            }.onSuccess {
                Log.i(TAG, "LocalOnlyHotspot requested with 2.4GHz channel preference")
                return
            }.onFailure { error ->
                Log.w(TAG, "2.4GHz LocalOnlyHotspot request failed, falling back: ${error.message}")
            }
        }
        Log.i(TAG, "LocalOnlyHotspot requested with standard API strategy=${hotspotStrategyName(forcePlainStart)}")
        wifiManager.startLocalOnlyHotspot(callback, callbackHandler)
    }

    private fun isLocalOnlyHotspotSupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
    }

    private fun unsupportedLocalOnlyHotspotText(): String {
        return "当前手机系统版本过低，APP 本地热点配网需要 Android 8.0 或更高版本"
    }

    private fun hotspotReleaseCooldownMillis(): Long {
        return when {
            Build.VERSION.SDK_INT >= 36 -> HOTSPOT_RELEASE_COOLDOWN_API_36_PLUS_MS
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> HOTSPOT_RELEASE_COOLDOWN_API_33_35_MS
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> HOTSPOT_RELEASE_COOLDOWN_API_26_32_MS
            else -> 0L
        }
    }

    private fun remainingHotspotReleaseDelayMs(): Long {
        if (lastHotspotReservationClosedAtMillis <= 0L) {
            return 0L
        }
        val elapsedMs = System.currentTimeMillis() - lastHotspotReservationClosedAtMillis
        val cooldownMs = hotspotReleaseCooldownMillis()
        return (cooldownMs - elapsedMs).coerceAtLeast(0L)
    }

    private fun hotspotStrategyName(forcePlainStart: Boolean): String {
        return when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.O -> "unsupported_api_${Build.VERSION.SDK_INT}"
            Build.VERSION.SDK_INT >= 36 && !forcePlainStart -> "api36_configured_24g"
            Build.VERSION.SDK_INT >= 36 -> "api36_standard_fallback"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> "api33_35_standard"
            else -> "api26_32_standard"
        }
    }

    private fun isRetryableHotspotStartFailure(reason: Int): Boolean {
        return when (reason) {
            WifiManager.LocalOnlyHotspotCallback.ERROR_GENERIC,
            WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE,
            WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL -> true
            else -> false
        }
    }

    @SuppressLint("NewApi")
    private fun localOnlyHotspotConfiguration(
        reservation: WifiManager.LocalOnlyHotspotReservation,
    ): Any? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return reservation.softApConfiguration
        }
        @Suppress("DEPRECATION")
        return reflectNoArg(reservation, "getWifiConfiguration")
    }

    private fun hotspotConfigSsid(config: Any?): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && config is SoftApConfiguration) {
            return config.ssid.orEmpty()
        }
        @Suppress("DEPRECATION")
        if (config is WifiConfiguration) {
            return unquoteWifiValue(config.SSID)
        }
        return reflectNoArg(config ?: return "", "getSsid")?.toString().orEmpty()
    }

    private fun hotspotConfigPassphrase(config: Any?): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && config is SoftApConfiguration) {
            return config.passphrase.orEmpty()
        }
        @Suppress("DEPRECATION")
        if (config is WifiConfiguration) {
            return unquoteWifiValue(config.preSharedKey)
        }
        return reflectNoArg(config ?: return "", "getPassphrase")?.toString().orEmpty()
    }

    private fun unquoteWifiValue(value: String?): String {
        return value?.trim()?.trim('"').orEmpty()
    }

    private fun handleNon24GHzHotspot(
        appContext: Context,
        payload: PairingQrPayload,
        reservation: WifiManager.LocalOnlyHotspotReservation,
        reason: String,
        autoRecovery: Boolean,
    ) {
        Log.w(TAG, "Rejecting non-2.4GHz LocalOnlyHotspot: $reason")
        stopGatt()
        stopConnectionObservers()
        suppressHotspotStoppedErrorUntilMillis = System.currentTimeMillis() + 3000L
        lastHotspotReservationClosedAtMillis = System.currentTimeMillis()
        runCatching { reservation.close() }
        if (this@DevicePairingCoordinator.reservation === reservation) {
            this@DevicePairingCoordinator.reservation = null
        }

        val nextRetry = hotspotBandRetryCount + 1
        if (nextRetry <= HOTSPOT_24G_MAX_RETRIES) {
            hotspotBandRetryCount = nextRetry
            val retrySessionToken = expectedSessionToken
            _state.value = _state.value.copy(
                status = PairingStatus.StartingHotspot,
                hotspotSsid = "",
                hotspotPassword = "",
                errorDetail = null,
                phaseDetail = "手机创建了非 2.4GHz 热点，正在重建热点 ($nextRetry/$HOTSPOT_24G_MAX_RETRIES)",
                deviceStatusText = null,
                connectionRetryCount = currentConnectionRetryCount(),
            )
            callbackHandler.postDelayed(
                {
                    if (expectedDeviceId == payload.deviceId &&
                        expectedSessionToken == retrySessionToken
                    ) {
                        startInternal(
                            context = appContext,
                            payload = payload,
                            autoRecovery = autoRecovery,
                            forceNewHotspot = false,
                        )
                    }
                },
                maxOf(HOTSPOT_24G_RETRY_DELAY_MS, hotspotReleaseCooldownMillis()),
            )
            return
        }

        hotspotBandRetryCount = 0
        emitError(
            payload,
            "手机创建了 5GHz/非 2.4GHz 本地热点，ESP32 只支持 2.4GHz。请关闭手机无线网络/系统热点后重试，或在系统热点设置中固定 2.4GHz",
        )
    }

    private fun non24GHzHotspotReason(config: Any?): String? {
        if (config == null) {
            Log.w(TAG, "LocalOnlyHotspot config unavailable; continuing without 2.4GHz verification")
            return null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && config is SoftApConfiguration) {
            val channels = reflectNoArg(config, "getChannels")
            if (channels is SparseIntArray && channels.size() > 0) {
                var has24GHzBand = false
                for (index in 0 until channels.size()) {
                    if (bandIncludes24GHz(channels.keyAt(index))) {
                        has24GHzBand = true
                        break
                    }
                }
                if (!has24GHzBand) {
                    return "channels=${describeChannels(channels)}"
                }
                return null
            }

            val channel = reflectNoArg(config, "getChannel") as? Int
            if (channel != null && channel > 14) {
                return "channel=$channel"
            }

            val bands = reflectNoArg(config, "getBands")
            if (bands is IntArray && bands.isNotEmpty()) {
                if (bands.none { bandIncludes24GHz(it) }) {
                    return "bands=${bands.joinToString(prefix = "[", postfix = "]")}"
                }
                return null
            }

            val band = reflectNoArg(config, "getBand") as? Int
            if (band != null) {
                if (!bandIncludes24GHz(band)) {
                    return "band=$band"
                }
                return null
            }
        }

        @Suppress("DEPRECATION")
        if (config is WifiConfiguration) {
            val channel = reflectIntField(config, "apChannel")
            if (channel != null && channel > 14) {
                return "legacyChannel=$channel"
            }
            val band = reflectIntField(config, "apBand")
            if (band == 1) {
                return "legacyBand=$band"
            }
        }

        Log.w(TAG, "LocalOnlyHotspot band unknown; continuing without 2.4GHz verification")
        return null
    }

    private fun bandIncludes24GHz(band: Int): Boolean {
        return (band and SoftApConfiguration.BAND_2GHZ) != 0
    }

    @Suppress("DEPRECATION")
    private fun activeWifiHotspotCompatibilityError(context: Context): String? {
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
            ?: return null
        val activeNetwork = connectivityManager.activeNetwork ?: return null
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return null
        if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return null
        }

        val frequency = currentWifiFrequencyMhz(context, capabilities)
        if (frequency >= WIFI_5GHZ_MIN_FREQUENCY_MHZ) {
            return "当前手机正连接 ${frequency}MHz 的 5GHz 无线网络，部分机型会把本地热点强制切到 5GHz，ESP32 无法扫描。请先关闭手机无线网络后再配网"
        }
        if (frequency <= 0 && isXiaomiLikeDevice()) {
            return "当前小米/红米手机正在连接无线网络，系统可能把本地热点切到 5GHz。请先关闭手机无线网络后再配网"
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun currentWifiFrequencyMhz(
        context: Context,
        capabilities: NetworkCapabilities,
    ): Int {
        val fromTransportInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (capabilities.transportInfo as? WifiInfo)?.frequency ?: 0
        } else {
            0
        }
        if (fromTransportInfo > 0) {
            return fromTransportInfo
        }
        val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)
            ?: return 0
        return runCatching { wifiManager.connectionInfo?.frequency ?: 0 }.getOrDefault(0)
    }

    private fun isXiaomiLikeDevice(): Boolean {
        val vendor = "${Build.MANUFACTURER} ${Build.BRAND} ${Build.MODEL}".lowercase(Locale.US)
        return "xiaomi" in vendor || "redmi" in vendor || "poco" in vendor
    }

    private fun describeSoftApConfiguration(config: Any?): String {
        if (config == null) {
            return "config=unavailable"
        }
        val parts = listOfNotNull(
            reflectNoArg(config, "getSecurityType")?.let { "security=$it" },
            reflectNoArg(config, "getBand")?.let { "band=$it" },
            reflectNoArg(config, "getChannel")?.let { "channel=$it" },
            reflectNoArg(config, "getChannels")?.let { "channels=${describeChannels(it)}" },
        )
        return if (parts.isEmpty()) {
            "config=limited"
        } else {
            parts.joinToString(prefix = "config[", separator = " ", postfix = "]")
        }
    }

    private fun reflectNoArg(target: Any, methodName: String): Any? {
        return runCatching {
            target.javaClass.methods
                .firstOrNull { it.name == methodName && it.parameterTypes.isEmpty() }
                ?.invoke(target)
        }.getOrNull()
    }

    private fun reflectIntField(target: Any, fieldName: String): Int? {
        return runCatching {
            val field = target.javaClass.fields.firstOrNull { it.name == fieldName }
                ?: target.javaClass.declaredFields.firstOrNull { it.name == fieldName }
                ?: return@runCatching null
            field.isAccessible = true
            field.get(target) as? Int
        }.getOrNull()
    }

    private fun describeChannels(value: Any): String {
        if (value is SparseIntArray) {
            return buildString {
                append("{")
                for (index in 0 until value.size()) {
                    if (index > 0) {
                        append(",")
                    }
                    append(value.keyAt(index))
                    append("=")
                    append(value.valueAt(index))
                }
                append("}")
            }
        }
        return value.toString()
    }

    private fun isUserHotspotEnabled(context: Context): Boolean {
        val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)
            ?: return false
        val enabled = runCatching {
            val method = wifiManager.javaClass.methods.firstOrNull {
                it.name == "isWifiApEnabled" && it.parameterTypes.isEmpty()
            } ?: return@runCatching false
            method.invoke(wifiManager) as? Boolean ?: false
        }.getOrDefault(false)
        if (enabled) {
            return true
        }

        val apState = runCatching {
            val method = wifiManager.javaClass.methods.firstOrNull {
                it.name == "getWifiApState" && it.parameterTypes.isEmpty()
            } ?: return@runCatching null
            method.invoke(wifiManager) as? Int
        }.getOrNull()
        return apState == 12 || apState == 13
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
                Log.w(TAG, "Discovery listener failed: ${error.message ?: error.javaClass.simpleName}")
                _state.value = _state.value.copy(
                    status = PairingStatus.Error,
                    errorDetail = "无法监听 ESP32 发现包，请检查附近设备/本地网络权限后重试",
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
                val now = System.currentTimeMillis()
                if (received == null) {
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
                    Log.i(TAG, "Discovery accepted ip=${device.ip} port=${device.port}")
                    val remembered = PairingDeviceStore.upsert(
                        appContext,
                        RememberedPairingDevice(
                            deviceId = payload.deviceId,
                            wifiMac = payload.wifiMac,
                            bleMac = payload.bleMac,
                            ip = device.ip,
                            port = device.port,
                            lastSeenAtMillis = now,
                        )
                    )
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
                        PairingDeviceStore.upsert(
                            appContext,
                            RememberedPairingDevice(
                                deviceId = payload.deviceId,
                                wifiMac = payload.wifiMac,
                                bleMac = payload.bleMac,
                                ip = device.ip,
                                port = device.port,
                                lastSeenAtMillis = now,
                            )
                        )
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

    private fun triggerAutoReprovision(
        appContext: Context,
        payload: PairingQrPayload,
        detail: String,
    ) {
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
        scope.launch {
            stopConnectionObservers()
            delay(250)
            hotspotBandRetryCount = 0
            hotspotStartRetryCount = 0
            bleProvisionRetryCount = 0
            startInternal(appContext, payload, autoRecovery = true, forceNewHotspot = false)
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
            connectionRetryCount = current.connectionRetryCount,
            rememberedDevices = current.rememberedDevices,
            remoteThemeStatus = current.remoteThemeStatus,
            remoteMapZoomStatus = current.remoteMapZoomStatus,
            remoteMapZoomCommand = current.remoteMapZoomCommand,
        )
        scheduleAutoProvisioningRetry(payload, detail)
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
        markBleProvisioningAttemptFailed(payload, detail)
    }

    private fun markBleProvisioningAttemptFailed(payload: PairingQrPayload, detail: String) {
        bleProvisioningInFlight = false
        bleProvisionRetryCount += 1
        Log.w(TAG, "BLE provisioning attempt failed deviceId=${payload.deviceId}: $detail")
        val current = _state.value
        _state.value = current.copy(
            status = PairingStatus.Error,
            deviceId = payload.deviceId,
            wifiMac = payload.wifiMac,
            bleMac = payload.bleMac,
            errorDetail = detail,
            phaseDetail = "$detail，继续扫描仪表蓝牙并检测局域网设备",
            deviceStatusText = "BLE 推送失败，等待下一次扫描命中",
            connectionRetryCount = currentConnectionRetryCount(),
        )
    }

    private fun hotspotFailureReason(reason: Int): String {
        return when (reason) {
            WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED ->
                "系统不允许创建手机本地热点。请关闭系统个人热点/网络共享，确认定位和附近设备权限已允许后重试"
            WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE ->
                "当前无线网络模式与本地热点冲突。请关闭手机无线网络和系统个人热点；荣耀、华为、OPPO、vivo、iQOO、中兴、小米机型可尝试开启飞行模式后手动打开蓝牙再重试"
            WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL ->
                "手机系统没有可用的 2.4GHz 热点信道。请关闭手机无线网络/系统热点后重试，必要时开启飞行模式后手动打开蓝牙"
            else ->
                "手机本地热点启动失败（错误码 $reason）。请关闭手机无线网络/系统热点后重试，必要时开启飞行模式后手动打开蓝牙"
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
            ?: ScreencastProtocol.UDP_DATA_PORT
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
        val firmwareVersion: String? = null,
        val firmwareBuild: Int? = null,
        val displayMode: String? = null,
        val brightness: Int? = null,
    )

    private data class LanProbeTarget(
        val address: InetAddress,
        val streamPort: Int,
        val broadcast: Boolean,
    )

    private data class DeviceProvisioningStatus(
        val state: String,
        val error: String,
        val session: String,
        val detail: String,
    )
}
