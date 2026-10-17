package com.gtapp.gtmap

import android.Manifest

internal fun containsAny(text: String, vararg keywords: String): Boolean {
    return keywords.any { keyword -> text.contains(keyword) }
}

internal fun pairingPermissionMessage(missingPermissions: List<String>): String {
    val names = missingPermissions.map { permission ->
        when (permission) {
            Manifest.permission.BLUETOOTH_CONNECT -> "蓝牙连接"
            Manifest.permission.BLUETOOTH_SCAN -> "蓝牙扫描"
            Manifest.permission.NEARBY_WIFI_DEVICES -> "附近设备"
            Manifest.permission.ACCESS_FINE_LOCATION -> "精确定位"
            else -> "必要"
        }
    }.distinct()
    return "设备配网需要${names.joinToString("、")}权限。请在系统弹窗中点允许，APP 会继续完成配网。"
}

internal fun permissionTypeFor(missingPermissions: List<String>): ManagedPermissionType {
    return when {
        missingPermissions.contains(Manifest.permission.NEARBY_WIFI_DEVICES) ->
            ManagedPermissionType.NearbyDevices
        missingPermissions.contains(Manifest.permission.BLUETOOTH_SCAN) ->
            ManagedPermissionType.BluetoothConnect
        missingPermissions.contains(Manifest.permission.BLUETOOTH_CONNECT) ->
            ManagedPermissionType.BluetoothConnect
        missingPermissions.contains(Manifest.permission.ACCESS_FINE_LOCATION) ->
            ManagedPermissionType.Location
        else -> ManagedPermissionType.BluetoothConnect
    }
}

internal fun permissionTitle(type: ManagedPermissionType): String {
    return when (type) {
        ManagedPermissionType.Location -> "定位权限"
        ManagedPermissionType.Camera -> "相机权限"
        ManagedPermissionType.BluetoothConnect -> "蓝牙连接"
        ManagedPermissionType.NearbyDevices -> "附近设备"
        ManagedPermissionType.Notifications -> "通知权限"
        ManagedPermissionType.NotificationAccess -> "通知访问权"
    }
}

internal fun permissionDisableWarning(type: ManagedPermissionType): String {
    return when (type) {
        ManagedPermissionType.Location -> "关闭后将无法定位当前位置，也无法正常算路和导航。"
        ManagedPermissionType.Camera -> "关闭后将无法扫描设备二维码。"
        ManagedPermissionType.BluetoothConnect -> "关闭后将无法通过蓝牙继续完成设备配对。"
        ManagedPermissionType.NearbyDevices -> "关闭后将无法发现附近设备并完成连接。"
        ManagedPermissionType.Notifications -> "关闭后后台投屏和前台服务提醒可能被系统终止。"
        ManagedPermissionType.NotificationAccess -> "关闭后仪表将无法显示手机来电和当前播放音乐。"
    }
}

