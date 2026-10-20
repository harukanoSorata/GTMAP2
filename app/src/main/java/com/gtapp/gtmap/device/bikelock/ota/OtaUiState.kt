/**
 * 车锁 BLE 模组 OTA 的 UI 状态模型（车厂工具模式：独立扫描/连接）。
 *
 * 边界：车锁设备域（与 `com.gtapp.gtmap.ota` 的 App/仪表 HTTP OTA 无关）。
 */
package com.gtapp.gtmap.device.bikelock.ota

enum class OtaStage {
    IDLE,
    CONNECTING,
    PACKAGE_READY,
    RUNNING,
    SUCCESS,
    FAILED,
    CANCELLED,
}

data class OtaUiState(
    val stage: OtaStage = OtaStage.IDLE,
    val progressPercent: Int = 0,
    val stepText: String = "",
    val packageName: String? = null,
    val packageSha256: String? = null,
    val packageSummary: String? = null,
    val error: String? = null,
    val logs: List<String> = emptyList(),
    // ---- 车厂工具模式：独立扫描/连接 ----
    val scanning: Boolean = false,
    val devices: List<OtaScanDevice> = emptyList(),
    val connectedDeviceName: String? = null,
    val connectedDeviceAddress: String? = null,
    val mtu: Int? = null,
    val channelsReady: Boolean = false,
) {
    val isBusy: Boolean
        get() = stage == OtaStage.CONNECTING || stage == OtaStage.RUNNING

    val hasPackage: Boolean
        get() = packageName != null

    val isConnected: Boolean
        get() = connectedDeviceAddress != null && channelsReady

    val canStart: Boolean
        get() = hasPackage && isConnected && !isBusy
}
