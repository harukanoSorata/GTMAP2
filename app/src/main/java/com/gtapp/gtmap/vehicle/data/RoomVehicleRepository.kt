/**
 * Room 车辆仓储与同步协调。
 *
 * 边界：车辆域数据/运行时；设备协议在 device 层。
 */
package com.gtapp.gtmap.vehicle.data

import androidx.room.withTransaction
import com.gtapp.gtmap.vehicle.domain.Vehicle
import com.gtapp.gtmap.vehicle.domain.VehicleAggregate
import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import com.gtapp.gtmap.vehicle.domain.VehicleHostIdentity
import com.gtapp.gtmap.vehicle.domain.VehicleModule
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.domain.VehicleRepository
import com.gtapp.gtmap.vehicle.domain.InstrumentConnectionHint
import com.gtapp.gtmap.vehicle.domain.TboxModuleSnapshot
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import org.json.JSONObject

class VehicleBindingException(message: String) : IllegalStateException(message)

sealed interface ModuleDetails {
    data class BikeLock(val value: BikeLockDetailsEntity) : ModuleDetails
    data class Tbox(val value: TboxDetailsEntity) : ModuleDetails
    data class Instrument(val value: InstrumentDetailsEntity) : ModuleDetails
}

class RoomVehicleRepository(private val database: VehicleDatabase) : VehicleRepository {
    private val dao = database.vehicleDao()

    override suspend fun instrumentConnectionHint(moduleId: String): InstrumentConnectionHint? =
        dao.loadInstrumentDetails(moduleId)?.let { details ->
            InstrumentConnectionHint(
                deviceId = details.deviceId,
                wifiMac = details.wifiMac.orEmpty(),
                bleMac = details.bleMac.orEmpty(),
                ip = details.ip.orEmpty(),
                port = details.port ?: 0,
                lastSeenAt = details.lastSeenAt,
            )
        }

    override suspend fun tboxServerDeviceId(moduleId: String): String? =
        dao.loadTboxDetails(moduleId)?.serverDeviceId?.trim()?.takeIf { it.isNotEmpty() }

    override suspend fun tboxSnapshot(moduleId: String): TboxModuleSnapshot? =
        dao.loadTboxDetails(moduleId)?.let { details ->
            TboxModuleSnapshot(
                serverDeviceId = details.serverDeviceId,
                moduleSn = details.moduleSn,
                imei = details.imei,
                latitude = details.latitude,
                longitude = details.longitude,
                locationUpdatedAt = details.locationUpdatedAt,
                hostProductCode = details.hostProductCode,
                hostModelCode = details.hostModelCode,
                hostVersionHigh = details.hostVersionHigh,
                hostVersionLow = details.hostVersionLow,
                hostModuleVersion = details.hostModuleVersion,
                hostFirmware = details.hostFirmware,
                hostIdentityUpdatedAt = details.hostIdentityUpdatedAt,
                statusUpdatedAt = details.statusUpdatedAt,
                statusSource = details.statusSource,
                poweredOn = details.poweredOn,
                doorsLocked = details.doorsLocked,
                tailgateOpen = details.tailgateOpen,
            )
        }

    suspend fun hostIdentityForModule(moduleId: String): VehicleHostIdentity? {
        val module = dao.findModuleById(moduleId) ?: return null
        return when (module.type) {
            VehicleModuleType.BIKE_LOCK -> dao.loadBikeLockDetails(moduleId)?.let { details ->
                VehicleHostIdentity(
                    brand = details.vehicleBrand,
                    modelCode = details.vehicleModelCode,
                    versionHigh = details.vehicleVersion,
                    versionLow = null,
                    moduleVersion = details.vehicleHostsUpVersion,
                )
            }
            VehicleModuleType.TBOX -> dao.loadTboxDetails(moduleId)?.let { details ->
                VehicleHostIdentity(
                    brand = details.hostProductCode,
                    modelCode = details.hostModelCode,
                    versionHigh = details.hostVersionHigh,
                    versionLow = details.hostVersionLow,
                    moduleVersion = details.hostModuleVersion,
                )
            }
            VehicleModuleType.INSTRUMENT -> null
        }
    }

