package com.gtapp.gtmap.vehicle.data

import android.content.Context
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
