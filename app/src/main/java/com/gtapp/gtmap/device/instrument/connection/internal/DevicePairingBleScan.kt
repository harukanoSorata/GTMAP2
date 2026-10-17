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

private const val BLE_TAG = "GtPairing"
private const val BLE_SCAN_WINDOW_MS = 6000L
private const val BLE_SCAN_PAUSE_MS = 1000L
private const val BLE_PROVISION_COOLDOWN_MS = 2000L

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
        BluetoothOperationGate.withConnectionStart {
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

