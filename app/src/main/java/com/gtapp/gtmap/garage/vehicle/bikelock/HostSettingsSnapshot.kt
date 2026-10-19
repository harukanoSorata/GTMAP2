/**
 * 车辆设置页使用的主机设置快照。
 *
 * 来源可以是蓝牙车锁 0x1F 查询，也可以是 TBOX 主机设置查询。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

data class HostSettingsSnapshot(
    val shakeLevel: Int = 0,
    val autoSensingLevel: Int = 2,
    val alarmEnabled: Boolean = false,
    val autoLockEnabled: Boolean = false,
    val leavePowerOff: Boolean = false,
    val vibrationScanEnabled: Boolean = false,
)
