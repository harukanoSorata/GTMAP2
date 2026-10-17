package com.gtapp.gtmap.vehicle.data

import androidx.room.Entity
import androidx.room.PrimaryKey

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