    suspend fun hostIdentitiesForVehicle(vehicleId: String): List<VehicleHostIdentity> =
        dao.loadModules(vehicleId)
            .sortedBy { it.createdAt }
            .mapNotNull { module -> hostIdentityForModule(module.id) }

    override fun observeVehicles(accountId: String): Flow<List<Vehicle>> {
        val normalizedAccountId = VehicleIdentity.requireAccountId(accountId)
        return dao.observeVehicles(normalizedAccountId).map { list -> list.map { it.toDomain() } }
    }

    override fun observeVehicle(vehicleId: String): Flow<VehicleAggregate?> =
        dao.observeVehicle(vehicleId).flatMapLatest { vehicle ->
            if (vehicle == null) flowOf(null)
            else dao.observeModules(vehicleId).map { modules ->
                VehicleAggregate(vehicle.toDomain(), modules.map { it.toDomain() })
            }
        }

    override suspend fun createVehicle(accountId: String): Vehicle {
        val normalizedAccountId = VehicleIdentity.requireAccountId(accountId)
        return database.withTransaction {
            val now = System.currentTimeMillis()
            val entity = VehicleEntity(
                id = UUID.randomUUID().toString(),
                accountId = normalizedAccountId,
                displayCode = VehicleIdentity.displayCodeForOrdinal(dao.nextDisplayOrdinal(normalizedAccountId)),
                createdAt = now,
                updatedAt = now,
            )
            dao.insertVehicle(entity)
            if (dao.loadSelectedVehicle(normalizedAccountId) == null) {
                dao.upsertSelectedVehicle(SelectedVehicleEntity(normalizedAccountId, entity.id, now))
                dao.updateVehicleLastUsed(entity.id, now, now)
            }
            entity.toDomain()
        }
    }

    override suspend fun renameVehicle(vehicleId: String, displayName: String?) {
        val normalizedName = displayName?.trim()?.takeIf { it.isNotEmpty() }
        require(normalizedName == null || normalizedName.length <= 24) { "车辆名称不能超过 24 个字符" }
        database.withTransaction {
            check(dao.loadVehicle(vehicleId) != null) { "vehicle does not exist" }
            dao.updateVehicleDisplayName(vehicleId, normalizedName, System.currentTimeMillis())
        }
    }

    override suspend fun attachModule(vehicleId: String, module: VehicleModule) {
        attachModuleWithDetails(vehicleId, module, null)
    }

    suspend fun attachModuleWithDetails(vehicleId: String, module: VehicleModule, details: ModuleDetails?) {
        require(vehicleId == module.vehicleId) { "module vehicleId does not match target vehicle" }
        val hardwareKey = VehicleIdentity.normalizeHardwareKey(module.hardwareKey)
        require(hardwareKey.isNotEmpty()) { "hardwareKey must not be blank" }
        database.withTransaction {
            check(dao.loadVehicle(vehicleId) != null) { "vehicle does not exist" }
            val accountId = dao.loadVehicle(vehicleId)?.accountId
                ?: throw IllegalArgumentException("vehicle does not exist")
            dao.findModuleByHardwareKeyForAccount(accountId, hardwareKey)?.let { existing ->
                if (existing.id != module.id) {
                    throw VehicleBindingException("hardware is already bound to another vehicle")
                }
            }
            dao.findModuleByVehicleAndType(vehicleId, module.type)?.let { existing ->
                if (existing.id != module.id) {
                    throw VehicleBindingException("vehicle already has a module of this type")
                }
            }
            val now = System.currentTimeMillis()
            dao.insertModule(
                VehicleModuleEntity(
                    id = module.id,
                    vehicleId = vehicleId,
                    type = module.type,
                    hardwareKey = hardwareKey,
                    displayName = module.displayName,
                    modelCode = module.modelCode,
                    bindingState = module.bindingState,
                    verifiedAt = null,
                    createdAt = now,
                    updatedAt = now,
                )
            )
            when (details) {
                is ModuleDetails.BikeLock -> dao.upsertBikeLockDetails(details.value.copy(moduleId = module.id))
                is ModuleDetails.Tbox -> dao.upsertTboxDetails(details.value.copy(moduleId = module.id))
                is ModuleDetails.Instrument -> dao.upsertInstrumentDetails(details.value.copy(moduleId = module.id))
                null -> Unit
            }
        }
    }

