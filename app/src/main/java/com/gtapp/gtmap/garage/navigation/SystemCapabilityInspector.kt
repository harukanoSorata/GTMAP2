package com.gtapp.gtmap.garage.navigation

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build

/** System-only checks shared by pairing readiness and permission surfaces. */
internal object SystemCapabilityInspector {
    internal enum class WifiBand {
        Disabled,
        Band2G4,
        Band5G,
        Band6G,
        Unknown
    }

    fun isBluetoothEnabled(adapter: BluetoothAdapter): Boolean =
        runCatching { adapter.isEnabled }.getOrDefault(false)

    fun isLocationServicesEnabled(context: Context): Boolean {
        val manager = context.getSystemService(LocationManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            manager.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    fun isUserHotspotEnabled(context: Context): Boolean {
        val manager = context.applicationContext.getSystemService(WifiManager::class.java)
            ?: return false
        val enabled = runCatching {
            val method = manager.javaClass.methods.firstOrNull {
                it.name == "isWifiApEnabled" && it.parameterTypes.isEmpty()
            } ?: return@runCatching false
            method.invoke(manager) as? Boolean ?: false
        }.getOrDefault(false)
        if (enabled) return true
        val apState = runCatching {
            val method = manager.javaClass.methods.firstOrNull {
                it.name == "getWifiApState" && it.parameterTypes.isEmpty()
            } ?: return@runCatching null
            method.invoke(manager) as? Int
        }.getOrNull()
        return apState == 12 || apState == 13
    }

    fun hasValidatedNetwork(context: Context): Boolean {
        val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
            ?: return false
        val network = runCatching { manager.activeNetwork }.getOrNull() ?: return false
        val capabilities = runCatching { manager.getNetworkCapabilities(network) }.getOrNull()
            ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun isWifiConnected(context: Context): Boolean {
        val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
            ?: return false
        val network = runCatching { manager.activeNetwork }.getOrNull() ?: return false
        val capabilities = runCatching { manager.getNetworkCapabilities(network) }.getOrNull()
            ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    @Suppress("DEPRECATION")
    fun connectedWifiBand(context: Context): WifiBand {
        val manager = context.applicationContext.getSystemService(WifiManager::class.java)
            ?: return WifiBand.Unknown
        if (!runCatching { manager.isWifiEnabled }.getOrDefault(false)) {
            return WifiBand.Disabled
        }
        val frequency = runCatching { manager.connectionInfo?.frequency ?: -1 }
            .getOrDefault(-1)
        return when (frequency) {
            in 2400..2500 -> WifiBand.Band2G4
            in 4900..5899 -> WifiBand.Band5G
            in 5900..7125 -> WifiBand.Band6G
            else -> WifiBand.Unknown
        }
    }
}

