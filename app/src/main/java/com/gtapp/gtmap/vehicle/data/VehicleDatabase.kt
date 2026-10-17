package com.gtapp.gtmap.vehicle.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.gtapp.gtmap.vehicle.domain.BindingState
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import android.content.Context
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class VehicleTypeConverters {
    @TypeConverter
    fun moduleTypeToString(value: VehicleModuleType): String = value.name

    @TypeConverter
    fun stringToModuleType(value: String): VehicleModuleType =
        runCatching { VehicleModuleType.valueOf(value) }.getOrDefault(VehicleModuleType.BIKE_LOCK)

    @TypeConverter
    fun bindingStateToString(value: BindingState): String = value.name

    @TypeConverter
    fun stringToBindingState(value: String): BindingState =
        runCatching { BindingState.valueOf(value) }.getOrDefault(BindingState.ERROR)
}

@Database(
    entities = [
        VehicleEntity::class,
        VehicleModuleEntity::class,
        BikeLockDetailsEntity::class,
        TboxDetailsEntity::class,
        InstrumentDetailsEntity::class,
        SelectedVehicleEntity::class,
        VehicleMigrationStateEntity::class,
        VehicleMigrationFailureEntity::class,
        PendingVehicleMutationEntity::class,
    ],
    version = 7,
    exportSchema = false,
)
@TypeConverters(VehicleTypeConverters::class)
abstract class VehicleDatabase : RoomDatabase() {
    abstract fun vehicleDao(): VehicleDao
}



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

object VehicleDatabaseProvider {
    @Volatile private var instance: VehicleDatabase? = null

    fun get(context: Context): VehicleDatabase = instance ?: synchronized(this) {
        instance ?: androidx.room.Room.databaseBuilder(
            context.applicationContext,
            VehicleDatabase::class.java,
            "gtmap_vehicle.db",
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7).build().also { instance = it }
    }

    fun repository(context: Context): RoomVehicleRepository = RoomVehicleRepository(get(context))

    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE vehicles ADD COLUMN serverVehicleId TEXT")
            database.execSQL("ALTER TABLE vehicles ADD COLUMN syncState TEXT NOT NULL DEFAULT 'LOCAL_ONLY'")
            database.execSQL("ALTER TABLE vehicles ADD COLUMN lastServerSyncAt INTEGER")
            database.execSQL("ALTER TABLE vehicle_modules ADD COLUMN serverModuleId TEXT")
            database.execSQL("ALTER TABLE vehicle_modules ADD COLUMN serverBindingState TEXT NOT NULL DEFAULT 'LOCAL_ONLY'")
            database.execSQL("ALTER TABLE vehicle_modules ADD COLUMN syncState TEXT NOT NULL DEFAULT 'LOCAL_ONLY'")
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_vehicles_serverVehicleId ON vehicles(serverVehicleId)")
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_vehicle_modules_serverModuleId ON vehicle_modules(serverModuleId)")
        }
    }

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("DROP INDEX IF EXISTS index_vehicle_modules_hardwareKey")
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_modules_hardwareKey ON vehicle_modules(hardwareKey)")
        }
    }

    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN hostProductCode TEXT")
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN hostModelCode TEXT")
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN hostVersionHigh INTEGER")
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN hostVersionLow INTEGER")
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN hostModuleVersion INTEGER")
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN hostFirmware TEXT")
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN hostIdentityUpdatedAt INTEGER")
        }
    }

    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS vehicle_pending_mutations (" +
                    "id TEXT NOT NULL PRIMARY KEY, " +
                    "accountId TEXT NOT NULL, " +
                    "entityType TEXT NOT NULL, " +
                    "entityId TEXT NOT NULL, " +
                    "serverEntityId TEXT, " +
                    "operation TEXT NOT NULL, " +
                    "payloadJson TEXT NOT NULL, " +
                    "happenedAtMs INTEGER NOT NULL, " +
                    "state TEXT NOT NULL DEFAULT 'PENDING'" +
                    ")"
            )
            database.execSQL("CREATE INDEX IF NOT EXISTS index_pending_mutations_account_time ON vehicle_pending_mutations(accountId, happenedAtMs)")
        }
    }

    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN statusUpdatedAt INTEGER")
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN statusSource TEXT")
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN poweredOn INTEGER")
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN doorsLocked INTEGER")
            database.execSQL("ALTER TABLE tbox_details ADD COLUMN tailgateOpen INTEGER")
        }
    }

    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE bike_lock_details ADD COLUMN vehicleModelCode TEXT")
            database.execSQL("ALTER TABLE instrument_details ADD COLUMN modelCode TEXT")
        }
    }
}

