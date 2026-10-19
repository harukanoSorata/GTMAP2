/**
 * TBOX 主机设置快照（下位机 0x1F / 0x16 / 0x19 查询结果）。
 *
 * 边界：TBOX 设备域；不承载 UI 状态或协议命令下发。
 */
package com.gtapp.gtmap.device.tbox.domain

data class TboxHostSettings(
    val shakeLevel: Int = 0,
    val autoSensingLevel: Int = 2,
    val alarmEnabled: Boolean = false,
    val autoLockEnabled: Boolean = false,
    val leavePowerOff: Boolean = false,
    val inductionType: Int = 0,
    val vibrationScanEnabled: Boolean = false,
)
