/**
 * 车锁 BLE 模组 OTA 的 UI 状态模型。
 *
 * 连接只有一条来源：[OtaConnectionMode.APP_CONNECTED] —— App 的「无配对控车」连接
 * （[com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockCoordinator]）就绪后，
 * OTA 直接复用这条已认证会话，不扫描、不选择、不重复鉴权。
 * 扫描（`DEV-` 前缀 / RSSI ≥ -70 / 4.8s TTL）只是为了让还没连上的车厂人员选中设备，
 * 连接动作仍然交给同一套无配对控车实现。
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

    /** 无配对控车连接就绪：直接使用它（不扫描、不选择）。 */
    APP_CONNECTED,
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
) {
    val isBusy: Boolean
        get() = stage == OtaStage.CONNECTING || stage == OtaStage.RUNNING

    val hasPackage: Boolean
        get() = packageName != null

    val isConnected: Boolean
        get() = connectionMode == OtaConnectionMode.APP_CONNECTED && !connectedDeviceAddress.isNullOrBlank()

    val canStart: Boolean
        get() = hasPackage && isConnected && !isBusy
}
