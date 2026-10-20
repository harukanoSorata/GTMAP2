/**
 * 车锁 BLE 模组 OTA 的 UI 状态模型。
 *
 * 连接只有一条来源：[OtaConnectionMode.APP_CONNECTED] —— App 的「无配对控车」连接
 * （[com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockCoordinator]）就绪后，
 * OTA 直接复用这条已认证会话，不扫描、不选择、不重复鉴权。
 * 扫描（`DEV-` 前缀 / RSSI ≥ -70 / 4.8s TTL）只是为了让还没连上的车厂人员选中设备，
 * 连接动作仍然交给同一套无配对控车实现。
 *
 * 批量循环（产线 200~300 台）：[autoLoop] 打开后自动扫描→抓取→刷入→记录；
 * [manualConfirm] 打开后每台刷入前等待人工确认；[history] 是已刷记录（同包刷过自动跳过）。
 */
package com.gtapp.gtmap.device.bikelock.ota

import com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchRecord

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

/** 批量循环运行的阶段（只影响批量区文案，不参与单台 OTA 状态机）。 */
enum class OtaBatchPhase {
    /** 循环关闭。 */
    OFF,

    /** 自动循环正在扫描附近设备。 */
    SCANNING,

    /** 已发现设备，等待人工确认（manualConfirm=true 时）。 */
    WAITING_CONFIRM,

    /** 正在建立「无配对控车」连接。 */
    CONNECTING,

    /** 正在刷入当前设备。 */
    FLASHING,

    /** 一台结束后的冷却（等设备复位/让出 GATT）。 */
    COOLDOWN,

    /** 循环被安全机制暂停（如连续失败）。 */
    PAUSED,
}

/** 人工确认弹窗的三种决定。 */
enum class OtaBatchDecision {
    FLASH,
    SKIP,
    STOP,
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
    // ---- 批量循环 ----
    val autoLoop: Boolean = false,
    val manualConfirm: Boolean = false,
    val batchPhase: OtaBatchPhase = OtaBatchPhase.OFF,
    val batchSuccess: Int = 0,
    val batchFailed: Int = 0,
    val batchSkipped: Int = 0,
    val batchCurrentDevice: String? = null,
    /** 非 null 时 UI 弹人工确认框。 */
    val batchConfirmDevice: OtaScanDevice? = null,
    /** 批量区自己的提示（如未选包、60 秒无设备中止），与单台 OTA 的 error 分开显示。 */
    val batchNotice: String? = null,
    /** 已刷记录（倒序）。 */
    val history: List<OtaBatchRecord> = emptyList(),
) {
    val isBusy: Boolean
        get() = stage == OtaStage.CONNECTING || stage == OtaStage.RUNNING

    val hasPackage: Boolean
        get() = packageName != null

    val isConnected: Boolean
        get() = connectionMode == OtaConnectionMode.APP_CONNECTED && !connectedDeviceAddress.isNullOrBlank()

    val canStart: Boolean
        get() = hasPackage && isConnected && !isBusy && !autoLoop

    /** 打开自动循环的必要条件：已选固件包。 */
    val canAutoLoop: Boolean
        get() = hasPackage

    /** 已刷成功台数（历史里成功记录条数）。 */
    val historySuccessCount: Int
        get() = history.count { it.outcome == com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchOutcome.SUCCESS }

    /** 历史里失败记录条数。 */
    val historyFailedCount: Int
        get() = history.count { it.outcome == com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchOutcome.FAILED }

    val batchPhaseText: String
        get() = when (batchPhase) {
            OtaBatchPhase.OFF -> "未开启"
            OtaBatchPhase.SCANNING -> "扫描中…"
            OtaBatchPhase.WAITING_CONFIRM -> "等待人工确认"
            OtaBatchPhase.CONNECTING -> "连接中…"
            OtaBatchPhase.FLASHING -> "刷入中…"
            OtaBatchPhase.COOLDOWN -> "冷却中…"
            OtaBatchPhase.PAUSED -> "已暂停"
        }
}
