package com.gtapp.gtmap

import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockUiState
import com.gtapp.gtmap.device.tbox.connection.internal.TboxUiState
import com.gtapp.gtmap.garage.GarageVehicleUi
import com.gtapp.gtmap.garage.garageDisplayName
import com.gtapp.gtmap.vehicle.ui.GarageUiState

internal fun buildGarageVehicles(
    garageState: GarageUiState,
    selectedActiveBikeLock: BikeLockSavedDevice?,
    bikeLockState: BikeLockUiState,
    tboxState: TboxUiState,
): List<GarageVehicleUi> = garageState.vehicles.map { vehicle ->
                    val lockAddress = vehicle.bikeLockAddress
                    val lockConnected = lockAddress != null &&
                        lockAddress.equals(selectedActiveBikeLock?.address, ignoreCase = true) &&
                        bikeLockState.isReady
                    val tboxConnected = vehicle.tboxHardwareKey?.let { key ->
                        val id = key.substringAfter("TBOX_ID:", "").takeIf { it != key }
                        id != null && tboxState.devices.any { it.id == id && it.online }
                    } == true
                    GarageVehicleUi(
                        id = vehicle.id,
                        name = garageDisplayName(vehicle.displayName ?: vehicle.displayCode),
                        modelLabel = vehicle.profileKey.orEmpty(),
                        connectionLabel = when {
                            lockConnected -> "已连接"
                            tboxConnected -> "在线"
                            vehicle.moduleTypes.isNotEmpty() -> "已添加"
                            else -> "未配置"
                        },
                        connected = lockConnected || tboxConnected,
                        bikeLockAddress = lockAddress,
                        moduleTypes = vehicle.moduleTypes,
                    )
                }
