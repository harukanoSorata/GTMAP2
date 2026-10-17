package com.gtapp.gtmap.garage.navigation

import com.gtapp.gtmap.ManagedPermissionType

internal enum class PairingReadinessAction {
    None,
    RequestRuntimePermissions,
    RequestEnableBluetooth,
    OpenBluetoothSettings,
    OpenLocationSettings,
    OpenWirelessSettings,
    OpenAppPermissionSettings
}

internal data class PairingReadinessCheck(
    val ready: Boolean,
    val action: PairingReadinessAction = PairingReadinessAction.None,
    val title: String = "",
    val message: String = "",
    val confirmLabel: String = "知道了",
    val missingPermissions: List<String> = emptyList()
)

internal data class PairingFailureAdvice(
    val title: String,
    val message: String,
    val action: PairingReadinessAction = PairingReadinessAction.None,
    val confirmLabel: String = "知道了",
    val dismissLabel: String? = null,
    val permissionType: ManagedPermissionType? = null
)
