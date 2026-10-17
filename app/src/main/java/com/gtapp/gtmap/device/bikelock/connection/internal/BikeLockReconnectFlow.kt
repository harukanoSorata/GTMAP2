package com.gtapp.gtmap.device.bikelock.connection.internal
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import com.gtapp.gtmap.core.GtLog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import com.gtapp.gtmap.device.bikelock.connection.*

private const val RECONNECT_TAG = "BikeLockTarget"

internal fun BikeLockCoordinator.handleConnectionLost(message: String) {
    val lease = connectionLease
    GtLog.w(
        "BikeLockTarget",
        "connection lost address=${lease?.address} mode=${lease?.mode} generation=${lease?.generation} reason=$message"
    )
    switchToAppDirect(message)
    val active = _state.value.activeDevice
    if (_state.value.status == BikeLockStatus.Disconnected && session == null) return
    connectionGeneration += 1
    connectionJob?.cancel()
    connectionJob = null
    identityRefreshJob?.cancel()
    identityRefreshJob = null
    vehicleStateMonitorJob?.cancel()
    vehicleStateMonitorJob = null
    connectionWatchdogJob?.cancel()
    connectionWatchdogJob = null
    closeCurrentSession()
    consecutiveHealthFailures = 0
    _state.value = _state.value.copy(
        status = BikeLockStatus.Disconnected,
        error = "已断开，重连中",
        isRefreshingIdentity = false,
        poweredOn = null,
        doorsLocked = null,
        armed = null,
        tailgateOpen = null,
        isRefreshingVehicleState = false,
        isReconnecting = true,
        reconnectAttempt = reconnectAttempt + 1
    )
    active?.let(::scheduleReconnect)
}

internal fun BikeLockCoordinator.switchToAppDirect(reason: String) {
    val current = connectionLease ?: return
    if (current.mode != BikeLockConnectionMode.APP_DIRECT) {
        val directMode = BikeLockConnectionModePolicy.modeAfterConfirmedDisconnect()
        connectionLease = current.copy(mode = directMode)
        _state.value = _state.value.copy(connectionMode = directMode)
        GtLog.w("BikeLockTarget", "mode transition address=${current.address} SYSTEM->APP_DIRECT generation=${current.generation} reason=$reason")
    }
    systemDisconnectJob?.cancel()
    systemDisconnectJob = null
}

internal fun BikeLockCoordinator.scheduleReconnect(device: BikeLockSavedDevice) {
    if (!initialized || reconnectJob?.isActive == true) return
    val adapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
    if (runCatching { adapter?.isEnabled == true }.getOrDefault(false).not()) return
    reconnectJob = scope.launch {
        var firstAttempt = true
        while (isActive && !_state.value.isReady) {
            // Let the previous GATT close settle before creating another one.
            // Without this gap some Android stacks enter a permanent GATT 133 loop.
            if (!firstAttempt) delay(RECONNECT_INTERVAL_MS)
            firstAttempt = false
            if (!isActive || _state.value.isReady) break
            _state.value = _state.value.copy(
                status = BikeLockStatus.Disconnected,
                error = "已断开，重连中",
                isReconnecting = true,
                reconnectAttempt = reconnectAttempt + 1
            )
            reconnectAttempt += 1
            val latest = savedDevices().firstOrNull { it.address.equals(device.address, ignoreCase = true) }
                ?: break
            val activeAdapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)
                ?.adapter ?: continue
            if (runCatching { activeAdapter.isEnabled }.getOrDefault(false).not()) continue
            val target = runCatching { activeAdapter.getRemoteDevice(latest.address) }.getOrNull() ?: continue
            connect(
                device = BikeLockDevice(latest.address, latest.name, latest.profile),
                // A reconnect follows a lost system/app connection, so it must
                // be able to recover through the application-authenticated path.
                requireBond = false,
                useSystemConnectionAuthentication = false,
                bluetoothDevice = target,
                fromReconnect = true
            )
            connectionJob?.join()
        }
        reconnectJob = null
    }
}

internal fun BikeLockCoordinator.closeCurrentSession() {
    session?.onDisconnected = null
    session?.onNotification = null
    session?.close()
    session = null
}

internal fun BikeLockCoordinator.readableConnectionError(error: Throwable): String {
    val message = error.message?.takeIf { it.isNotBlank() }
    if (message?.contains("错误代码：") == true) return message
    return when (error) {
        is SecurityException -> "缺少附近设备权限，无法连接车锁（错误代码：BLUETOOTH_PERMISSION_DENIED）"
        else -> "车锁连接没有完成${message?.let { "：$it" }.orEmpty()}（错误代码：CONNECTION_FAILED）"
    }
}