    /** Creates a vehicle and its first module in one database transaction. */
    suspend fun createVehicleWithModule(
        accountId: String,
        moduleFactory: (vehicleId: String) -> VehicleModule,
        details: ModuleDetails? = null,
        profileKey: String? = null,
        selectCreatedVehicle: Boolean = false,
    ): Vehicle {
        val normalizedAccountId = VehicleIdentity.requireAccountId(accountId)
        return database.withTransaction {
            val now = System.currentTimeMillis()
            val vehicleEntity = VehicleEntity(
                id = UUID.randomUUID().toString(),
                accountId = normalizedAccountId,
                displayCode = VehicleIdentity.displayCodeForOrdinal(dao.nextDisplayOrdinal(normalizedAccountId)),
                profileKey = profileKey,
                createdAt = now,
                updatedAt = now,
            )
            val module = moduleFactory(vehicleEntity.id)
            validateModule(module, vehicleEntity.id)
            val hardwareKey = VehicleIdentity.normalizeHardwareKey(module.hardwareKey)
            check(dao.loadVehicle(vehicleEntity.id) == null)
            check(dao.findModuleByHardwareKeyForAccount(normalizedAccountId, hardwareKey) == null) {
                "hardware is already bound to another vehicle"
            }
            check(dao.findModuleByVehicleAndType(vehicleEntity.id, module.type) == null) {
                "vehicle already has a module of this type"
            }
            dao.insertVehicle(vehicleEntity)
            dao.insertModule(module.toEntity(hardwareKey, now))
            when (details) {
                is ModuleDetails.BikeLock -> dao.upsertBikeLockDetails(details.value.copy(moduleId = module.id))
                is ModuleDetails.Tbox -> dao.upsertTboxDetails(details.value.copy(moduleId = module.id))
                is ModuleDetails.Instrument -> dao.upsertInstrumentDetails(details.value.copy(moduleId = module.id))
                null -> Unit
            }
            if (selectCreatedVehicle || dao.loadSelectedVehicle(normalizedAccountId) == null) {
                dao.upsertSelectedVehicle(SelectedVehicleEntity(normalizedAccountId, vehicleEntity.id, now))
                dao.updateVehicleLastUsed(vehicleEntity.id, now, now)
            }
            vehicleEntity.toDomain()
        }
    }

    override suspend fun detachModule(vehicleId: String, moduleId: String) {
        database.withTransaction { dao.deleteModule(vehicleId, moduleId) }
    }

    /**
     * Removes a module and destroys its vehicle container when it becomes empty.
     * The module removal, selected-vehicle cleanup, and vehicle deletion are one
     * Room transaction so observers never see an empty container as a valid car.
     * @return true when the vehicle itself was deleted.
     */
    suspend fun detachModuleAndDeleteIfEmpty(vehicleId: String, moduleId: String): Boolean =
        database.withTransaction {
            val vehicle = dao.loadVehicle(vehicleId) ?: return@withTransaction false
            val module = dao.findModuleById(moduleId)
            if (module == null || module.vehicleId != vehicleId) return@withTransaction false
            dao.deleteModule(vehicleId, moduleId)
            if (dao.loadModules(vehicleId).isEmpty()) {
                dao.deleteSelectedVehicle(vehicle.accountId, vehicleId)
                dao.deleteVehicle(vehicleId)
                true
            } else {
                false
            }
        }

    override suspend fun deleteVehicle(vehicleId: String) {
        database.withTransaction {
            dao.loadVehicle(vehicleId)?.let { vehicle -> dao.deleteSelectedVehicle(vehicle.accountId, vehicleId) }
            dao.deleteVehicle(vehicleId)
        }
    }
    suspend fun vehicleForId(vehicleId: String): Vehicle? =
        dao.loadVehicle(vehicleId)?.toDomain()

    suspend fun enqueueVehicleMutation(
        accountId: String,
        entityType: String,
        entityId: String,
        operation: String,
        serverEntityId: String? = null,
        payloadJson: String = "{}",
    ) {
        val normalized = VehicleIdentity.requireAccountId(accountId)
        dao.upsertPendingMutation(
            PendingVehicleMutationEntity(
                id = java.util.UUID.randomUUID().toString(),
                accountId = normalized,
                entityType = entityType,
                entityId = entityId,
                serverEntityId = serverEntityId,
                operation = operation,
                payloadJson = payloadJson,
                happenedAtMs = System.currentTimeMillis(),
            )
        )
    }

