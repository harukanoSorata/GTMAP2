package com.gtapp.gtmap.vehicle.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.gtapp.gtmap.vehicle.domain.BindingState
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType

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

