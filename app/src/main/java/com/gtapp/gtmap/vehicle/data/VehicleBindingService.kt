/**
 * 车辆与设备模块绑定/解绑服务。
 *
 * 边界：车辆域数据/运行时；设备协议在 device 层。
 */
package com.gtapp.gtmap.vehicle.data

import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.device.tbox.connection.internal.TboxDevice
import com.gtapp.gtmap.vehicle.domain.AddDeviceContext
import com.gtapp.gtmap.vehicle.domain.BindingState
import com.gtapp.gtmap.vehicle.domain.Vehicle
import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import com.gtapp.gtmap.vehicle.domain.VehicleHostIdentity
import com.gtapp.gtmap.vehicle.domain.VehicleModule
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.cloud.CloudModulePayload
import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import java.util.UUID
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** The persisted vehicle affected by a binding operation. */
data class VehicleBindingOutcome(
    val vehicle: Vehicle,
    val createdVehicle: Boolean,
)

/** Converts a verified legacy device result into a Room vehicle/module relation. */
class VehicleBindingService(
    private val repository: RoomVehicleRepository,
    private val cloudRepository: CloudVehicleRepository? = null,
) {
    suspend fun syncBikeLock(accountScope: String, vehicleId: String, device: BikeLockSavedDevice) {
        check(repository.observeVehicle(vehicleId).firstOrNull()?.vehicle?.accountId == accountScope) { "车辆不属于当前账号" }
        val module = repository.findModuleByHardwareKey(accountScope, "BIKE_LOCK:${device.address.trim().uppercase()}") ?: return
        check(module.vehicleId == vehicleId) { "蓝牙车锁不属于当前车辆" }
        device.vehicleModelCode?.trim()?.takeIf { it.isNotEmpty() }?.let { model ->
            repository.updateModuleIdentity(module.id, model, profileKeyForModel(model))
        }
        repository.syncBikeLockDetails(module.id, BikeLockDetailsEntity(
            moduleId = module.id,
            address = device.address,
            profile = device.profile.name,
            vehicleModelCode = device.vehicleModelCode,
            vehicleBrand = device.vehicleBrand,
            vehicleVersion = device.vehicleVersion,
            vehicleHostsUpVersion = device.vehicleHostsUpVersion,
            vehiclePageKey = device.vehiclePageKey,
            vehicleImageAsset = device.vehicleImageAsset,
            systemBonded = device.systemBonded,
            identityConfirmedAt = device.identityConfirmedAt,
            lastSuccessfulConnectionAt = device.lastSuccessfulConnectionAt,
            lastSelectedAt = device.lastSelectedAt,
        ))
    }

    suspend fun syncTbox(accountScope: String, vehicleId: String, device: TboxDevice) {
        check(repository.observeVehicle(vehicleId).firstOrNull()?.vehicle?.accountId == accountScope) { "车辆不属于当前账号" }
        val keys = buildList {
            device.imei.trim().takeIf { it.isNotEmpty() }?.let { add("TBOX_IMEI:$it") }
            device.id.trim().takeIf { it.isNotEmpty() }?.let { add("TBOX_ID:${it.uppercase()}") }
            device.moduleSn.trim().takeIf { it.isNotEmpty() }?.let { add("TBOX_SN:${it.uppercase()}") }
        }
        if (keys.isEmpty()) return
        var module: com.gtapp.gtmap.vehicle.domain.VehicleModule? = null
        for (key in keys) {
            module = repository.findModuleByHardwareKey(accountScope, key)
            if (module != null) break
        }
        val resolvedModule = module ?: return
        check(resolvedModule.vehicleId == vehicleId) { "4G/GPS 模块 不属于当前车辆" }
        device.modelCode?.trim()?.takeIf { it.isNotEmpty() }?.let { model ->
            repository.updateModuleIdentity(resolvedModule.id, model, profileKeyForModel(model))
        }
        repository.syncTboxDetails(
            resolvedModule.id,
            TboxDetailsEntity(
                moduleId = resolvedModule.id,
                serverDeviceId = device.id,
                moduleSn = device.moduleSn.takeIf { it.isNotBlank() },
                imei = device.imei.takeIf { it.isNotBlank() },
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
                statusUpdatedAt = device.statusUpdatedAt,
                statusSource = device.statusSource,
                poweredOn = device.poweredOn,
                doorsLocked = device.doorsLocked,
                tailgateOpen = device.tailgateOpen,            )
        )
    }

    suspend fun syncInstrument(accountScope: String, vehicleId: String, device: RememberedInstrumentDevice) {
        check(repository.observeVehicle(vehicleId).firstOrNull()?.vehicle?.accountId == accountScope) { "车辆不属于当前账号" }
        val module = repository.findModuleByHardwareKey(accountScope, "INSTRUMENT:${device.deviceId.trim().uppercase()}") ?: return
        check(module.vehicleId == vehicleId) { "投屏仪表不属于当前车辆" }
        device.modelCode?.trim()?.takeIf { it.isNotEmpty() }?.let { model ->
            repository.updateModuleIdentity(module.id, model, profileKeyForModel(model))
        }
        repository.syncInstrumentDetails(module.id, InstrumentDetailsEntity(
            moduleId = module.id,
            deviceId = device.deviceId,
            wifiMac = device.wifiMac.takeIf { it.isNotBlank() },
            bleMac = device.bleMac.takeIf { it.isNotBlank() },
            ip = device.ip,
            port = device.port,
            firmwareVersion = null,
            lastSeenAt = device.lastSeenAtMillis,
            modelCode = device.modelCode,
        ))
    }

    suspend fun bindBikeLock(
        accountScope: String,
        context: AddDeviceContext,
        device: BikeLockSavedDevice,
        publishToCloud: Boolean = true,
    ): VehicleBindingOutcome {
        if (context is AddDeviceContext.AttachToVehicle) {
            validateHostCompatibility(context.vehicleId, VehicleHostIdentity.fromBikeLock(device))
        }
        val key = "BIKE_LOCK:${device.address.trim().uppercase()}"
        repository.findModuleByHardwareKey(accountScope, key)?.let { existing ->
            if (context is AddDeviceContext.AttachToVehicle && existing.vehicleId != context.vehicleId) {
                throw VehicleBindingException("该蓝牙车锁已绑定到当前账号的其他车辆，不能重复添加")
            }
            val profileKey = device.vehicleModelCode?.let(::profileKeyForModel)
            if (device.vehicleModelCode != null || profileKey != null) {
                repository.updateModuleIdentity(existing.id, device.vehicleModelCode, profileKey)
            }
            // The module already owns a local vehicle relation. Keep this
            // operation idempotent and let the normal cloud sync publish it;
            // never create a second cloud vehicle for the same hardware.
            return existingBindingOutcome(existing.vehicleId)
        }
        val details = BikeLockDetailsEntity(
            moduleId = "pending",
            address = device.address,
            profile = device.profile.name,
            vehicleModelCode = device.vehicleModelCode,
            vehicleBrand = device.vehicleBrand,
            vehicleVersion = device.vehicleVersion,
            vehicleHostsUpVersion = device.vehicleHostsUpVersion,
            vehiclePageKey = device.vehiclePageKey,
            vehicleImageAsset = device.vehicleImageAsset,
            systemBonded = device.systemBonded,
            identityConfirmedAt = device.identityConfirmedAt,
            lastSuccessfulConnectionAt = device.lastSuccessfulConnectionAt,
            lastSelectedAt = device.lastSelectedAt,
        )
        return bind(
            accountScope,
            context,
            VehicleModuleType.BIKE_LOCK,
            key,
            device.name,
            device.vehicleModelCode,
            ModuleDetails.BikeLock(details),
            profileKey = device.vehicleModelCode?.let(::profileKeyForModel),
            publishToCloud = publishToCloud,
        )
    }

    suspend fun bindTbox(
        accountScope: String,
        context: AddDeviceContext,
        device: TboxDevice,
        publishToCloud: Boolean = true,
    ): VehicleBindingOutcome = withContext(Dispatchers.IO) {
        withTimeout(20_000L) {
            bindTboxInternal(accountScope, context, device, publishToCloud)
        }
    }

    private suspend fun bindTboxInternal(
        accountScope: String,
        context: AddDeviceContext,
        device: TboxDevice,
        publishToCloud: Boolean = true,
    ): VehicleBindingOutcome {
        // TBOX is server-owned hardware. A local garage scope can survive logout,
        // but it must not be used to create a new TBOX relation without auth.
        if (!publishToCloud || accountScope == VehicleIdentity.GUEST_ACCOUNT_ID) {
            throw VehicleBindingException("绑定 4G/GPS 模块 前需要先注册或登录账号")
        }
        val cloud = cloudRepository
            ?: throw VehicleBindingException("4G/GPS 模块 云端绑定服务不可用")
        val keys = buildList {
            device.imei.trim().takeIf { it.isNotEmpty() }?.let { add("TBOX_IMEI:$it") }
            device.id.trim().takeIf { it.isNotEmpty() }?.let { add("TBOX_ID:${it.uppercase()}") }
            device.moduleSn.trim().takeIf { it.isNotEmpty() }?.let { add("TBOX_SN:${it.uppercase()}") }
        }
        val key = keys.firstOrNull()
            ?: throw VehicleBindingException("4G/GPS 模块 缺少有效设备标识")
        val targetVehicleId = (context as? AddDeviceContext.AttachToVehicle)?.vehicleId
        if (targetVehicleId != null) {
            validateHostCompatibility(targetVehicleId, VehicleHostIdentity.fromTbox(device))
        }
        val payload = buildTboxPayload(key, device)

        // 已有本地模块：同容器/车库添加 → 幂等；容器内添加但模块落在别的容器 → 迁移（仅限单模块容器）。
        val existingModule = findTboxModule(accountScope, keys)
        if (existingModule != null) {
            if (targetVehicleId == null || existingModule.vehicleId == targetVehicleId) {
                syncTboxAndEnsurePersisted(accountScope, cloud, keys)
                return existingBindingOutcome(existingModule.vehicleId)
            }
            val moved = tryMoveTboxToContainer(accountScope, cloud, keys, payload, existingModule, targetVehicleId)
            if (moved != null) return existingBindingOutcome(targetVehicleId)
            throw VehicleBindingException("该 4G/GPS 模块 已绑定到当前账号的其他车辆，不能重复添加")
        }

        return when (context) {
            AddDeviceContext.CreateVehicle -> {
                cloud.createVehicleWithModule(accountScope, payload).getOrThrow()
                cloud.sync(accountScope).getOrThrow()
                val synced = findTboxModule(accountScope, keys)
                    ?: throw VehicleBindingException("4G/GPS 模块 云端建档后未取得服务器模块标识")
                if (synced.serverModuleId.isNullOrBlank()) {
                    throw VehicleBindingException("4G/GPS 模块 云端绑定未完成，请确认设备未被其他账号绑定")
                }
                existingBindingOutcome(synced.vehicleId)
            }

            is AddDeviceContext.AttachToVehicle -> {
                // 关键顺序：**先 attach 到当前容器，再 sync**。
                // 旧实现先 sync，会让服务端快照为"已绑定账号但尚无容器归属"的 TBOX 自动造一个容器，
                // 随后 precreated 分支直接返回那个新容器、跳过 attach —— 这就是"扫码绑定 TBOX 多出一个容器"的 BUG。
                val targetServerVehicleId = resolveTargetServerVehicleId(accountScope, cloud, context.vehicleId)
                cloud.attachModule(accountScope, targetServerVehicleId, payload).getOrThrow()
                cloud.sync(accountScope).getOrThrow()
                var synced = findTboxModule(accountScope, keys)
                    ?: throw VehicleBindingException("4G/GPS 模块 云端绑定未完成，请确认设备未被其他账号绑定")
                if (synced.vehicleId != context.vehicleId) {
                    // 历史数据/并发竞态：服务端已把模块挂到别的（单模块）容器 → 迁移到当前容器。
                    synced = tryMoveTboxToContainer(accountScope, cloud, keys, payload, synced, context.vehicleId)
                        ?: throw VehicleBindingException("该 4G/GPS 模块 已被云端挂到其他车辆，无法添加到当前车辆")
                }
                if (synced.serverModuleId.isNullOrBlank()) {
                    throw VehicleBindingException("4G/GPS 模块 云端绑定未完成，请确认设备未被其他账号绑定")
                }
                existingBindingOutcome(context.vehicleId)
            }
        }
    }

    private suspend fun findTboxModule(accountScope: String, keys: List<String>): VehicleModule? =
        keys.firstNotNullOfOrNull { repository.findModuleByHardwareKey(accountScope, it) }

    private suspend fun syncTboxAndEnsurePersisted(
        accountScope: String,
        cloud: CloudVehicleRepository,
        keys: List<String>,
    ) {
        cloud.sync(accountScope).getOrThrow()
        val module = findTboxModule(accountScope, keys)
            ?: throw VehicleBindingException("4G/GPS 模块 云端绑定未完成，请确认设备未被其他账号绑定")
        if (module.serverModuleId.isNullOrBlank()) {
            throw VehicleBindingException("4G/GPS 模块 云端绑定未完成，请确认设备未被其他账号绑定")
        }
    }

    private suspend fun resolveTargetServerVehicleId(
        accountScope: String,
        cloud: CloudVehicleRepository,
        vehicleId: String,
    ): String {
        repository.vehicleForId(vehicleId)?.serverVehicleId?.takeIf { it.isNotBlank() }?.let { return it }
        cloud.sync(accountScope).getOrThrow()
        return repository.vehicleForId(vehicleId)?.serverVehicleId?.takeIf { it.isNotBlank() }
            ?: throw VehicleBindingException("当前车辆尚未同步到云端，请刷新后重试")
    }

    /**
     * 把已存在的 TBOX 模块迁移到目标容器（仅当源容器"只有这一个模块"时允许，
     * 避免破坏用户已有的多设备容器）。步骤：远端摘除模块 → 删源空容器 → 本地删空容器 → attach 到目标 → sync。
     */
    private suspend fun tryMoveTboxToContainer(
        accountScope: String,
        cloud: CloudVehicleRepository,
        keys: List<String>,
        payload: CloudModulePayload,
        module: VehicleModule,
        targetVehicleId: String,
    ): VehicleModule? {
        val sourceAggregate = repository.observeVehicle(module.vehicleId).firstOrNull() ?: return null
        if (sourceAggregate.modules.size != 1) return null
        if (sourceAggregate.vehicle.accountId != accountScope) return null
        val sourceServerVehicleId = sourceAggregate.vehicle.serverVehicleId?.takeIf { it.isNotBlank() }
        val targetServerVehicleId = resolveTargetServerVehicleId(accountScope, cloud, targetVehicleId)
        val serverModuleId = module.serverModuleId?.takeIf { it.isNotBlank() }

        if (sourceServerVehicleId != null && serverModuleId != null) {
            cloud.detachModuleRemote(accountScope, sourceServerVehicleId, serverModuleId).getOrThrow()
        }
        if (sourceServerVehicleId != null) {
            // 源容器此时已无模块：远端删除空容器（服务端只会解绑容器内剩余的 TBOX，本容器已空）。
            cloud.deleteVehicleRemote(accountScope, sourceServerVehicleId).getOrThrow()
        }
        repository.detachModuleAndDeleteIfEmpty(module.vehicleId, module.id)
        cloud.attachModule(accountScope, targetServerVehicleId, payload).getOrThrow()
        cloud.sync(accountScope).getOrThrow()
        return findTboxModule(accountScope, keys)
    }

    private fun buildTboxPayload(key: String, device: TboxDevice): CloudModulePayload {
        val detailsJson = JSONObject().apply {
            put("serverDeviceId", device.id)
            device.moduleSn.takeIf { it.isNotBlank() }?.let { put("moduleSn", it) }
            device.imei.takeIf { it.isNotBlank() }?.let { put("imei", it) }
            put("latitude", device.latitude)
            put("longitude", device.longitude)
            put("locationUpdatedAt", device.locationUpdatedAt)
            device.hostProductCode?.let { put("hostProductCode", it) }
            device.hostModelCode?.let { put("hostModelCode", it) }
            device.hostVersionHigh?.let { put("hostVersionHigh", it) }
            device.hostVersionLow?.let { put("hostVersionLow", it) }
            device.hostModuleVersion?.let { put("hostModuleVersion", it) }
            device.hostFirmware?.let { put("hostFirmware", it) }
            device.hostIdentityUpdatedAt?.let { put("hostIdentityUpdatedAt", it) }
        }
        return CloudModulePayload(
            type = VehicleModuleType.TBOX,
            hardwareKey = key,
            displayName = device.displayName,
            modelCode = device.modelCode,
            moduleSn = device.moduleSn.takeIf { it.isNotBlank() },
            imei = device.imei.takeIf { it.isNotBlank() },
            details = detailsJson,
        )
    }

    /** Detaches only the TBOX module owned by the explicit vehicle. */
    suspend fun unbindTbox(
        accountScope: String,
        vehicleId: String,
        moduleId: String,
        publishToCloud: Boolean,
    ): Boolean {
        val aggregate = repository.observeVehicle(vehicleId).firstOrNull()
            ?: throw VehicleBindingException("未找到当前车辆")
        if (aggregate.vehicle.accountId != accountScope) {
            throw VehicleBindingException("车辆不属于当前账号")
        }
        val module = aggregate.modules.firstOrNull {
            it.id == moduleId && it.type == VehicleModuleType.TBOX
        } ?: throw VehicleBindingException("当前车辆未绑定 4G/GPS 模块")

        return detachAndPruneEmptyVehicle(accountScope, aggregate, module, publishToCloud)
    }

    suspend fun bindInstrument(
        accountScope: String,
        context: AddDeviceContext,
        device: RememberedInstrumentDevice,
        publishToCloud: Boolean = true,
    ): VehicleBindingOutcome {
        val key = "INSTRUMENT:${device.deviceId.trim().uppercase()}"
        repository.findModuleByHardwareKey(accountScope, key)?.let { existing ->
            if (context is AddDeviceContext.AttachToVehicle && existing.vehicleId != context.vehicleId) {
                throw VehicleBindingException("该投屏仪表已绑定到当前账号的其他车辆，不能重复添加")
            }
            // Existing local relations are authoritative until the next sync.
            return existingBindingOutcome(existing.vehicleId)
        }
        val details = InstrumentDetailsEntity(
            moduleId = "pending",
            deviceId = device.deviceId,
            wifiMac = device.wifiMac.takeIf { it.isNotBlank() },
            bleMac = device.bleMac.takeIf { it.isNotBlank() },
            ip = device.ip,
            port = device.port,
            firmwareVersion = null,
            lastSeenAt = device.lastSeenAtMillis,
            modelCode = device.modelCode,
        )
        return bind(
            accountScope,
            context,
            VehicleModuleType.INSTRUMENT,
            key,
            device.deviceId,
            device.modelCode,
            ModuleDetails.Instrument(details),
            publishToCloud = publishToCloud,
        )
    }

    /** Detaches only the instrument module owned by the explicit vehicle. */
    suspend fun unbindInstrument(
        accountScope: String,
        vehicleId: String,
        moduleId: String,
        publishToCloud: Boolean,
    ): Boolean {
        val aggregate = repository.observeVehicle(vehicleId).firstOrNull()
            ?: throw VehicleBindingException("未找到当前车辆")
        if (aggregate.vehicle.accountId != accountScope) {
            throw VehicleBindingException("车辆不属于当前账号")
        }
        val module = aggregate.modules.firstOrNull {
            it.id == moduleId && it.type == VehicleModuleType.INSTRUMENT
        } ?: throw VehicleBindingException("当前车辆未绑定投屏仪表")

        return detachAndPruneEmptyVehicle(accountScope, aggregate, module, publishToCloud)
    }

    private suspend fun bind(
        accountScope: String,
        context: AddDeviceContext,
        type: VehicleModuleType,
        hardwareKey: String,
        displayName: String?,
        modelCode: String?,
        details: ModuleDetails,
        profileKey: String? = null,
        publishToCloud: Boolean = true,
    ): VehicleBindingOutcome = withContext(Dispatchers.IO) {
        withTimeout(20_000L) {
            bindInternal(accountScope, context, type, hardwareKey, displayName, modelCode, details, profileKey, publishToCloud)
        }
    }

    private suspend fun bindInternal(
        accountScope: String,
        context: AddDeviceContext,
        type: VehicleModuleType,
        hardwareKey: String,
        displayName: String?,
        modelCode: String?,
        details: ModuleDetails,
        profileKey: String? = null,
        publishToCloud: Boolean = true,
    ): VehicleBindingOutcome {
        val moduleId = UUID.randomUUID().toString()
        val outcome = when (context) {
            AddDeviceContext.CreateVehicle -> VehicleBindingOutcome(
                vehicle = repository.createVehicleWithModule(
                    accountId = accountScope,
                    moduleFactory = { vehicleId ->
                        VehicleModule(
                            moduleId,
                            vehicleId,
                            type,
                            hardwareKey,
                            displayName,
                            modelCode,
                            BindingState.BOUND,
                        )
                    },
                    details = details,
                    profileKey = profileKey,
                    selectCreatedVehicle = true,
                ),
                createdVehicle = true,
            )
            is AddDeviceContext.AttachToVehicle -> {
                repository.attachModuleWithDetails(
                    context.vehicleId,
                    VehicleModule(moduleId, context.vehicleId, type, hardwareKey, displayName, modelCode, BindingState.BOUND),
                    details
                )
                existingBindingOutcome(context.vehicleId)
            }
        }
        // Local bindings stay immediately usable, but a TBOX vehicle cannot
        // issue commands until the server has persisted the module relation.
        if (publishToCloud && accountScope != VehicleIdentity.GUEST_ACCOUNT_ID && cloudRepository != null) {
            val syncResult = cloudRepository.sync(accountScope)
            if (type == VehicleModuleType.TBOX) {
                val persisted = syncResult.isSuccess &&
                    repository.findModuleByHardwareKey(accountScope, hardwareKey)?.serverModuleId?.isNotBlank() == true
                if (!persisted) {
                    repository.detachModuleAndDeleteIfEmpty(outcome.vehicle.id, moduleId)
                    throw VehicleBindingException(syncResult.exceptionOrNull()?.message ?: "4G/GPS 模块 云端绑定未完成，请确认设备未被其他账号绑定")
                }
            }
        }
        return outcome
    }

    private suspend fun existingBindingOutcome(vehicleId: String): VehicleBindingOutcome {
        val vehicle = repository.observeVehicle(vehicleId).firstOrNull()?.vehicle
            ?: throw VehicleBindingException("未找到已绑定车辆")
        return VehicleBindingOutcome(vehicle, createdVehicle = false)
    }

    /**
     * Unbinding is a vehicle-container operation, not a UI concern. Remote
     * relations are removed first; then Room atomically removes the module and
     * destroys an empty container. A final sync reconciles remaining local data.
     */
    private suspend fun detachAndPruneEmptyVehicle(
        accountScope: String,
        aggregate: com.gtapp.gtmap.vehicle.domain.VehicleAggregate,
        module: VehicleModule,
        publishToCloud: Boolean,
    ): Boolean {
        val cloud = cloudRepository
        val cloudEnabled = publishToCloud && accountScope != VehicleIdentity.GUEST_ACCOUNT_ID && cloud != null
        val serverVehicleId = aggregate.vehicle.serverVehicleId
        val serverModuleId = module.serverModuleId
        if (cloudEnabled && serverVehicleId != null && serverModuleId != null) {
            // Unbind is intentionally idempotent. The local relation is the
            // user's immediate source of truth; a 404, timeout, or duplicate
            // remote response is reconciled by the following sync instead of
            // being surfaced as a false unbind failure.
            if (aggregate.modules.size == 1) {
                cloud.deleteVehicleRemote(accountScope, serverVehicleId)
            } else {
                cloud.detachModuleRemote(accountScope, serverVehicleId, serverModuleId)
            }
        }

        // This transaction also clears the selected-vehicle row when the last
        // module is removed, so the garage immediately stops observing the car.
        val vehicleDeleted = repository.detachModuleAndDeleteIfEmpty(aggregate.vehicle.id, module.id)

        // Local unbinding is already committed. Cloud sync is a follow-up
        // reconciliation step and must not turn a successful local operation
        // into a false failure during a transient network outage.
        if (cloudEnabled) {
            cloud!!.sync(accountScope)
        }
        return vehicleDeleted
    }

    private fun profileKeyForModel(modelCode: String): String =
        if (modelCode.equals("DW01", ignoreCase = true)) "DW01A" else modelCode.uppercase()

    private suspend fun validateHostCompatibility(
        vehicleId: String,
        candidate: VehicleHostIdentity,
    ) {
        if (!candidate.isKnown) return
        val conflicting = repository.hostIdentitiesForVehicle(vehicleId)
            .firstOrNull { it.isKnown && it.conflictsWith(candidate) }
            ?: return
        throw VehicleBindingException("现在你配对的设备与最早配对的设备的主机版本不一致")
    }
}
