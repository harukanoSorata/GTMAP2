/**
 * TBOX 静态身份/详情映射。
 *
 * 边界：TBOX 设备域；禁止与车锁/仪表共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.tbox.binding

import com.gtapp.gtmap.device.core.DeviceIdentity
import com.gtapp.gtmap.device.core.DeviceType
import com.gtapp.gtmap.device.tbox.connection.internal.TboxDevice
import java.util.Locale

/** Maps a TBOX response into static module data; online state remains runtime-only. */
object TboxDetailsMapper {
    fun toIdentity(device: TboxDevice): DeviceIdentity {
        val id = device.id.trim().uppercase(Locale.ROOT)
        val sn = device.moduleSn.trim().uppercase(Locale.ROOT)
        val imei = device.imei.trim()
        val hardwareKey = when {
            imei.isNotBlank() -> "TBOX_IMEI:$imei"
            id.isNotBlank() -> "TBOX_ID:$id"
            sn.isNotBlank() -> "TBOX_SN:$sn"
            else -> error("4G/GPS 模块 device has no stable identifier")
        }
        return DeviceIdentity(
            type = DeviceType.TBOX,
            hardwareKey = hardwareKey,
            displayName = device.displayName,
            serialNumber = sn.takeIf { it.isNotBlank() },
            imei = imei.takeIf { it.isNotBlank() },
        ).normalized()
    }

    fun toSnapshot(device: TboxDevice): TboxIdentitySnapshot = TboxIdentitySnapshot(
        identity = toIdentity(device),
        serverDeviceId = device.id.takeIf { it.isNotBlank() },
        latitude = device.latitude,
        longitude = device.longitude,
        locationUpdatedAt = device.locationUpdatedAt,
        hostProductCode = device.hostProductCode,
        hostModelCode = device.hostModelCode,
        hostVersionHigh = device.hostVersionHigh,
        hostVersionLow = device.hostVersionLow,
        hostModuleVersion = device.hostModuleVersion,
        hostFirmware = device.hostFirmware,
        hostIdentityUpdatedAt = device.hostIdentityUpdatedAt,
    )
}

data class TboxIdentitySnapshot(
    val identity: DeviceIdentity,
    val serverDeviceId: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationUpdatedAt: Long? = null,
    val hostProductCode: String? = null,
    val hostModelCode: String? = null,
    val hostVersionHigh: Int? = null,
    val hostVersionLow: Int? = null,
    val hostModuleVersion: Int? = null,
    val hostFirmware: String? = null,
    val hostIdentityUpdatedAt: Long? = null,
)