    suspend fun pendingVehicleMutations(accountId: String): List<PendingVehicleMutationEntity> =
        dao.pendingMutations(VehicleIdentity.requireAccountId(accountId))

    suspend fun updatePendingMutationState(mutationId: String, state: String) =
        dao.updatePendingMutationState(mutationId, state)

    suspend fun deletePendingMutation(mutationId: String) =
        dao.deletePendingMutation(mutationId)
    suspend fun flushPendingVehicleDeletes(accountId: String, deleteRemote: suspend (String) -> Unit) {
        val normalized = VehicleIdentity.requireAccountId(accountId)
        val pending = dao.pendingMutations(normalized).filter {
            it.state == "PENDING" && it.operation == "DELETE"
        }
        for (mutation in pending) {
            val serverId = mutation.serverEntityId?.takeIf { it.isNotBlank() }
            if (serverId != null) deleteRemote(serverId)
            dao.deletePendingMutation(mutation.id)
        }
    }

    suspend fun finishPendingVehicleUpserts(accountId: String) {
        val normalized = VehicleIdentity.requireAccountId(accountId)
        dao.pendingMutations(normalized).filter {
            it.state == "PENDING" && it.operation != "DELETE"
        }.forEach { dao.deletePendingMutation(it.id) }
    }

    override suspend fun clearAccount(accountId: String) {
        val normalized = VehicleIdentity.requireAccountId(accountId)
        database.withTransaction {
            dao.clearSelectedVehicle(normalized)
            dao.deleteVehiclesForAccount(normalized)
        }
    }

    override suspend fun selectVehicle(accountId: String, vehicleId: String) {
        val normalizedAccountId = VehicleIdentity.requireAccountId(accountId)
        database.withTransaction {
            val vehicle = dao.loadVehicle(vehicleId) ?: throw IllegalArgumentException("vehicle does not exist")
            check(vehicle.accountId == normalizedAccountId) { "vehicle belongs to another account" }
            val now = System.currentTimeMillis()
            dao.upsertSelectedVehicle(SelectedVehicleEntity(normalizedAccountId, vehicleId, now))
            dao.updateVehicleLastUsed(vehicleId, now, now)
        }
    }

    override suspend fun selectVehicle(vehicleId: String) {
        val accountId = dao.loadVehicle(vehicleId)?.accountId
            ?: throw IllegalArgumentException("vehicle does not exist")
        selectVehicle(accountId, vehicleId)
    }

    override fun observeSelectedVehicle(accountId: String): Flow<String?> =
        dao.observeSelectedVehicle(VehicleIdentity.requireAccountId(accountId))

    suspend fun findModuleByHardwareKey(accountId: String, hardwareKey: String): VehicleModule? =
        dao.findModuleByHardwareKeyForAccount(
            VehicleIdentity.requireAccountId(accountId),
            VehicleIdentity.normalizeHardwareKey(hardwareKey),
        )?.toDomain()

    /**
     * Moves local guest vehicles into the newly signed-in account without
     * touching device sessions. This is idempotent and keeps server-backed
     * vehicles already present in the target account authoritative.
     */
    suspend fun adoptGuestVehicles(accountId: String): Int {
        val targetAccount = VehicleIdentity.requireAccountId(accountId)
        if (targetAccount == VehicleIdentity.GUEST_ACCOUNT_ID) return 0
        return database.withTransaction {
            val guestVehicles = dao.loadVehicles(VehicleIdentity.GUEST_ACCOUNT_ID)
            if (guestVehicles.isEmpty()) return@withTransaction 0
            var nextOrdinal = dao.nextDisplayOrdinal(targetAccount)
            var adopted = 0
            val previousGuestSelection = dao.loadSelectedVehicle(VehicleIdentity.GUEST_ACCOUNT_ID)?.vehicleId
            var selectedAdoptedVehicle: String? = null

            for (vehicle in guestVehicles) {
                val modules = dao.loadModules(vehicle.id)
                for (module in modules) {
                    val duplicate = dao.findModuleByHardwareKeyForAccount(targetAccount, module.hardwareKey)
                    if (duplicate != null) {
                        dao.deleteModule(vehicle.id, module.id)
                    }
                }
                if (modules.isNotEmpty() && dao.loadModules(vehicle.id).isEmpty()) {
                    dao.deleteVehicle(vehicle.id)
                    continue
                }
                val displayCode = VehicleIdentity.displayCodeForOrdinal(nextOrdinal++)
                dao.adoptVehicle(vehicle.id, targetAccount, displayCode, System.currentTimeMillis())
                if (vehicle.id == previousGuestSelection) selectedAdoptedVehicle = vehicle.id
                adopted++
            }
            dao.clearSelectedVehicle(VehicleIdentity.GUEST_ACCOUNT_ID)
            if (dao.loadSelectedVehicle(targetAccount) == null) {
                val selected = selectedAdoptedVehicle
                    ?: dao.loadVehicles(targetAccount).firstOrNull()?.id
                if (selected != null) {
                    dao.upsertSelectedVehicle(SelectedVehicleEntity(targetAccount, selected, System.currentTimeMillis()))
                }
            }
            adopted
        }
    }

