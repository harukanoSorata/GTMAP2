package com.gtapp.gtmap.device.bikelock.connection.internal

import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice

enum class BikeLockStatus {
    Idle,
    Scanning,
    Connecting,
    Discovering,
    Authenticating,
    Ready,
    Failed,
    Disconnected
}

enum class BikeLockConnectionMode { SYSTEM, APP_DIRECT }

data class BikeLockConnectionLease(
    val vehicleId: String?,
    val address: String,
    val mode: BikeLockConnectionMode,
    val generation: Long,
)

/**
 * Android's public API can report a connected GATT device but cannot expose
 * another process' BluetoothGatt for protocol I/O. Keep this provider as the
 * explicit extension point for a vendor/system transport; the default is
 * deliberately unavailable so we never open a competing GATT by assumption.
 */
interface SystemBikeLockTransportProvider {
    fun isAvailable(): Boolean = false
    fun isConnected(address: String): Boolean
}

data class BikeLockUiState(
    val status: BikeLockStatus = BikeLockStatus.Idle,
    val devices: List<BikeLockDevice> = emptyList(),
    val savedDevices: List<BikeLockSavedDevice> = emptyList(),
    val activeDevice: BikeLockSavedDevice? = null,
    val error: String? = null,
    val isRefreshingIdentity: Boolean = false,
    val poweredOn: Boolean? = null,
    val doorsLocked: Boolean? = null,
    val armed: Boolean? = null,
    val tailgateOpen: Boolean? = null,
    val isRefreshingVehicleState: Boolean = false,
    val communicationLogs: List<String> = emptyList(),
    val tailgateCooldownRemaining: Int = 0,
    val isReconnecting: Boolean = false,
    val reconnectAttempt: Int = 0,
    val connectionMode: BikeLockConnectionMode? = null,
    val connectionGeneration: Long = 0L
) {
    val isReady: Boolean get() = status == BikeLockStatus.Ready && activeDevice != null
}

data class BikeLockSystemDetection(
    val connected: BikeLockDevice? = null,
    val bonded: BikeLockDevice? = null
)



internal fun ByteArray.toHexLog(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xff) }

internal fun sentCommand(frame: ByteArray): Int? = when {
    frame.size < 3 -> null
    frame[1].toInt() and 0xff == 0 -> frame[2].toInt() and 0xff
    else -> frame[1].toInt() and 0xff
}

internal fun disconnectReason(code: String): String = when (code) {
    "GATT_8" -> "车辆已离开蓝牙范围或连接超时（错误代码：GATT_8）"
    "GATT_19" -> "车锁主动结束了蓝牙连接（错误代码：GATT_19）"
    "GATT_22" -> "本次蓝牙连接被系统终止（错误代码：GATT_22）"
    "GATT_133" -> "Android 蓝牙通信状态异常，正在重新连接（错误代码：GATT_133）"
    else -> "车锁蓝牙连接已断开（错误代码：$code）"
}

internal fun BikeLockSavedDevice.hasConfirmedIdentity(): Boolean =
    !vehicleModelCode.isNullOrBlank() && !vehicleBrand.isNullOrBlank() &&
        vehicleVersion != null && vehicleHostsUpVersion != null
