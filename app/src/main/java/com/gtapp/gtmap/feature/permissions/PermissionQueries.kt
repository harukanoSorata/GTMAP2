package com.gtapp.gtmap

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Runtime permission queries shared by the Activity and feature hosts. */
internal object PermissionQueries {
    fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasLocationPermission(context: Context, locationPermissions: Array<String>): Boolean =
        locationPermissions.any { permission -> hasPermission(context, permission) }

    fun hasFineLocationPermission(context: Context): Boolean =
        hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)

    fun missingPairingRuntimePermissions(context: Context): List<String> {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES)
        ) {
            permissions += Manifest.permission.NEARBY_WIFI_DEVICES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
        ) {
            permissions += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !hasPermission(context, Manifest.permission.BLUETOOTH_SCAN)
        ) {
            permissions += Manifest.permission.BLUETOOTH_SCAN
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
            !hasFineLocationPermission(context)
        ) {
            permissions += Manifest.permission.ACCESS_FINE_LOCATION
        }
        return permissions
    }

    fun missingBikeLockRuntimePermissions(context: Context): List<String> {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (!hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)) {
                permissions += Manifest.permission.BLUETOOTH_CONNECT
            }
            if (!hasPermission(context, Manifest.permission.BLUETOOTH_SCAN)) {
                permissions += Manifest.permission.BLUETOOTH_SCAN
            }
        } else if (!hasFineLocationPermission(context)) {
            permissions += Manifest.permission.ACCESS_FINE_LOCATION
        }
        return permissions
    }

    fun permissionsFor(
        type: ManagedPermissionType,
        locationPermissions: Array<String>,
    ): List<String> = when (type) {
        ManagedPermissionType.Location -> locationPermissions.toList()
        ManagedPermissionType.Camera -> listOf(Manifest.permission.CAMERA)
        ManagedPermissionType.BluetoothConnect -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
                )
            } else {
                emptyList()
            }
        }
        ManagedPermissionType.NearbyDevices -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            } else {
                emptyList()
            }
        }
        ManagedPermissionType.Notifications -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                listOf(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                emptyList()
            }
        }
        ManagedPermissionType.NotificationAccess -> emptyList()
    }
}