    suspend fun loadLocalSnapshot(accountId: String): LocalVehicleSnapshot {
        val normalized = VehicleIdentity.requireAccountId(accountId)
        val vehicles = dao.loadVehicles(normalized)
        val modules = dao.loadModulesForAccount(normalized)
        return LocalVehicleSnapshot(
            vehicles = vehicles,
            modules = modules,
            bikeLocks = modules.mapNotNull { dao.loadBikeLockDetails(it.id) },
            tboxes = modules.mapNotNull { dao.loadTboxDetails(it.id) },
            instruments = modules.mapNotNull { dao.loadInstrumentDetails(it.id) },
        )
    }

    /**
     * Reconciles a validated cloud response while retaining local-only
     * vehicles until the server has actually accepted their modules.
     */
    suspend fun replaceCloudSnapshot(accountId: String, snapshot: CloudVehicleSnapshot): List<String> {
        val normalized = VehicleIdentity.requireAccountId(accountId)
        require(snapshot.vehicles.all { it.accountId == normalized && !it.serverVehicleId.isNullOrBlank() })
        val vehicleIds = snapshot.vehicles.mapTo(hashSetOf()) { it.id }
        require(snapshot.modules.all { it.vehicleId in vehicleIds && !it.serverModuleId.isNullOrBlank() })
        return database.withTransaction {
            val previousSelected = dao.loadSelectedVehicle(normalized)?.vehicleId
            val localVehicles = dao.loadVehicles(normalized)
            val localModules = dao.loadModulesForAccount(normalized)
            val cloudHardwareKeys = snapshot.modules.mapTo(hashSetOf()) { it.hardwareKey }
            val pendingVehicles = localVehicles.filter { it.serverVehicleId.isNullOrBlank() }
            val pendingVehicleIds = pendingVehicles.mapTo(hashSetOf()) { it.id }
            val droppedTboxHardwareKeys = localModules.filter {
                it.vehicleId in pendingVehicleIds && it.hardwareKey !in cloudHardwareKeys && it.type == VehicleModuleType.TBOX
            }.map { it.hardwareKey }
            val retainedModules = localModules.filter {
                it.vehicleId in pendingVehicleIds && it.hardwareKey !in cloudHardwareKeys && it.type != VehicleModuleType.TBOX
            }
            val retainedModuleVehicleIds = retainedModules.mapTo(hashSetOf()) { it.vehicleId }
            val retainedVehicles = pendingVehicles.filter { vehicle ->
                localModules.none { it.vehicleId == vehicle.id } || vehicle.id in retainedModuleVehicleIds
            }
            val retainedIds = retainedVehicles.mapTo(hashSetOf()) { it.id }
            val retainedBikeLocks = retainedModules.mapNotNull { dao.loadBikeLockDetails(it.id) }
            val retainedTboxes = retainedModules.mapNotNull { dao.loadTboxDetails(it.id) }
            val retainedInstruments = retainedModules.mapNotNull { dao.loadInstrumentDetails(it.id) }
            // Older server snapshots may omit module details. Merge by stable
            // hardware identity before replacing rows so a partial response
            // cannot erase locally confirmed MACs, TBOX identity or location.
            val previousByHardware = localModules.associateBy { it.hardwareKey }
            val mergedBikeLocks = snapshot.bikeLocks.map { incoming ->
                val module = snapshot.modules.firstOrNull { it.id == incoming.moduleId }
                val oldModule = module?.let { previousByHardware[it.hardwareKey] }
                val old = oldModule?.let { dao.loadBikeLockDetails(it.id) }
                if (old == null) incoming else incoming.copy(
                    address = incoming.address.ifBlank { old.address }, profile = incoming.profile.ifBlank { old.profile },
                    vehicleModelCode = incoming.vehicleModelCode ?: old.vehicleModelCode,
                    vehicleBrand = incoming.vehicleBrand ?: old.vehicleBrand,
                    vehicleVersion = incoming.vehicleVersion ?: old.vehicleVersion,
                    vehicleHostsUpVersion = incoming.vehicleHostsUpVersion ?: old.vehicleHostsUpVersion,
                    vehiclePageKey = incoming.vehiclePageKey ?: old.vehiclePageKey,
                    vehicleImageAsset = incoming.vehicleImageAsset ?: old.vehicleImageAsset,
                    systemBonded = incoming.systemBonded || old.systemBonded,
                    identityConfirmedAt = maxOf(incoming.identityConfirmedAt, old.identityConfirmedAt),
                    lastSuccessfulConnectionAt = maxOf(incoming.lastSuccessfulConnectionAt, old.lastSuccessfulConnectionAt),
                    lastSelectedAt = maxOf(incoming.lastSelectedAt, old.lastSelectedAt),
                )
            }
            val mergedTboxes = snapshot.tboxes.map { incoming ->
                val module = snapshot.modules.firstOrNull { it.id == incoming.moduleId }
                val oldModule = module?.let { previousByHardware[it.hardwareKey] }
                val old = oldModule?.let { dao.loadTboxDetails(it.id) }
                if (old == null) incoming else incoming.copy(
                    serverDeviceId = incoming.serverDeviceId.ifBlank { old.serverDeviceId },
                    moduleSn = incoming.moduleSn ?: old.moduleSn, imei = incoming.imei ?: old.imei,
                    latitude = incoming.latitude ?: old.latitude, longitude = incoming.longitude ?: old.longitude,
                    locationUpdatedAt = incoming.locationUpdatedAt ?: old.locationUpdatedAt,
                    hostProductCode = incoming.hostProductCode ?: old.hostProductCode,
                    hostModelCode = incoming.hostModelCode ?: old.hostModelCode,
                    hostVersionHigh = incoming.hostVersionHigh ?: old.hostVersionHigh,
                    hostVersionLow = incoming.hostVersionLow ?: old.hostVersionLow,
                    hostModuleVersion = incoming.hostModuleVersion ?: old.hostModuleVersion,
                    hostFirmware = incoming.hostFirmware ?: old.hostFirmware,
                    hostIdentityUpdatedAt = incoming.hostIdentityUpdatedAt ?: old.hostIdentityUpdatedAt,
                )
            }
            val mergedInstruments = snapshot.instruments.map { incoming ->
                val module = snapshot.modules.firstOrNull { it.id == incoming.moduleId }
                val oldModule = module?.let { previousByHardware[it.hardwareKey] }
                val old = oldModule?.let { dao.loadInstrumentDetails(it.id) }
                if (old == null) incoming else incoming.copy(
                    deviceId = incoming.deviceId.ifBlank { old.deviceId }, wifiMac = incoming.wifiMac ?: old.wifiMac,
                    bleMac = incoming.bleMac ?: old.bleMac, ip = incoming.ip ?: old.ip, port = incoming.port ?: old.port,
                    firmwareVersion = incoming.firmwareVersion ?: old.firmwareVersion, lastSeenAt = maxOf(incoming.lastSeenAt, old.lastSeenAt),
                    modelCode = incoming.modelCode ?: old.modelCode,
                )
            }
            val usedCodes = snapshot.vehicles.mapTo(hashSetOf()) { it.displayCode }
            var nextOrdinal = snapshot.vehicles.mapNotNull { it.displayCode.removePrefix("A").toIntOrNull() }
                .maxOrNull()?.plus(1) ?: 1
            val normalizedRetainedVehicles = retainedVehicles.map { vehicle ->
                var code = vehicle.displayCode
                while (code in usedCodes) code = VehicleIdentity.displayCodeForOrdinal(nextOrdinal++)
                usedCodes += code
                vehicle.copy(displayCode = code, syncState = "LOCAL_ONLY", serverVehicleId = null, lastServerSyncAt = null)
            }
            val combinedVehicles = snapshot.vehicles.map { incoming ->
                // Usage metadata is local-only. Re-read it inside the
                // transaction so a selection written after the sync request
                // started (or after the cloud snapshot was parsed) is not lost.
                val old = localVehicles.firstOrNull { it.id == incoming.id }
                if (old == null) incoming else incoming.copy(
                    createdAt = old.createdAt,
                    lastUsedAt = old.lastUsedAt ?: incoming.lastUsedAt,
                )
            } + normalizedRetainedVehicles
            val combinedModules = snapshot.modules + retainedModules.filter { it.vehicleId in retainedIds }
            val combinedVehicleIds = combinedVehicles.mapTo(hashSetOf()) { it.id }
            dao.clearSelectedVehicle(normalized)
            dao.deleteVehiclesForAccount(normalized)
            if (combinedVehicles.isNotEmpty()) dao.upsertVehicles(combinedVehicles)
            if (combinedModules.isNotEmpty()) dao.upsertModules(combinedModules)
            for (details in mergedBikeLocks) dao.upsertBikeLockDetails(details)
            for (details in mergedTboxes) dao.upsertTboxDetails(details)
            for (details in mergedInstruments) dao.upsertInstrumentDetails(details)
            for (details in retainedBikeLocks) dao.upsertBikeLockDetails(details)
            for (details in retainedTboxes) dao.upsertTboxDetails(details)
            for (details in retainedInstruments) dao.upsertInstrumentDetails(details)
            val selected = previousSelected?.takeIf(combinedVehicleIds::contains)
                ?: combinedVehicles.maxByOrNull { it.lastUsedAt ?: Long.MIN_VALUE }?.id
                ?: combinedVehicles.firstOrNull()?.id
            if (selected != null) dao.upsertSelectedVehicle(SelectedVehicleEntity(normalized, selected, System.currentTimeMillis()))
            droppedTboxHardwareKeys
        }
    }

