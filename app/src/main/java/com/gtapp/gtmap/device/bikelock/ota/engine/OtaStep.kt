/**
 * OTA 升级阶段枚举。
 *
 * 边界：BLE 模组 OTA 设备域；与设备端 NS-IUS 命令一一对应，供状态机、进度与错误上报使用。
 */
package com.gtapp.gtmap.device.bikelock.ota.engine

enum class OtaStep {
    /** 取租约、协商 MTU、发现 DFU 服务、订阅 CC、等待设备切 DFU 态。 */
    PREPARE,
    SET_GAP,
    SET_MTU,
    SYNC_INFO,
    SEND_SIGNATURE,
    SEND_BLOCKS,
    VALIDATE,
    ACTIVATE,
    DONE,
    FAILED,
}
