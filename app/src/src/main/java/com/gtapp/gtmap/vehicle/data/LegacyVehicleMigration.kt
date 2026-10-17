package com.gtapp.gtmap.vehicle.data

import android.content.Context
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.tbox.connection.internal.TboxDevice
import com.gtapp.gtmap.vehicle.data.legacy.LegacyBikeLockReader
import com.gtapp.gtmap.vehicle.data.legacy.LegacyInstrumentReader
import com.gtapp.gtmap.vehicle.data.legacy.LegacyInstrumentRecord
import com.gtapp.gtmap.vehicle.data.legacy.LegacyTboxReader
import com.gtapp.gtmap.vehicle.domain.BindingState
import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import com.gtapp.gtmap.vehicle.domain.VehicleModule
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class MigrationReport(
    val migrated: Int,
    val skipped: Int,
    val failed: Int,
)

/** One-way, versioned migration from the three legacy SharedPreferences stores. */
class LegacyVehicleMigration(
    context: Context,
    private val repository: RoomVehicleRepository = VehicleDatabaseProvider.repository(context),
) {
    private val appContext = context.applicationContext

    suspend fun migrate(accountId: String = VehicleIdentity.GUEST_ACCOUNT_ID): MigrationReport {
        val normalizedAccountId = VehicleIdentity.requireAccountId(accountId)
        // Legacy preferences have no owner. Never claim them for the guest
        // scope; wait until a stable signed-in account is available.
        if (normalizedAccountId == VehicleIdentity.GUEST_ACCOUNT_ID) {
            return MigrationReport(0, 0, 0)
        }
        val scope = "legacy:$normalizedAccountId"
        val mutex = migrationLocks.getOrPut(scope) { Mutex() }
        return mutex.withLock { migrateInternal(normalizedAccountId, scope) }
    }

    private suspend fun migrateInternal(normalizedAccountId: String, scope: String): MigrationReport {
        if (repository.hasMigration(scope, VERSION, normalizedAccountId)) {
            return MigrationReport(0, 0, 0)
        }

        var migrated = 0
        var skipped = 0
        var failed = 0

        LegacyBikeLockReader(appContext).read().forEach { saved ->
            val key = "BIKE_LOCK:${VehicleIdentity.normalizeHardwareKey(saved.address)}"
            if (key.endsWith(":")) { failed++; repository.recordMigrationFailure(scope, key, "missing address"); return@forEach }
            if (repository.findModuleByHardwareKey(normalizedAccountId, key) != null) { skipped++; return@forEach }
            try {
                repository.createVehicleWithModule(normalizedAccountId, { vehicleId ->
                    VehicleModule(UUID.randomUUID().toString(), vehicleId, VehicleModuleType.BIKE_LOCK, key, saved.name, saved.vehicleModelCode, BindingState.BOUND)
                }, ModuleDetails.BikeLock(saved.toDetails()), saved.vehicleModelCode?.let(::profileKeyForModel))
                migrated++
            } catch (error: Exception) {
                failed++
                repository.recordMigrationFailure(scope, key, error.message ?: "migration failed")
            }
        }

        LegacyTboxReader(appContext).read().forEach { device ->
            val key = tboxHardwareKey(device)
            if (key == null) { failed++; repository.recordMigrationFailure(scope, "TBOX:UNKNOWN", "missing TBOX identifier"); return@forEach }
            if (repository.findModuleByHardwareKey(normalizedAccountId, key) != null) { skipped++; return@forEach }
            try {
                repository.createVehicleWithModule(normalizedAccountId, { vehicleId ->
                    VehicleModule(UUID.randomUUID().toString(), vehicleId, VehicleModuleType.TBOX, key, device.displayName, null, BindingState.BOUND)
                }, ModuleDetails.Tbox(device.toDetails()))
                migrated++
            } catch (error: Exception) {
                failed++
                repository.recordMigrationFailure(scope, key, error.message ?: "migration failed")
            }
        }

        LegacyInstrumentReader(appContext).read().forEach { device ->
            val key = "INSTRUMENT:${VehicleIdentity.normalizeHardwareKey(device.deviceId)}"
            if (key == "INSTRUMENT:") { failed++; repository.recordMigrationFailure(scope, key, "missing device id"); return@forEach }
            if (repository.findModuleByHardwareKey(normalizedAccountId, key) != null) { skipped++; return@forEach }
            try {
                repository.createVehicleWithModule(normalizedAccountId, { vehicleId ->
                    VehicleModule(UUID.randomUUID().toString(), vehicleId, VehicleModuleType.INSTRUMENT, key, device.deviceId, null, BindingState.BOUND)
                }, ModuleDetails.Instrument(device.toDetails()))
                migrated++
            } catch (error: Exception) {
                failed++
                repository.recordMigrationFailure(scope, key, error.message ?: "migration failed")
            }
        }

        repository.markMigration(scope, VERSION, failed, normalizedAccountId)
        return MigrationReport(migrated, skipped, failed)
    }

    private fun BikeLockSavedDevice.toDetails() = BikeLockDetailsEntity(
        moduleId = "pending",
        address = address,
        profile = profile.name,
        vehicleModelCode = vehicleModelCode,
        vehicleBrand = vehicleBrand,
        vehicleVersion = vehicleVersion,
        vehicleHostsUpVersion = vehicleHostsUpVersion,
        vehiclePageKey = vehiclePageKey,
        vehicleImageAsset = vehicleImageAsset,
        systemBonded = systemBonded,
        identityConfirmedAt = identityConfirmedAt,
        lastSuccessfulConnectionAt = lastSuccessfulConnectionAt,
        lastSelectedAt = lastSelectedAt,
    )

    private fun TboxDevice.toDetails() = TboxDetailsEntity(
        moduleId = "pending",
        serverDeviceId = id,
        moduleSn = moduleSn.takeIf { it.isNotBlank() },
        imei = imei.takeIf { it.isNotBlank() },
        latitude = latitude,
        longitude = longitude,
        locationUpdatedAt = locationUpdatedAt,
    )

    private fun LegacyInstrumentRecord.toDetails() = InstrumentDetailsEntity(
        moduleId = "pending",
        deviceId = deviceId,
        wifiMac = wifiMac.takeIf { it.isNotBlank() },
        bleMac = bleMac.takeIf { it.isNotBlank() },
        ip = ip,
        port = port,
        firmwareVersion = null,
        lastSeenAt = lastSeenAtMillis,
    )

    private fun tboxHardwareKey(device: TboxDevice): String? =
        device.id.trim().takeIf { it.isNotEmpty() }?.let { "TBOX_ID:${VehicleIdentity.normalizeHardwareKey(it)}" }
            ?: device.imei.trim().takeIf { it.isNotEmpty() }?.let { "TBOX_IMEI:$it" }
            ?: device.moduleSn.trim().takeIf { it.isNotEmpty() }?.let { "TBOX_SN:${VehicleIdentity.normalizeHardwareKey(it)}" }

    private fun profileKeyForModel(modelCode: String): String =
        if (modelCode.equals("DW01", ignoreCase = true)) "DW01A" else modelCode.uppercase()

    private companion object {
        const val VERSION = 1
        val migrationLocks = ConcurrentHashMap<String, Mutex>()
    }
}
