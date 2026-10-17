package com.gtapp.gtmap.device.instrument.connection.internal

import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.screencast.ScreencastProtocol

enum class PairingStatus {
    Idle,
    StartingHotspot,
    ConnectingBluetooth,
    DiscoveringBluetoothService,
    ProvisioningDevice,
    BluetoothHandover,
    WaitingForDevice,
    DeviceReady,
    LinkUnstable,
    AutoReconnecting,
    Error,
}

enum class RemoteDisplayMode(val wireValue: String) {
    Ota("ota"),
}

enum class RemoteThemeMode(val wireValue: String) {
    Day("day"),
    Night("night"),
    Auto("auto"),
}

data class RemoteThemeStatus(
    val theme: RemoteThemeMode = RemoteThemeMode.Day,
    val effectiveNight: Boolean = false,
    val owner: String = "phone",
    val seq: Long = 0L,
    val lastUpdatedAtMillis: Long = 0L,
)

data class RemoteMapZoomStatus(
    val zoomX10: Int = 160,
    val seq: Long = 0L,
    val owner: String = "esp32",
    val lastUpdatedAtMillis: Long = 0L,
)

data class RemoteMapZoomCommand(
    val deltaX10: Int = 0,
    val seq: Long = 0L,
    val source: String = "esp32",
    val lastUpdatedAtMillis: Long = 0L,
)

data class PairingUiState(
    val status: PairingStatus = PairingStatus.Idle,
    val deviceId: String = "",
    val wifiMac: String = "",
    val bleMac: String = "",
    val hotspotSsid: String = "",
    val hotspotPassword: String = "",
    val discoveredIp: String? = null,
    val discoveredPort: Int = ScreencastProtocol.UDP_DATA_PORT,
    val discoveryGeneration: Long = 0L,
    val errorDetail: String? = null,
    val phaseDetail: String? = null,
    val deviceStatusText: String? = null,
    val connectionRetryCount: Int = 0,
    val lastSeenAtMillis: Long = 0L,
    val rememberedDevices: List<RememberedInstrumentDevice> = emptyList(),
    val remoteThemeStatus: RemoteThemeStatus = RemoteThemeStatus(),
    val remoteMapZoomStatus: RemoteMapZoomStatus = RemoteMapZoomStatus(),
    val remoteMapZoomCommand: RemoteMapZoomCommand = RemoteMapZoomCommand(),
    val deviceFirmwareVersion: String? = null,
    val deviceFirmwareBuild: Int? = null,
    val deviceDisplayMode: String? = null,
    val deviceBrightness: Int? = null,
)
