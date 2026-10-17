package com.gtapp.gtmap.vehicle.data

import com.gtapp.gtmap.device.core.DeviceBindingRecord
import com.gtapp.gtmap.device.core.DeviceBindingResult
import com.gtapp.gtmap.device.core.DeviceBindingSource
import com.gtapp.gtmap.device.core.DeviceBindingTarget
import com.gtapp.gtmap.device.core.DeviceError
import com.gtapp.gtmap.device.core.DeviceErrorCode
import com.gtapp.gtmap.device.core.DeviceIdentity
import com.gtapp.gtmap.device.core.DeviceModulePayload
import com.gtapp.gtmap.device.core.DevicePairingResult
import com.gtapp.gtmap.device.core.DeviceType
import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import com.gtapp.gtmap.vehicle.domain.BindingState
import com.gtapp.gtmap.vehicle.domain.VehicleModule
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import kotlinx.coroutines.flow.firstOrNull
import com.gtapp.gtmap.vehicle.data.BikeLockDetailsEntity
import com.gtapp.gtmap.vehicle.data.InstrumentDetailsEntity
import com.gtapp.gtmap.vehicle.data.TboxDetailsEntity
import java.util.UUID

/** Shared binding implementation used by the three product-specific ports. */
class VehicleDeviceBindingAdapter(
    private val type: DeviceType,
    private val repository: RoomVehicleRepository,
    private val cloudRepository: CloudVehicleRepository? = null,
) : DeviceBindingSource {
    override val deviceType: DeviceType = type

    override suspend fun toModulePayload(result: DevicePairingResult): Result<DeviceModulePayload> = runCatching {
        val identity = when (result) {
            is DevicePairingResult.Success -> result.identity
            is DevicePairingResult.AlreadyPaired -> result.identity
            is DevicePairingResult.Failed -> throw IllegalStateException(result.error.message)
            DevicePairingResult.Cancelled -> throw IllegalStateException("设备配对已取消")
        }.normalized()
        require(identity.type == type) { "设备类型与绑定端口不匹配" }
        DeviceModulePayload(identity = identity)
    }

    override suspend fun bind(
        target: DeviceBindingTarget,
        payload: DeviceModulePayload,
    ): DeviceBindingResult {
        val identity = payload.identity.normalized()
        if (identity.type != type) return failed(identity, DeviceErrorCode.DEVICE_UNSUPPORTED, "设备类型不匹配")
        if (type == DeviceType.TBOX && target.accountId == VehicleIdentity.GUEST_ACCOUNT_ID) {
            return failed(identity, DeviceErrorCode.AUTH_REQUIRED, "绑定 TBOX 前需要先注册或登录账号")
        }
        val existing = repository.findModuleByHardwareKey(target.accountId, identity.hardwareKey)
        if (existing != null) {
            val sameTarget = target is DeviceBindingTarget.AttachToVehicle && existing.vehicleId == target.vehicleId
            if (sameTarget) return recordResult(target.accountId, existing, identity, already = true)
            return DeviceBindingResult.Conflict(
                identity = identity,
                owningVehicleId = existing.vehicleId,
                error = DeviceError(DeviceErrorCode.BOUND_TO_OTHER_VEHICLE, "设备已绑定到其他车辆"),
            )
        }
        return runCatching {
            val moduleId = UUID.randomUUID().toString()
            val details = payload.toModuleDetails(moduleId)
            val attachedVehicleId = when (target) {
                is DeviceBindingTarget.CreateVehicle -> repository.createVehicleWithModule(
                    target.accountId,
                    moduleFactory = { vehicleId ->
                        VehicleModule(moduleId, vehicleId, type.toDomainType(), identity.hardwareKey, payload.displayName, payload.modelCode, BindingState.BOUND)
                    }, details = details,
                ).id
                is DeviceBindingTarget.AttachToVehicle -> {
                    val aggregate = repository.observeVehicle(target.vehicleId).firstOrNull()
                        ?: throw IllegalArgumentException("车辆不存在")
                    check(aggregate.vehicle.accountId == target.accountId) { "车辆不属于当前账号" }
                    repository.attachModuleWithDetails(
                        target.vehicleId,
                        VehicleModule(moduleId, target.vehicleId, type.toDomainType(), identity.hardwareKey, payload.displayName, payload.modelCode, BindingState.BOUND),
                        details,
                    )
                    target.vehicleId
                }
            }
            val bound = repository.observeVehicle(attachedVehicleId).firstOrNull()?.modules?.firstOrNull { it.hardwareKey == identity.hardwareKey }
                ?: throw IllegalStateException("绑定后无法读取模块")
            if (target.accountId != VehicleIdentity.GUEST_ACCOUNT_ID && cloudRepository != null) {
                cloudRepository.sync(target.accountId)
            }
            recordResult(target.accountId, bound, identity, already = false)
        }.getOrElse { error -> failed(identity, DeviceErrorCode.SERVER_REJECTED, error.message ?: "设备绑定失败") }
    }

    override suspend fun unbind(target: DeviceBindingTarget, identity: DeviceIdentity): DeviceBindingResult {
        val normalized = identity.normalized()
        val aggregate = when (target) {
            is DeviceBindingTarget.CreateVehicle -> null
            is DeviceBindingTarget.AttachToVehicle -> repository.observeVehicle(target.vehicleId).firstOrNull()
        } ?: return failed(normalized, DeviceErrorCode.DEVICE_NOT_FOUND, "车辆不存在")
        val module = aggregate.modules.firstOrNull { it.hardwareKey == normalized.hardwareKey }
            ?: return failed(normalized, DeviceErrorCode.DEVICE_NOT_FOUND, "设备不属于当前车辆")
        return runCatching {
            val serverVehicleId = aggregate.vehicle.serverVehicleId
            val serverModuleId = module.serverModuleId
            val cloudEnabled = target.accountId != VehicleIdentity.GUEST_ACCOUNT_ID && cloudRepository != null
            if (cloudEnabled && serverVehicleId != null && serverModuleId != null) {
                if (aggregate.modules.size == 1) {
                    cloudRepository.deleteVehicleRemote(target.accountId, serverVehicleId)
                } else {
                    cloudRepository.detachModuleRemote(target.accountId, serverVehicleId, serverModuleId)
                }
            }
            repository.detachModuleAndDeleteIfEmpty(module.vehicleId, module.id)
            // Local removal is already committed; keep sync outages from
            // being surfaced as an unbind failure.
            if (cloudEnabled) cloudRepository!!.sync(target.accountId)
            DeviceBindingResult.Bound(DeviceBindingRecord(target.accountId, module.vehicleId, module.id, normalized, serverModuleId, System.currentTimeMillis()))
        }.getOrElse { failed(normalized, DeviceErrorCode.SERVER_REJECTED, it.message ?: "解绑失败") }
    }

    private fun recordResult(accountId: String, module: VehicleModule, identity: DeviceIdentity, already: Boolean): DeviceBindingResult {
        val record = DeviceBindingRecord(accountId, module.vehicleId, module.id, identity, module.serverModuleId, System.currentTimeMillis())
        return if (already) DeviceBindingResult.AlreadyBound(record) else DeviceBindingResult.Bound(record)
    }

    private suspend fun findModuleForAccount(accountId: String, hardwareKey: String): VehicleModule? {
        val vehicles = repository.observeVehicles(accountId).firstOrNull().orEmpty()
        for (vehicle in vehicles) {
            val module = repository.observeVehicle(vehicle.id).firstOrNull()?.modules
                ?.firstOrNull { it.hardwareKey == hardwareKey }
            if (module != null) return module
        }
        return null
    }

    private fun failed(identity: DeviceIdentity, code: DeviceErrorCode, message: String) =
        DeviceBindingResult.Failed(identity, DeviceError(code, message))

    private fun DeviceType.toDomainType() = when (this) {
        DeviceType.BIKE_LOCK -> VehicleModuleType.BIKE_LOCK
        DeviceType.TBOX -> VehicleModuleType.TBOX
        DeviceType.INSTRUMENT -> VehicleModuleType.INSTRUMENT
        else -> error("unsupported device type")
    }

    private fun DeviceModulePayload.toModuleDetails(moduleId: String): ModuleDetails? = when (type) {
        DeviceType.BIKE_LOCK -> ModuleDetails.BikeLock(BikeLockDetailsEntity(
            moduleId, attributes["address"] ?: identity.macAddress.orEmpty(), attributes["profile"] ?: "UNSUPPORTED",
            attributes["vehicleBrand"], attributes["vehicleVersion"]?.toIntOrNull(), attributes["vehicleHostsUpVersion"]?.toIntOrNull(),
            attributes["vehiclePageKey"], attributes["vehicleImageAsset"], attributes["systemBonded"]?.toBoolean() ?: false,
            vehicleModelCode = attributes["vehicleModelCode"],
        ))
        DeviceType.TBOX -> ModuleDetails.Tbox(TboxDetailsEntity(
            moduleId, attributes["serverDeviceId"] ?: identity.hardwareKey.substringAfter(":", ""),
            serialNumber, imei,
        ))
        DeviceType.INSTRUMENT -> ModuleDetails.Instrument(InstrumentDetailsEntity(
            moduleId, attributes["deviceId"] ?: identity.hardwareKey.substringAfter(":", ""),
            attributes["wifiMac"], attributes["bleMac"], attributes["ip"], attributes["port"]?.toIntOrNull(), attributes["firmwareVersion"]?.toIntOrNull(),
            modelCode = attributes["modelCode"],
        ))
        else -> null
    }
}
