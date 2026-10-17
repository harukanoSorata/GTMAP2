/**
 * 车锁静态身份/详情映射。
 *
 * 边界：车锁设备域；禁止与仪表/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.bikelock.binding

import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.core.DeviceIdentity
import com.gtapp.gtmap.device.core.DeviceType
import java.util.Locale

/** Maps legacy BLE records to static data without opening a connection or writing storage. */
object BikeLockDetailsMapper {
    fun toIdentity(device: BikeLockSavedDevice): DeviceIdentity {
        val address = device.address.trim().uppercase(Locale.ROOT)
        require(address.isNotBlank()) { "bike-lock address must not be blank" }
        return DeviceIdentity(
            type = DeviceType.BIKE_LOCK,
            hardwareKey = "BIKE_LOCK:$address",
            displayName = device.name,
            modelCode = device.vehicleModelCode,
            macAddress = address,
        ).normalized()
    }

    fun toSnapshot(device: BikeLockSavedDevice): BikeLockIdentitySnapshot =
        BikeLockIdentitySnapshot(
            identity = toIdentity(device),
            profile = device.profile.name,
            vehicleBrand = device.vehicleBrand,
            vehicleVersion = device.vehicleVersion,
            hostsUpVersion = device.vehicleHostsUpVersion,
            confirmedAtMillis = device.identityConfirmedAt,
        )
}

data class BikeLockIdentitySnapshot(
    val identity: DeviceIdentity,
    val profile: String,
    val vehicleBrand: String? = null,
    val vehicleVersion: Int? = null,
    val hostsUpVersion: Int? = null,
    val confirmedAtMillis: Long = 0L,
)
