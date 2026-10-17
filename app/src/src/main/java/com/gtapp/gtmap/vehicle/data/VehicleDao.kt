package com.gtapp.gtmap.vehicle.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import kotlinx.coroutines.flow.Flow

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles WHERE accountId = :accountId ORDER BY displayCode")
    fun observeVehicles(accountId: String): Flow<List<VehicleEntity>>

    @Query("SELECT * FROM vehicles WHERE accountId = :accountId ORDER BY displayCode")
    suspend fun loadVehicles(accountId: String): List<VehicleEntity>

    @Query("SELECT m.* FROM vehicle_modules m INNER JOIN vehicles v ON v.id = m.vehicleId WHERE v.accountId = :accountId ORDER BY m.vehicleId, m.type")
    suspend fun loadModulesForAccount(accountId: String): List<VehicleModuleEntity>

    @Query("SELECT * FROM vehicles WHERE id = :vehicleId LIMIT 1")
    fun observeVehicle(vehicleId: String): Flow<VehicleEntity?>

    @Query("SELECT * FROM vehicle_modules WHERE vehicleId = :vehicleId ORDER BY type")
    fun observeModules(vehicleId: String): Flow<List<VehicleModuleEntity>>

    @Query("SELECT * FROM vehicle_modules WHERE vehicleId = :vehicleId ORDER BY type")
    suspend fun loadModules(vehicleId: String): List<VehicleModuleEntity>

    @Query("SELECT * FROM vehicles WHERE id = :vehicleId LIMIT 1")
    suspend fun loadVehicle(vehicleId: String): VehicleEntity?

    @Query("SELECT * FROM selected_vehicles WHERE accountId = :accountId LIMIT 1")
    suspend fun loadSelectedVehicle(accountId: String): SelectedVehicleEntity?

    @Query("UPDATE vehicles SET lastUsedAt = :lastUsedAt, updatedAt = :updatedAt WHERE id = :vehicleId")
    suspend fun updateVehicleLastUsed(vehicleId: String, lastUsedAt: Long, updatedAt: Long)

    @Query("UPDATE vehicles SET profileKey = :profileKey, updatedAt = :updatedAt WHERE id = :vehicleId")
    suspend fun updateVehicleProfile(vehicleId: String, profileKey: String?, updatedAt: Long)

    @Query("UPDATE vehicles SET displayName = :displayName, updatedAt = :updatedAt WHERE id = :vehicleId")
    suspend fun updateVehicleDisplayName(vehicleId: String, displayName: String?, updatedAt: Long)

    @Query("SELECT COALESCE(MAX(CAST(SUBSTR(displayCode, 2) AS INTEGER)), 0) + 1 FROM vehicles WHERE accountId = :accountId")
    suspend fun nextDisplayOrdinal(accountId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVehicle(vehicle: VehicleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVehicles(vehicles: List<VehicleEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertModule(module: VehicleModuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModules(modules: List<VehicleModuleEntity>)

    @Query("SELECT m.* FROM vehicle_modules m INNER JOIN vehicles v ON v.id = m.vehicleId WHERE v.accountId = :accountId AND m.hardwareKey = :hardwareKey LIMIT 1")
    suspend fun findModuleByHardwareKeyForAccount(accountId: String, hardwareKey: String): VehicleModuleEntity?

    @Query("SELECT * FROM vehicle_modules WHERE id = :moduleId LIMIT 1")
    suspend fun findModuleById(moduleId: String): VehicleModuleEntity?

    @Query("SELECT * FROM vehicle_modules WHERE vehicleId = :vehicleId AND type = :type LIMIT 1")
    suspend fun findModuleByVehicleAndType(vehicleId: String, type: VehicleModuleType): VehicleModuleEntity?

    @Query("DELETE FROM vehicle_modules WHERE id = :moduleId AND vehicleId = :vehicleId")
    suspend fun deleteModule(vehicleId: String, moduleId: String)

    @Query("DELETE FROM vehicles WHERE id = :vehicleId")
    suspend fun deleteVehicle(vehicleId: String)

    @Query("DELETE FROM vehicles WHERE accountId = :accountId")
    suspend fun deleteVehiclesForAccount(accountId: String)

    @Query("DELETE FROM selected_vehicles WHERE accountId = :accountId")
    suspend fun clearSelectedVehicle(accountId: String)

    @Query("DELETE FROM selected_vehicles WHERE accountId = :accountId AND vehicleId = :vehicleId")
    suspend fun deleteSelectedVehicle(accountId: String, vehicleId: String)

    @Query("UPDATE vehicles SET accountId = :accountId, displayCode = :displayCode, syncState = 'LOCAL_ONLY', serverVehicleId = NULL, lastServerSyncAt = NULL, updatedAt = :updatedAt WHERE id = :vehicleId")
    suspend fun adoptVehicle(vehicleId: String, accountId: String, displayCode: String, updatedAt: Long)

    @Query("UPDATE vehicle_modules SET modelCode = :modelCode, verifiedAt = :verifiedAt, updatedAt = :updatedAt WHERE id = :moduleId")
    suspend fun updateModuleIdentity(moduleId: String, modelCode: String?, verifiedAt: Long, updatedAt: Long)

    @Query("UPDATE vehicle_modules SET updatedAt = :updatedAt WHERE id = :moduleId")
    suspend fun touchModuleUpdatedAt(moduleId: String, updatedAt: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBikeLockDetails(details: BikeLockDetailsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTboxDetails(details: TboxDetailsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInstrumentDetails(details: InstrumentDetailsEntity)

    @Query("SELECT * FROM bike_lock_details WHERE moduleId = :moduleId LIMIT 1")
    suspend fun loadBikeLockDetails(moduleId: String): BikeLockDetailsEntity?

    @Query("SELECT * FROM tbox_details WHERE moduleId = :moduleId LIMIT 1")
    suspend fun loadTboxDetails(moduleId: String): TboxDetailsEntity?

    @Query("SELECT * FROM instrument_details WHERE moduleId = :moduleId LIMIT 1")
    suspend fun loadInstrumentDetails(moduleId: String): InstrumentDetailsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSelectedVehicle(selected: SelectedVehicleEntity)

    @Query("SELECT vehicleId FROM selected_vehicles WHERE accountId = :accountId LIMIT 1")
    fun observeSelectedVehicle(accountId: String): Flow<String?>

    @Query("SELECT * FROM vehicle_migration_state WHERE scope = :scope LIMIT 1")
    suspend fun migrationState(scope: String): VehicleMigrationStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMigrationState(state: VehicleMigrationStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMigrationFailure(failure: VehicleMigrationFailureEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingMutation(mutation: PendingVehicleMutationEntity)

    @Query("SELECT * FROM vehicle_pending_mutations WHERE accountId = :accountId ORDER BY happenedAtMs ASC")
    suspend fun pendingMutations(accountId: String): List<PendingVehicleMutationEntity>

    @Query("UPDATE vehicle_pending_mutations SET state = :state WHERE id = :id")
    suspend fun updatePendingMutationState(id: String, state: String)

    @Query("DELETE FROM vehicle_pending_mutations WHERE id = :id")
    suspend fun deletePendingMutation(id: String)
}

