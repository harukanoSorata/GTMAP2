/**
 * 仪表 BLE 扫描、配网与热点切换。
 *
 * 边界：仪表设备域；禁止与车锁/TBOX 共享协议、适配器或状态机。
 */
/*
 * Bluetooth/Wi-Fi 权限在 MainActivity/权限门禁统一申请；本文件的 BLE 调用已用
 * runCatching 兜底 SecurityException。Lint 看不到入口契约，故在此文件级抑制
 * MissingPermission；不要新增未兜底的蓝牙调用。
 */
@file:Suppress("MissingPermission")

package com.gtapp.gtmap.device.instrument.connection.internal

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.core.BluetoothOperationGate
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothStatusCodes
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.SparseIntArray
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

private const val BLE_TAG = "GtPairing"
private const val BLE_SCAN_WINDOW_MS = 6000L
private const val BLE_SCAN_PAUSE_MS = 1000L
private const val BLE_PROVISION_COOLDOWN_MS = 2000L
private const val BLE_HANDOVER_GUARD_MS = 15_000L

internal fun DevicePairingCoordinator.startTargetBleScanLoop(
    appContext: Context,
    adapter: BluetoothAdapter,
    payload: InstrumentPairingCode,
    hotspotSsid: String,
    hotspotPassword: String,
    sessionToken: String,
    initialDelayMs: Long = 0L,
) {
    stopTargetBleScanLoop()
    val generation = activeConnectionGeneration
    bleScanJob = scope.launch {
        if (initialDelayMs > 0L) {
            GtLog.i(BLE_TAG, "Delaying instrument BLE recovery scan by ${initialDelayMs}ms deviceId=${payload.deviceId} generation=$generation")
            delay(initialDelayMs)
        }
        while (isActive && generation == activeConnectionGeneration && expectedDeviceId == payload.deviceId) {
            if (_state.value.status == PairingStatus.DeviceReady) {
                stopActiveBleScan()
                delay(BLE_SCAN_PAUSE_MS)
                continue
            }
            // Waiting for the ESP32 to leave BLE and join the hotspot. A second
            // provisioning pass during this window restarts its Wi-Fi attempt.
            if (bleHandoverStartedAtMillis > 0L &&
                System.currentTimeMillis() - bleHandoverStartedAtMillis < BLE_HANDOVER_GUARD_MS
            ) {
                stopActiveBleScan()
                delay(300L)
                continue
            }
            if (bleProvisioningInFlight) {
                delay(300L)
                continue
            }
            if (BluetoothOperationGate.isBusy) {
                delay(250L)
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
                        generation = generation,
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
                            generation = generation,
                            result = result,
                        )
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    GtLog.w(BLE_TAG, "BLE scan failed errorCode=$errorCode")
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
                GtLog.w(BLE_TAG, "BLE scan start failed", error)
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

internal fun DevicePairingCoordinator.handleTargetBleScanResult(
    appContext: Context,
    adapter: BluetoothAdapter,
    payload: InstrumentPairingCode,
    hotspotSsid: String,
    hotspotPassword: String,
    sessionToken: String,
    generation: Long = activeConnectionGeneration,
    result: ScanResult,
) {
    if (!isTargetBleScanResult(payload, result) ||
        generation != activeConnectionGeneration ||
        expectedSessionToken != sessionToken ||
        _state.value.status == PairingStatus.DeviceReady ||
        bleProvisioningInFlight
    ) {
        return
    }
    // After the END chunk the instrument switches from BLE to Wi-Fi. Do not
    // start a second provisioning pass until the handover window expires.
    if (bleHandoverStartedAtMillis > 0L &&
        System.currentTimeMillis() - bleHandoverStartedAtMillis < BLE_HANDOVER_GUARD_MS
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
    GtLog.i(BLE_TAG, "Target BLE scan hit address=$address; start provisioning")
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
            generation = generation,
            scannedDevice = result.device,
        )
        withTimeoutOrNull(15_000L) {
            while (isActive && bleProvisioningInFlight) delay(50L)
        } ?: run {
            GtLog.w(BLE_TAG, "BLE provisioning gate timeout deviceId=${payload.deviceId} generation=$generation")
            if (generation == activeConnectionGeneration && expectedDeviceId == payload.deviceId) {
                bleProvisioningInFlight = false
                stopGatt()
            }
        }
    }
}

internal fun DevicePairingCoordinator.isTargetBleScanResult(payload: InstrumentPairingCode, result: ScanResult): Boolean {
    val expectedAddress = payload.bleMac.takeIf { BluetoothAdapter.checkBluetoothAddress(it) }
    val actualAddress = runCatching { result.device.address }.getOrNull()
    if (expectedAddress != null) {
        return actualAddress.equals(expectedAddress, ignoreCase = true)
    }
    return result.scanRecord?.serviceUuids?.any { it.uuid == serviceUuid } == true
}

internal fun DevicePairingCoordinator.buildTargetBleScanFilters(payload: InstrumentPairingCode): List<ScanFilter> {
    val expectedAddress = payload.bleMac.takeIf { BluetoothAdapter.checkBluetoothAddress(it) }
    return if (expectedAddress != null) {
        listOf(ScanFilter.Builder().setDeviceAddress(expectedAddress).build())
    } else {
        listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(serviceUuid)).build())
    }
}