    suspend fun updateModuleIdentity(moduleId: String, modelCode: String?, profileKey: String? = null) {
        database.withTransaction {
            val module = dao.findModuleById(moduleId) ?: return@withTransaction
            val now = System.currentTimeMillis()
            dao.updateModuleIdentity(moduleId, modelCode, now, now)
            if (profileKey != null) dao.updateVehicleProfile(module.vehicleId, profileKey, now)
        }
    }

    suspend fun syncBikeLockDetails(moduleId: String, details: BikeLockDetailsEntity) {
        database.withTransaction {
            check(dao.findModuleById(moduleId) != null) { "module does not exist" }
            dao.upsertBikeLockDetails(details.copy(moduleId = moduleId))
            dao.touchModuleUpdatedAt(moduleId, System.currentTimeMillis())
        }
    }

    suspend fun syncTboxDetails(moduleId: String, details: TboxDetailsEntity) {
        database.withTransaction {
            check(dao.findModuleById(moduleId) != null) { "module does not exist" }
            dao.upsertTboxDetails(details.copy(moduleId = moduleId))
            dao.touchModuleUpdatedAt(moduleId, System.currentTimeMillis())
        }
    }

    suspend fun syncInstrumentDetails(moduleId: String, details: InstrumentDetailsEntity) {
        database.withTransaction {
            check(dao.findModuleById(moduleId) != null) { "module does not exist" }
            dao.upsertInstrumentDetails(details.copy(moduleId = moduleId))
            dao.touchModuleUpdatedAt(moduleId, System.currentTimeMillis())
        }
    }

