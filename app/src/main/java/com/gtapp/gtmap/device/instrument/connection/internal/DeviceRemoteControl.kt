/**
 * 仪表远端控制命令与显示模式。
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

private const val CONTROL_TAG = "GtPairing"

internal fun DevicePairingCoordinator.sendControlPayload(targetIp: String, payload: String) {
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
        GtLog.w(CONTROL_TAG, "send control failed: ${error.message ?: error.javaClass.simpleName}")
    }
}

internal fun DevicePairingCoordinator.ensureControlListenerStarted() {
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
            GtLog.w(CONTROL_TAG, "Control listener failed: ${error.message ?: error.javaClass.simpleName}")
            controlListenerJob = null
            return@launch
        }
        controlSocket = socket
        GtLog.i(CONTROL_TAG, "Start UDP control listener port=$CONTROL_PORT")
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
                    GtLog.w(CONTROL_TAG, "Control receive failed: ${error.message ?: error.javaClass.simpleName}")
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

internal fun DevicePairingCoordinator.handleControlPacket(body: String, sourceIp: String) {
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
        "status_get" -> {
            sendLocalThemeStatus(sourceIp)
            sendTimeSyncToDevice(sourceIp, reason = "status_get")
        }
        "time_get" -> {
            val manual = fields["manual"] == "1" || fields["manual"]?.equals("true", ignoreCase = true) == true
            sendTimeSyncToDevice(sourceIp, reason = "time_get", force = manual)
        }
        "theme" -> handleRemoteThemeCommand(fields)
        "map_zoom_delta" -> handleRemoteMapZoomDeltaCommand(fields)
    }
}

internal fun DevicePairingCoordinator.handleRemoteThemeCommand(fields: Map<String, String>) {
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

internal fun DevicePairingCoordinator.handleRemoteMapZoomDeltaCommand(fields: Map<String, String>) {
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

internal fun DevicePairingCoordinator.handleRemoteThemeStatus(body: String) {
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
        GtLog.i(CONTROL_TAG, "Ignore stale theme status theme=${mode.wireValue} after local ${current.theme.wireValue}")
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

internal fun DevicePairingCoordinator.sendLocalThemeStatus(targetIp: String) {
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

internal data class PhoneTimeSnapshot(
    val epochMillis: Long,
    val source: String,
)

private const val COMMAND_TAG = "GtPairing"

internal fun DevicePairingCoordinator.sendDisplayModeCommand(mode: RemoteDisplayMode): Boolean {
    val snapshot = _state.value
    val targetIp = snapshot.discoveredIp ?: run {
        GtLog.w(COMMAND_TAG, "sendDisplayMode ignored: no discovered IP, mode=${mode.wireValue}")
        return false
    }
    val deviceId = snapshot.deviceId.takeIf { it.isNotBlank() } ?: run {
        GtLog.w(COMMAND_TAG, "sendDisplayMode ignored: no device ID, mode=${mode.wireValue}")
        return false
    }
    GtLog.i(COMMAND_TAG, "sendDisplayMode mode=${mode.wireValue} target=$targetIp:$CONTROL_PORT")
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

internal fun DevicePairingCoordinator.setLocalThemeModeCommand(mode: RemoteThemeMode, effectiveNight: Boolean) {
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

internal fun DevicePairingCoordinator.sendThemeModeCommand(
    mode: RemoteThemeMode,
    effectiveNight: Boolean,
    fallbackTargetIp: String? = null,
): Boolean {
    setLocalThemeModeCommand(mode, effectiveNight)
    val snapshot = _state.value
    val targetIp = resolveControlTargetIp(snapshot, fallbackTargetIp) ?: run {
        GtLog.w(COMMAND_TAG, "sendThemeMode ignored: no discovered IP, theme=${mode.wireValue}")
        return false
    }
    val deviceId = resolveControlDeviceId(snapshot, targetIp) ?: run {
        GtLog.w(COMMAND_TAG, "sendThemeMode ignored: no device ID, theme=${mode.wireValue}")
        return false
    }
    val seq = _state.value.remoteThemeStatus.seq
    GtLog.i(COMMAND_TAG, "sendThemeMode theme=${mode.wireValue} target=$targetIp:$CONTROL_PORT seq=$seq")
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

internal fun DevicePairingCoordinator.notifyLocalMapZoomChangedCommand(zoom: Float, owner: String, fallbackTargetIp: String? = null): Boolean {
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

internal fun DevicePairingCoordinator.requestRemoteThemeStatusCommand(fallbackTargetIp: String? = null): Boolean {
    val snapshot = _state.value
    val targetIp = resolveControlTargetIp(snapshot, fallbackTargetIp) ?: run {
        GtLog.w(COMMAND_TAG, "requestRemoteThemeStatus ignored: no discovered IP")
        return false
    }
    val deviceId = resolveControlDeviceId(snapshot, targetIp) ?: run {
        GtLog.w(COMMAND_TAG, "requestRemoteThemeStatus ignored: no device ID")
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

internal fun DevicePairingCoordinator.notifyPhoneMediaStatusCommand(
    state: String,
    title: String,
    artist: String,
    fallbackTargetIp: String? = null,
): Boolean {
    val snapshot = _state.value
    val targetIp = resolveControlTargetIp(snapshot, fallbackTargetIp) ?: return false
    val deviceId = resolveControlDeviceId(snapshot, targetIp) ?: return false
    val safeState = when (state.lowercase(Locale.US)) {
        "playing" -> "playing"
        "paused" -> "paused"
        else -> "none"
    }
    val seq = ++phoneMediaSeqCounter
    val payload =
        "GTCMD;1;device_id=$deviceId;cmd=media;src=phone;state=$safeState;title=${encodeControlValue(title.take(36))};artist=${encodeControlValue(artist.take(24))};seq=$seq"
    scope.launch {
        repeat(3) { attempt ->
            sendControlPayload(targetIp, payload)
            if (attempt < 2) {
                delay(80)
            }
        }
    }
    return true
}

internal fun DevicePairingCoordinator.notifyPhoneCallStatusCommand(
    state: String,
    name: String,
    fallbackTargetIp: String? = null,
): Boolean {
    val snapshot = _state.value
    val targetIp = resolveControlTargetIp(snapshot, fallbackTargetIp) ?: return false
    val deviceId = resolveControlDeviceId(snapshot, targetIp) ?: return false
    val safeState = when (state.lowercase(Locale.US)) {
        "incoming" -> "incoming"
        "active" -> "active"
        else -> "none"
    }
    val seq = ++phoneCallSeqCounter
    val payload =
        "GTCMD;1;device_id=$deviceId;cmd=call;src=phone;state=$safeState;name=${encodeControlValue(name.take(24))};seq=$seq"
    scope.launch {
        repeat(3) { attempt ->
            sendControlPayload(targetIp, payload)
            if (attempt < 2) {
                delay(80)
            }
        }
    }
    return true
}

internal fun DevicePairingCoordinator.probeKnownCastTargetCommand(context: Context, targetIp: String, streamPort: Int): Boolean {
    val ip = targetIp.takeIf(::isValidIpv4) ?: return false
    val generation = activeConnectionGeneration
    val snapshot = _state.value
    val remembered = resolveRememberedDevice(snapshot, ip) ?: run {
        GtLog.d(COMMAND_TAG, "probeKnownCastTarget ignored: no remembered device for ip=$ip")
        return false
    }
    val port = streamPort.takeIf { it in 1..65535 } ?: remembered.port
    val payload = InstrumentPairingCode(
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
            generation = generation,
        )
        // A direct known-IP probe is the fast path used by the vehicle
        // container. Keep validating the exact target afterwards; a
        // successful probe must not leave a historical DeviceReady state
        // visible after the LAN disappears.
        monitorKnownTargetHealth(
            appContext = context.applicationContext,
            payload = payload,
            targetIp = device.ip,
            streamPort = device.port,
        )
        requestRemoteThemeStatusCommand(ip)
    }
    return true
}
