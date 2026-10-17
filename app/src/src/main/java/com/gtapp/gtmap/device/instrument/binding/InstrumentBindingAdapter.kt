package com.gtapp.gtmap.device.instrument.binding

import android.content.Context
import com.gtapp.gtmap.device.core.DeviceType
import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import com.gtapp.gtmap.vehicle.data.RoomVehicleRepository
import com.gtapp.gtmap.vehicle.data.VehicleDatabaseProvider
import com.gtapp.gtmap.vehicle.data.VehicleDeviceBindingAdapter
import com.gtapp.gtmap.device.core.*

class InstrumentBindingAdapter(
    context: Context,
    repository: RoomVehicleRepository = VehicleDatabaseProvider.repository(context),
    cloud: CloudVehicleRepository? = null,
) : InstrumentBindingPort {
    private val delegate = VehicleDeviceBindingAdapter(DeviceType.INSTRUMENT, repository, cloud)
    override val deviceType get() = delegate.deviceType
    override suspend fun toModulePayload(result: DevicePairingResult) = delegate.toModulePayload(result)
    override suspend fun bind(target: DeviceBindingTarget, payload: DeviceModulePayload) = delegate.bind(target, payload)
    override suspend fun unbind(target: DeviceBindingTarget, identity: DeviceIdentity) = delegate.unbind(target, identity)
}
