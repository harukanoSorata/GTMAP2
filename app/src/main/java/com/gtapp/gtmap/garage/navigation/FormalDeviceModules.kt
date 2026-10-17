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
    fun sendBikeLockSetting(settingId: String, command: Int, value: Int) =
        bikeLock.sendSetting(settingId, command, value)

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

