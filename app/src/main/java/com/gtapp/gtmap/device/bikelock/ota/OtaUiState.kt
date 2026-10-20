/**
 * 车锁 BLE 模组 OTA 的 UI 状态模型。
 *
 * 两种连接来源：
 * - [OtaConnectionMode.APP_CONNECTED]：App 已经配对并连上了车锁（车控链路 Ready）→ 直接使用它，
 *   **不显示扫描/选择**，页面只显示"当前已连接设备：…"；
 * - [OtaConnectionMode.SCANNED]：车厂工具模式，自己扫描（DEV- 前缀 / RSSI≥-70 / 4.8s TTL）后连接。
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

enum class OtaConnectionMode {
    /** 没有可用连接：显示扫描界面。 */
    NONE,

    /** 使用 App 已配对且已连接的车锁（不扫描、不选择）。 */
    APP_CONNECTED,

    /** 车厂工具模式：扫描后连接。 */
    SCANNED,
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
    // ---- 连接来源 / 设备 ----
    val connectionMode: OtaConnectionMode = OtaConnectionMode.NONE,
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

    /** APP_CONNECTED：有地址即可开始；SCANNED：必须已连上并准备好 DFU 通道。 */
    val isConnected: Boolean
        get() = when (connectionMode) {
            OtaConnectionMode.APP_CONNECTED -> !connectedDeviceAddress.isNullOrBlank()
            OtaConnectionMode.SCANNED -> !connectedDeviceAddress.isNullOrBlank() && channelsReady
            OtaConnectionMode.NONE -> false
        }

    val canStart: Boolean
        get() = hasPackage && isConnected && !isBusy
}