    suspend fun hasMigration(scope: String, version: Int, ownerAccountId: String? = null): Boolean {
        val state = dao.migrationState(scope) ?: return false
        if (state.version < version) return false
        return ownerAccountId == null || state.ownerAccountId.isBlank() || state.ownerAccountId == ownerAccountId
    }

    suspend fun migrationState(scope: String): VehicleMigrationStateEntity? = dao.migrationState(scope)

    suspend fun markMigration(
        scope: String,
        version: Int,
        failedCount: Int,
        ownerAccountId: String = "",
    ) {
        dao.upsertMigrationState(
            VehicleMigrationStateEntity(
                scope = scope,
                version = version,
                status = if (failedCount == 0) "COMPLETED" else "COMPLETED_WITH_ERRORS",
                ownerAccountId = ownerAccountId,
                completedAt = System.currentTimeMillis(),
                failedCount = failedCount,
            )
        )
    }

    suspend fun recordMigrationFailure(scope: String, hardwareKey: String, error: String) {
        dao.upsertMigrationFailure(
            VehicleMigrationFailureEntity(
                scope = scope,
                hardwareKey = VehicleIdentity.normalizeHardwareKey(hardwareKey),
                error = error.take(500),
                recordedAt = System.currentTimeMillis(),
            )
        )
    }

