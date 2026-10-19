/**
 * 车辆图片旁遥测快照。
 *
 * 胎压/电压来自 BCM 查询；电量/油量若无来源显示空。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

data class VehicleTelemetry(
    val tirePressure: String? = null,
    val voltage: String? = null,
    val energy: String? = null,
) {
    fun tirePressureLabel(): String = tirePressure?.takeIf { it.isNotBlank() } ?: "空"
    fun voltageLabel(): String = voltage?.takeIf { it.isNotBlank() } ?: "空"
    fun energyLabel(): String = energy?.takeIf { it.isNotBlank() } ?: "空"
}
