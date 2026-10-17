/**
 * 车辆/模块/迁移 Room 实体。
 *
 * 边界：车辆域数据/运行时；设备协议在 device 层。
 */
package com.gtapp.gtmap.vehicle.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.gtapp.gtmap.vehicle.domain.BindingState
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType

@Entity(
    tableName = "vehicles",
    indices = [
        Index(value = ["accountId", "displayCode"], unique = true),
        Index(value = ["accountId", "lastUsedAt"]),
        Index(value = ["serverVehicleId"], unique = true),
    ],
)
data class VehicleEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val displayCode: String,
    val displayName: String? = null,
    val profileKey: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val lastUsedAt: Long? = null,
    val serverVehicleId: String? = null,
    val syncState: String = "LOCAL_ONLY",
    val lastServerSyncAt: Long? = null,
)

@Entity(
    tableName = "vehicle_modules",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["id"],
            childColumns = ["vehicleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["vehicleId", "type"], unique = true),
        // Hardware can be used by different accounts. Account-level duplicate
        // protection is enforced transactionally by RoomVehicleRepository.
        Index(value = ["hardwareKey"]),
        Index(value = ["serverModuleId"], unique = true),
    ],
)
data class VehicleModuleEntity(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val type: VehicleModuleType,
    val hardwareKey: String,
    val displayName: String? = null,
    val modelCode: String? = null,
    val bindingState: BindingState = BindingState.BOUND,
    val verifiedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val serverModuleId: String? = null,
    val serverBindingState: String = "LOCAL_ONLY",
    val syncState: String = "LOCAL_ONLY",
)

@Entity(
    tableName = "bike_lock_details",
    foreignKeys = [
        ForeignKey(
            entity = VehicleModuleEntity::class,
            parentColumns = ["id"],
            childColumns = ["moduleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class BikeLockDetailsEntity(
    @PrimaryKey val moduleId: String,
    val address: String,
    val profile: String,
    val vehicleBrand: String? = null,
    val vehicleVersion: Int? = null,
    val vehicleHostsUpVersion: Int? = null,
    val vehiclePageKey: String? = null,
    val vehicleImageAsset: String? = null,
    val systemBonded: Boolean,
    val identityConfirmedAt: Long = 0L,
    val lastSuccessfulConnectionAt: Long = 0L,
    val lastSelectedAt: Long = 0L,
    val vehicleModelCode: String? = null,
)

@Entity(
    tableName = "tbox_details",
    foreignKeys = [
        ForeignKey(
            entity = VehicleModuleEntity::class,
            parentColumns = ["id"],
            childColumns = ["moduleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class TboxDetailsEntity(
    @PrimaryKey val moduleId: String,
    val serverDeviceId: String,
    val moduleSn: String? = null,
    val imei: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationUpdatedAt: Long? = null,
    val hostProductCode: String? = null,
    val hostModelCode: String? = null,
    val hostVersionHigh: Int? = null,
    val hostVersionLow: Int? = null,
    val hostModuleVersion: Int? = null,
    val hostFirmware: String? = null,
    val hostIdentityUpdatedAt: Long? = null,
    val statusUpdatedAt: Long? = null,
    val statusSource: String? = null,
    val poweredOn: Boolean? = null,
    val doorsLocked: Boolean? = null,
    val tailgateOpen: Boolean? = null,
)

@Entity(
    tableName = "instrument_details",
    foreignKeys = [
        ForeignKey(
            entity = VehicleModuleEntity::class,
            parentColumns = ["id"],
            childColumns = ["moduleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class InstrumentDetailsEntity(
    @PrimaryKey val moduleId: String,
    val deviceId: String,
    val wifiMac: String? = null,
    val bleMac: String? = null,
    val ip: String? = null,
    val port: Int? = null,
    val firmwareVersion: Int? = null,
    val lastSeenAt: Long = 0L,
    val modelCode: String? = null,
)

@Entity(tableName = "selected_vehicles")
data class SelectedVehicleEntity(
    @PrimaryKey val accountId: String,
    val vehicleId: String,
    val updatedAt: Long,
)

@Entity(tableName = "vehicle_migration_state")
data class VehicleMigrationStateEntity(
    @PrimaryKey val scope: String,
    val version: Int,
    val status: String,
    val ownerAccountId: String = "",
    val completedAt: Long,
    val failedCount: Int,
)

@Entity(
    tableName = "vehicle_migration_failures",
    primaryKeys = ["scope", "hardwareKey"],
)
data class VehicleMigrationFailureEntity(
    val scope: String,
    val hardwareKey: String,
    val error: String,
    val recordedAt: Long,
)



@Entity(tableName = "vehicle_pending_mutations")
data class PendingVehicleMutationEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val entityType: String,
    val entityId: String,
    val serverEntityId: String? = null,
    val operation: String,
    val payloadJson: String,
    val happenedAtMs: Long,
    val state: String = "PENDING",
)

