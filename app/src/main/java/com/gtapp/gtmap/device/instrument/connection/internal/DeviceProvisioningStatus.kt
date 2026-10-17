package com.gtapp.gtmap.device.instrument.connection.internal

internal fun parseDeviceStatus(raw: String): DeviceProvisioningStatus? {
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

internal fun DeviceProvisioningStatus.toPhaseText(): String {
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

internal fun DeviceProvisioningStatus.toUserFacingText(): String {
    val readableError = error.takeIf { it.isNotBlank() && it != "NONE" }
    val readableDetail = detail.takeIf { it.isNotBlank() }
    return when {
        state == "LAST_WIFI_ERROR" || state == "WIFI_FAILED" -> buildString {
            append("投屏仪表无线网络连接失败")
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
        readableError != null -> "投屏仪表状态 $state：$readableError"
        readableDetail != null -> "投屏仪表状态 $state：$readableDetail"
        else -> "投屏仪表状态：$state"
    }
}

internal fun DeviceProvisioningStatus.toHandoverFailureText(fallbackDetail: String): String {
    if (!isBleFallbackAfterHandover()) {
        return toUserFacingText()
    }
    return "$fallbackDetail；投屏仪表已回到蓝牙，但无线网络没有接入手机热点。请确认手机热点为 2.4GHz，必要时先关闭手机无线网络后重试"
}

internal fun DeviceProvisioningStatus.isBleFallbackAfterHandover(): Boolean {
    return state == "BLE_CONNECTED" || state == "BLE_ADVERTISING"
}

internal data class DeviceProvisioningStatus(
    val state: String,
    val error: String,
    val session: String,
    val detail: String,
)