internal fun DevicePairingCoordinator.buildTargetBleScanSettings(): ScanSettings {
    return ScanSettings.Builder()
        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
        .setReportDelay(0L)
        .build()
}

@SuppressLint("MissingPermission")
internal fun DevicePairingCoordinator.stopActiveBleScan() {
    val callback = activeBleScanCallback ?: return
    val adapter = activeBleScanAdapter
    activeBleScanCallback = null
    activeBleScanAdapter = null
    runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) }
}

internal fun DevicePairingCoordinator.stopTargetBleScanLoop() {
    bleScanJob?.cancel()
    bleScanJob = null
    stopActiveBleScan()
}

private const val PROVISION_TAG = "GtPairing"

internal suspend fun DevicePairingCoordinator.provisionDeviceOverBle(
    appContext: Context,
    adapter: BluetoothAdapter,
    payload: InstrumentPairingCode,
    hotspotSsid: String,
    hotspotPassword: String,
    sessionToken: String,
    generation: Long,
    scannedDevice: BluetoothDevice? = null,
) {
    val device = scannedDevice ?: runCatching { adapter.getRemoteDevice(payload.bleMac) }.getOrNull()
    if (device == null) {
        markBleProvisioningAttemptFailed(payload, "无法识别仪表蓝牙地址，请重新扫描仪表二维码")
        return
    }

    val chunkSequence = buildProvisioningChunks(payload, hotspotSsid, hotspotPassword, sessionToken)
    GtLog.i(PROVISION_TAG, "BLE provisioning connect mac=${payload.bleMac} chunks=${chunkSequence.size}")
    var completed = false
    var handoverExpected = false

    val callback = object : BluetoothGattCallback() {
        private var provisionCharacteristic: BluetoothGattCharacteristic? = null
        private var nextChunkIndex = 0

        internal fun DevicePairingCoordinator.isCurrentAttempt(): Boolean =
            generation == activeConnectionGeneration &&
                expectedDeviceId == payload.deviceId &&
                expectedSessionToken == sessionToken

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (!isCurrentAttempt()) {
                GtLog.d(PROVISION_TAG, "Ignoring stale BLE callback deviceId=${payload.deviceId} generation=$generation active=$activeConnectionGeneration")
                closeGatt(gatt)
                return
            }
            GtLog.d(PROVISION_TAG, "BLE connection status=$status newState=$newState handoverExpected=$handoverExpected")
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
                GtLog.i(PROVISION_TAG, "BLE connected; discovering services")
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
            if (!isCurrentAttempt()) {
                closeGatt(gatt)
                return
            }
            GtLog.d(PROVISION_TAG, "BLE services discovered status=$status")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                handleProvisioningFailure(payload, "仪表蓝牙服务不可用（状态码 $status）", gatt)
                return
            }
            val service = gatt.getService(serviceUuid)
            provisionCharacteristic = service?.getCharacteristic(provisionUuid)
            if (provisionCharacteristic == null) {
                GtLog.w(PROVISION_TAG, "Provisioning characteristic not found")
                handleProvisioningFailure(payload, "未找到仪表配网通道", gatt)
                return
            }
            GtLog.i(PROVISION_TAG, "Provisioning characteristic found; writing chunks")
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
            if (!isCurrentAttempt()) return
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
            if (!isCurrentAttempt()) return
            if (characteristic.uuid == statusUuid && status == BluetoothGatt.GATT_SUCCESS) {
                updateDeviceStatus(value)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (!isCurrentAttempt()) {
                closeGatt(gatt)
                return
            }
            if (characteristic.uuid != provisionUuid) {
                return
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                if (handoverExpected || _state.value.status == PairingStatus.DeviceReady) {
                    GtLog.i(
                        PROVISION_TAG,
                        "Ignoring BLE write status=$status after Wi-Fi handover has started"
                    )
                    markBleHandoverWaiting()
                    closeGatt(gatt)
                    return
                }
                GtLog.w(PROVISION_TAG, "BLE write failed status=$status")
                handleProvisioningFailure(payload, "蓝牙写入配网数据失败（状态码 $status）", gatt)
                return
            }
            writeNextChunk(gatt)
        }

        internal fun DevicePairingCoordinator.writeNextChunk(gatt: BluetoothGatt) {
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
                GtLog.w(PROVISION_TAG, "BLE write request rejected result=$result index=$nextChunkIndex")
                handleProvisioningFailure(payload, "手机系统拒绝发送蓝牙配网数据（状态码 $result）", gatt)
                return
            }
            val sentIndex = nextChunkIndex + 1
            nextChunkIndex += 1
            if (chunkText == "END") {
                handoverExpected = true
                GtLog.i(PROVISION_TAG, "BLE provisioning END written; waiting for ESP32 Wi-Fi handover")
                _state.value = _state.value.copy(
                    status = PairingStatus.BluetoothHandover,
                    phaseDetail = "配网信息已写入，等待投屏仪表关闭蓝牙并连接无线网络",
                    errorDetail = null,
                    connectionRetryCount = currentConnectionRetryCount(),
                )
            } else {
                GtLog.d(PROVISION_TAG, "BLE provisioning chunk written $sentIndex/${chunkSequence.size}")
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
        bleProvisioningInFlight = false
        emitError(payload, "无法打开蓝牙连接通道")
        return
    }
    bluetoothGatt = gatt
}

