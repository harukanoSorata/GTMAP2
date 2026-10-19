/**
 * 仪表配网启动、状态回写与错误处理。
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

private const val START_TAG = "GtPairing"

internal fun DevicePairingCoordinator.startInternal(
    context: Context,
    payload: InstrumentPairingCode,
    autoRecovery: Boolean,
    forceNewHotspot: Boolean,
) {
    val host = this
    val appContext = context.applicationContext
    if (forceNewHotspot) {
        GtLog.i(START_TAG, "Force new hotspot for fresh QR provisioning")
        stop(clearState = false)
    } else {
        stopGatt()
        stopConnectionObservers()
    }
    activeConnectionGeneration += 1L
    val generation = activeConnectionGeneration
    bleHandoverStartedAtMillis = 0L
    GtLog.i(START_TAG, "Start connection generation=$generation deviceId=${payload.deviceId} autoRecovery=$autoRecovery")
    ensureControlListenerStarted()

    if (autoRecovery) {
        autoProvisioningActive = true
        autoProvisioningAttempt += 1
        autoProvisioningPayload = payload
        autoProvisioningContext = appContext
    } else {
        clearAutoProvisioning()
    }
    // Vehicle-owned endpoints are authoritative for automatic activation.
    // Legacy cache entries only fill devices that have not been migrated
    // into a vehicle container yet.
    val remembered = mergeRememberedDevices(
        preferred = _state.value.rememberedDevices,
        fallback = InstrumentSessionDeviceCache.load(appContext),
    )
    GtLog.i(
        START_TAG,
        "Start provisioning deviceId=${payload.deviceId} wifiMac=${payload.wifiMac} bleMac=${payload.bleMac} auto=$autoRecovery attempt=$autoProvisioningAttempt"
    )
    val priorEndpoint = remembered.any { it.deviceId.equals(payload.deviceId, ignoreCase = true) }
    val stableCredentials = InstrumentLocalHotspotCredentials.ensure(appContext)
    fixedHotspotSsid = stableCredentials.first
    fixedHotspotPassword = stableCredentials.second
    val bleScanGraceMs = when {
        autoRecovery -> BLE_RECOVERY_GRACE_MS
        // Fixed hotspot credentials (and therefore silent Wi-Fi rejoin) are
        // only available from Android 13. On older systems the hotspot SSID is
        // random, so waiting before BLE provisioning would only slow startup.
        priorEndpoint && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            HOTSPOT_REJOIN_GRACE_MS
        else -> 0L
    }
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
        GtLog.i(START_TAG, "Reusing LocalOnlyHotspot ssid=$reusableHotspotSsid for provisioning")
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
            bleScanDelayMs = bleScanGraceMs,
        )
        return
    }

    try {
        lateinit var hotspotCallback: WifiManager.LocalOnlyHotspotCallback
        hotspotCallback = object : WifiManager.LocalOnlyHotspotCallback() {
                private var ownedReservation: WifiManager.LocalOnlyHotspotReservation? = null

                override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                    if (generation != activeConnectionGeneration) {
                        GtLog.d(START_TAG, "Ignoring stale hotspot start generation=$generation active=$activeConnectionGeneration")
                        runCatching { reservation.close() }
                        return
                    }
                    ownedReservation = reservation
                    host.reservation = reservation
                    val config = localOnlyHotspotConfiguration(reservation)
                    val rejectedReason = non24GHzHotspotReason(config)
                    if (rejectedReason != null) {
                        handleNon24GHzHotspot(
                            appContext = appContext,
                            payload = payload,
                            reservation = reservation,
                            reason = rejectedReason,
                            autoRecovery = autoRecovery,
                            generation = generation,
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

                    GtLog.i(
                        START_TAG,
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
                        bleScanDelayMs = bleScanGraceMs,
                    )
                }

                override fun onStopped() {
                    if (generation != activeConnectionGeneration) {
                        GtLog.d(START_TAG, "Ignoring stale hotspot stop generation=$generation active=$activeConnectionGeneration")
                        ownedReservation = null
                        return
                    }
                    val ownsCurrentReservation =
                        host.reservation === ownedReservation
                    if (ownsCurrentReservation) {
                        stopGatt()
                        stopConnectionObservers()
                    }
                    val current = _state.value
                    GtLog.w(
                        START_TAG,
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
                    } else if (ownsCurrentReservation && current.status == PairingStatus.DeviceReady) {
                        // Android may revoke the LocalOnlyHotspot when the
                        // network stack changes (for example airplane mode).
                        // DeviceReady is only historical at this point; restart
                        // the existing targeted recovery so probes resume after
                        // connectivity returns.
                        triggerAutoReprovision(
                            appContext = appContext,
                            payload = payload,
                            detail = "手机网络变化，正在恢复仪表连接",
                        )
                    }
                    if (ownsCurrentReservation) {
                        host.reservation = null
                    }
                    ownedReservation = null
                }

                override fun onFailed(reason: Int) {
                    if (generation != activeConnectionGeneration) {
                        GtLog.d(START_TAG, "Ignoring stale hotspot failure generation=$generation active=$activeConnectionGeneration reason=$reason")
                        return
                    }
                    stopGatt()
                    stopConnectionObservers()
                    host.reservation = null
                    GtLog.w(START_TAG, "LocalOnlyHotspot failed reason=$reason")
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
        GtLog.w(START_TAG, "LocalOnlyHotspot start exception", t)
        emitError(payload, "手机本地热点启动异常，请关闭无线网络/系统热点后重试")
    }
}