    private fun validateModule(module: VehicleModule, vehicleId: String) {
        require(module.vehicleId == vehicleId) { "module vehicleId does not match target vehicle" }
        require(VehicleIdentity.normalizeHardwareKey(module.hardwareKey).isNotEmpty()) {
            "hardwareKey must not be blank"
        }
    }

    private fun VehicleModule.toEntity(hardwareKey: String, now: Long) = VehicleModuleEntity(
        id = id,
        vehicleId = vehicleId,
        type = type,
        hardwareKey = hardwareKey,
        displayName = displayName,
        modelCode = modelCode,
        bindingState = bindingState,
        verifiedAt = null,
        createdAt = now,
        updatedAt = now,
    )

    private fun VehicleEntity.toDomain() = Vehicle(
        id, accountId, displayCode, displayName, profileKey, lastUsedAt,
        serverVehicleId, syncState, lastServerSyncAt,
    )

    private fun VehicleModuleEntity.toDomain() = VehicleModule(
        id, vehicleId, type, hardwareKey, displayName, modelCode, bindingState,
        serverModuleId, serverBindingState, syncState,
    )
}

data class LocalVehicleSnapshot(
    val vehicles: List<VehicleEntity>,
    val modules: List<VehicleModuleEntity>,
    val bikeLocks: List<BikeLockDetailsEntity>,
    val tboxes: List<TboxDetailsEntity>,
    val instruments: List<InstrumentDetailsEntity>,
)

typealias CloudVehicleSnapshot = LocalVehicleSnapshot



/** Centralizes account-scoped vehicle container mutations with offline replay. */
class VehicleSyncCoordinator(
    private val repository: RoomVehicleRepository,
    private val cloudRepository: CloudVehicleRepository?,
) {
    suspend fun renameVehicle(accountScope: String, vehicleId: String, displayName: String?) {
        val scope = VehicleIdentity.requireAccountId(accountScope)
        val vehicle = repository.vehicleForId(vehicleId)
            ?: throw VehicleBindingException("未找到当前车辆")
        check(vehicle.accountId == scope) { "车辆不属于当前账号" }
        repository.renameVehicle(vehicleId, displayName)
        repository.enqueueVehicleMutation(
            accountId = scope,
            entityType = "VEHICLE",
            entityId = vehicleId,
            serverEntityId = vehicle.serverVehicleId,
            operation = "RENAME",
            payloadJson = JSONObject().put("displayName", displayName).toString(),
        )
        if (scope != VehicleIdentity.GUEST_ACCOUNT_ID) {
            cloudRepository?.sync(scope)
        }
    }

    suspend fun deleteVehicle(accountScope: String, vehicleId: String) {
        val scope = VehicleIdentity.requireAccountId(accountScope)
        val vehicle = repository.vehicleForId(vehicleId) ?: return
        check(vehicle.accountId == scope) { "车辆不属于当前账号" }
        repository.enqueueVehicleMutation(
            accountId = scope,
            entityType = "VEHICLE",
            entityId = vehicleId,
            serverEntityId = vehicle.serverVehicleId,
            operation = "DELETE",
        )
        repository.deleteVehicle(vehicleId)
        if (scope != VehicleIdentity.GUEST_ACCOUNT_ID) {
            cloudRepository?.sync(scope)
        }
    }
}