internal fun DevicePairingCoordinator.markBleHandoverWaiting() {
    bleProvisioningInFlight = false
    bleHandoverStartedAtMillis = System.currentTimeMillis()
    if (_state.value.status == PairingStatus.DeviceReady) {
        GtLog.d(PROVISION_TAG, "Handover wait ignored because device is already ready")
        return
    }
    GtLog.i(PROVISION_TAG, "Waiting for ESP32 Wi-Fi discovery packet")
    _state.value = _state.value.copy(
        status = PairingStatus.WaitingForDevice,
        phaseDetail = "投屏仪表已接收配网信息，正在连接手机热点并等待发现包",
        errorDetail = null,
        connectionRetryCount = currentConnectionRetryCount(),
    )
}

internal fun DevicePairingCoordinator.readDeviceStatusAfterHandover(
    appContext: Context,
    adapter: BluetoothAdapter,
    payload: InstrumentPairingCode,
    fallbackDetail: String,
) {
    val device = runCatching { adapter.getRemoteDevice(payload.bleMac) }.getOrNull()
    if (device == null) {
        GtLog.w(PROVISION_TAG, "Unable to resolve BLE device while reading handover status")
        emitError(payload, fallbackDetail)
        return
    }
    GtLog.i(PROVISION_TAG, "Discovery timed out; reconnect BLE to read ESP32 status")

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
        GtLog.w(PROVISION_TAG, "Handover status read finished: $detail")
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
            GtLog.d(PROVISION_TAG, "Status BLE connection status=$status newState=$newState")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                finish(fallbackDetail)
                return
            }
            if (newState == BluetoothGatt.STATE_CONNECTED) {
                statusGatt = gatt
                bluetoothGatt = gatt
                _state.value = _state.value.copy(
                    status = PairingStatus.WaitingForDevice,
                    phaseDetail = "已重新连接 BLE，正在读取投屏仪表配网状态",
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
            GtLog.d(PROVISION_TAG, "Status BLE services discovered status=$status")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                finish(fallbackDetail)
                return
            }
            val characteristic = gatt.getService(serviceUuid)?.getCharacteristic(statusUuid)
            if (characteristic == null) {
                GtLog.w(PROVISION_TAG, "Status characteristic not found after handover timeout")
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

        internal fun DevicePairingCoordinator.finishWithDeviceStatus(
            payload: InstrumentPairingCode,
            value: ByteArray,
            fallbackDetail: String,
        ) {
            val parsed = updateDeviceStatus(value)
            val deviceDetail = parsed?.toHandoverFailureText(fallbackDetail)
            if (parsed?.isBleFallbackAfterHandover() == true) {
                _state.value = _state.value.copy(
                    phaseDetail = "投屏仪表已回到蓝牙，但没有发出无线网络发现包",
                    deviceStatusText = "投屏仪表已回到蓝牙，无线网络未接入",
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

internal fun DevicePairingCoordinator.updateDeviceStatus(value: ByteArray): DeviceProvisioningStatus? {
    val raw = String(value, Charsets.UTF_8)
    val parsed = parseDeviceStatus(raw) ?: run {
        GtLog.w(PROVISION_TAG, "Unable to parse ESP32 status: $raw")
        return null
    }
    GtLog.i(PROVISION_TAG, "ESP32 status state=${parsed.state} error=${parsed.error} detail=${parsed.detail}")
    _state.value = _state.value.copy(
        deviceStatusText = parsed.toUserFacingText(),
        phaseDetail = parsed.toPhaseText(),
    )
    return parsed
}

internal fun DevicePairingCoordinator.requestLocalOnlyHotspotStart(
    payload: InstrumentPairingCode,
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
            GtLog.i(PROVISION_TAG, "Skip stale LocalOnlyHotspot start request for deviceId=${payload.deviceId}")
            return
        }
        runCatching {
            startLocalOnlyHotspotCompat(
                wifiManager = wifiManager,
                callback = callback,
                forcePlainStart = forcePlainStart,
            )
        }.onFailure { error ->
            GtLog.w(PROVISION_TAG, "LocalOnlyHotspot start exception strategy=${hotspotStrategyName(forcePlainStart)}", error)
            hotspotStartRetryCount = 0
            emitError(payload, "手机本地热点启动异常，请关闭无线网络/系统热点后重试")
        }
    }

    if (delayMs > 0L) {
        GtLog.i(PROVISION_TAG, "Delay LocalOnlyHotspot start ${delayMs}ms for ${hotspotStrategyName(forcePlainStart)}")
        _state.value = _state.value.copy(
            phaseDetail = "等待系统释放热点资源，准备创建手机本地热点",
        )
        callbackHandler.postDelayed({ startRequest() }, delayMs)
    } else {
        startRequest()
    }
}

internal fun DevicePairingCoordinator.scheduleHotspotStartRetry(
    payload: InstrumentPairingCode,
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
    GtLog.w(
        PROVISION_TAG,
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
internal fun DevicePairingCoordinator.startLocalOnlyHotspotCompat(
    wifiManager: WifiManager,
    callback: WifiManager.LocalOnlyHotspotCallback,
    forcePlainStart: Boolean,
) {
    // Stable credentials let an already-provisioned instrument rejoin the
    // recreated hotspot without another BLE provisioning pass. The system API
    // to force SSID/passphrase exists from Android 11; older devices keep the
    // random LocalOnlyHotspot behaviour.
    if (!forcePlainStart && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val ssid = fixedHotspotSsid
        val passphrase = fixedHotspotPassword
        if (ssid.isNotBlank() && passphrase.isNotBlank()) {
            val config = buildStableSoftApConfiguration(ssid, passphrase)
            if (config != null) {
                runCatching {
                    wifiManager.startLocalOnlyHotspotWithConfiguration(
                        config,
                        { command -> callbackHandler.post(command) },
                        callback,
                    )
                }.onSuccess {
                    GtLog.i(
                        PROVISION_TAG,
                        "LocalOnlyHotspot requested with stable ssid=$ssid band=2.4GHz"
                    )
                    return
                }.onFailure { error ->
                    GtLog.w(
                        PROVISION_TAG,
                        "Stable LocalOnlyHotspot request failed, falling back: ${error.message}"
                    )
                }
            }
        }
    }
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
            GtLog.i(PROVISION_TAG, "LocalOnlyHotspot requested with 2.4GHz channel preference")
            return
        }.onFailure { error ->
            GtLog.w(PROVISION_TAG, "2.4GHz LocalOnlyHotspot request failed, falling back: ${error.message}")
        }
    }
    GtLog.i(PROVISION_TAG, "LocalOnlyHotspot requested with standard API strategy=${hotspotStrategyName(forcePlainStart)}")
    wifiManager.startLocalOnlyHotspot(callback, callbackHandler)
}

internal fun DevicePairingCoordinator.hotspotReleaseCooldownMillis(): Long {
    return when {
        Build.VERSION.SDK_INT >= 36 -> HOTSPOT_RELEASE_COOLDOWN_API_36_PLUS_MS
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> HOTSPOT_RELEASE_COOLDOWN_API_33_35_MS
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> HOTSPOT_RELEASE_COOLDOWN_API_26_32_MS
        else -> 0L
    }
}

internal fun DevicePairingCoordinator.remainingHotspotReleaseDelayMs(): Long {
    if (lastHotspotReservationClosedAtMillis <= 0L) {
        return 0L
    }
    val elapsedMs = System.currentTimeMillis() - lastHotspotReservationClosedAtMillis
    val cooldownMs = hotspotReleaseCooldownMillis()
    return (cooldownMs - elapsedMs).coerceAtLeast(0L)
}

internal fun DevicePairingCoordinator.localOnlyHotspotConfiguration(
    reservation: WifiManager.LocalOnlyHotspotReservation,
): Any? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        return reservation.softApConfiguration
    }
    @Suppress("DEPRECATION")
    return reflectNoArg(reservation, "getWifiConfiguration")
}

internal fun DevicePairingCoordinator.handleNon24GHzHotspot(
    appContext: Context,
    payload: InstrumentPairingCode,
    reservation: WifiManager.LocalOnlyHotspotReservation,
    reason: String,
    autoRecovery: Boolean,
    generation: Long,
) {
    GtLog.w(PROVISION_TAG, "Rejecting non-2.4GHz LocalOnlyHotspot: $reason")
    stopGatt()
    stopConnectionObservers()
    suppressHotspotStoppedErrorUntilMillis = System.currentTimeMillis() + 3000L
    lastHotspotReservationClosedAtMillis = System.currentTimeMillis()
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        runCatching { reservation.close() }
    }
    if (this.reservation === reservation) {
        this.reservation = null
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
                if (generation == activeConnectionGeneration &&
                    expectedDeviceId == payload.deviceId &&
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
        "手机创建了 5GHz/非 2.4GHz 本地热点，投屏仪表只支持 2.4GHz。请关闭手机无线网络/系统热点后重试，或在系统热点设置中固定 2.4GHz",
    )
}
