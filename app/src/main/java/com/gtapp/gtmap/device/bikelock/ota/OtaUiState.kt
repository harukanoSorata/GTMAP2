/**
 * 车锁 BLE 模组 OTA 的 UI 状态模型。
 *
 * 边界：车锁设备域（与 `com.gtapp.gtmap.ota` 的 App/仪表 HTTP OTA 无关）。
 */
package com.gtapp.gtmap.device.bikelock.ota

enum class OtaStage {
    /** 什么都没选。 */
    IDLE,

    /** 固件包已解析并通过校验，可以开始升级。 */
    PACKAGE_READY,

    /** 正在做连接/MTU/特征自检（不改固件）。 */
    SELF_TESTING,

    RUNNING,
    SUCCESS,

    /** 解析失败或升级失败（见 [OtaUiState.error]）。 */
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
) {
    val isBusy: Boolean
        get() = stage == OtaStage.SELF_TESTING || stage == OtaStage.RUNNING

    val hasPackage: Boolean
        get() = packageName != null

    val canStart: Boolean
        get() = hasPackage && !isBusy
}
