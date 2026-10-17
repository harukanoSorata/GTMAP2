package com.gtapp.gtmap.device.bikelock.connection.internal

import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice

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
