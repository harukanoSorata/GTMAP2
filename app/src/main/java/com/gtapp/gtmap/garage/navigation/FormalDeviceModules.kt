/**
 * 正式车库路由、设备模块与系统能力模型。
 *
 * 边界：车库 UI/导航；不承载设备协议。
 */
package com.gtapp.gtmap.garage.navigation

import android.bluetooth.BluetoothDevice
import android.content.Context
import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockUiState
import com.gtapp.gtmap.device.bikelock.pairing.BikeLockPairingAdapter
import com.gtapp.gtmap.device.instrument.connection.internal.PairingUiState
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteDisplayMode
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingAdapter
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.device.tbox.connection.internal.TboxUiState
import com.gtapp.gtmap.device.tbox.pairing.TboxPairingAdapter
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import com.gtapp.gtmap.ManagedPermissionType
import android.bluetooth.BluetoothAdapter
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build

/**
 * System callback bridge for the formal navigation host.
 *
 * It is deliberately limited to adapter delegation: vehicle binding and command
 * routing remain in the repository and [VehicleRuntimeRouter] layers.
 */
internal object FormalDeviceModules {
    private val bikeLock = BikeLockPairingAdapter()
    private val instrument = InstrumentPairingAdapter()
    private val tbox = TboxPairingAdapter()

    val bikeLockState: StateFlow<BikeLockUiState> get() = bikeLock.productState
    val instrumentState: StateFlow<PairingUiState> get() = instrument.productState
    val tboxState: StateFlow<TboxUiState> get() = tbox.productState

    fun initializeBikeLock(context: Context) = bikeLock.initialize(context)
    fun syncBondedLocks() = bikeLock.syncBondedLocks(persistLegacy = false)
    fun supportedBikeLock(device: BluetoothDevice, assumeBikeLock: Boolean = false): BikeLockDevice? =
        bikeLock.supportedSystemDevice(device, assumeBikeLock)
    fun importBondedBikeLock(device: BikeLockDevice) = bikeLock.importBondedLock(device, persistLegacy = false)
    fun connectSavedBikeLock(device: BikeLockSavedDevice) = bikeLock.connectSavedLock(device, persistLegacy = false)
    fun autoConnectLatestBikeLock() = bikeLock.autoConnectLatest()
    fun onBikeLockForeground() = bikeLock.onAppForeground()
    fun removeBikeLock(device: BikeLockSavedDevice) = bikeLock.removeSavedLock(device)
    fun disconnectBikeLock() = bikeLock.disconnect()
    fun refreshBikeLockIdentity() = bikeLock.refreshIdentity()
    fun refreshBikeLockHostSettings() = bikeLock.refreshHostSettings()
    fun sendBikeLockSetting(settingId: String, command: Int, value: Int) =
        bikeLock.sendSetting(settingId, command, value)
    fun sendBikeLockSettingWithAck(
        settingId: String,
        command: Int,
        value: Int,
        onResult: (Boolean) -> Unit,
    ) = bikeLock.sendSettingWithAck(settingId, command, value, onResult)
    fun setBikeLockModuleName(name: String, onResult: (Boolean) -> Unit) =
        bikeLock.setBleModuleName(name, onResult)
    fun syncBikeLockTpms(onResult: (Boolean) -> Unit) =
        bikeLock.syncBleTpms(onResult)

    fun prepareInstrument(context: Context) = instrument.prepareForAppLaunch(context)
    fun ensureInstrumentLoaded(context: Context) = instrument.ensureRememberedDevicesLoaded(context)
    fun startInstrumentRecovery(context: Context, reason: String) =
        instrument.startRememberedAutoProvisioning(context, reason)
    fun removeInstrument(context: Context, deviceId: String) =
        instrument.removeRememberedDevice(context, deviceId)
    fun disconnectInstrument() = instrument.disconnect()
    fun sendInstrumentDisplayMode(mode: RemoteDisplayMode) = instrument.sendDisplayMode(mode)
    fun sendInstrumentThemeMode(
        mode: RemoteThemeMode,
        effectiveNight: Boolean,
        fallbackTargetIp: String? = null,
    ) = instrument.sendThemeMode(mode, effectiveNight, fallbackTargetIp)
    fun requestInstrumentThemeStatus(fallbackTargetIp: String? = null) =
        instrument.requestRemoteThemeStatus(fallbackTargetIp)
    fun notifyInstrumentMapZoom(zoom: Float, owner: String, fallbackTargetIp: String? = null) =
        instrument.notifyMapZoom(zoom, owner, fallbackTargetIp)
    fun probeInstrument(context: Context, targetIp: String, streamPort: Int) =
        instrument.probeKnownCastTarget(context, targetIp, streamPort)
    fun currentInstrumentDevice(deviceId: String): RememberedInstrumentDevice? {
        val state = instrumentState.value
        if (!state.deviceId.equals(deviceId, ignoreCase = true) ||
            state.discoveredIp.isNullOrBlank() || state.discoveredPort !in 1..65535) return null
        return RememberedInstrumentDevice(
            deviceId = state.deviceId,
            wifiMac = state.wifiMac,
            bleMac = state.bleMac,
            ip = state.discoveredIp,
            port = state.discoveredPort,
            lastSeenAtMillis = state.lastSeenAtMillis,
        )
    }

    fun initializeTbox(context: Context) = tbox.initialize(context)
    fun resetTboxForAccount() = tbox.resetForAccount()
    fun refreshTbox(): Job = tbox.refresh()
    fun unbindTbox(deviceId: String) = tbox.unbind(deviceId)
}

internal enum class FormalGarageRoute {
    Garage,
    Vehicle,
}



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
