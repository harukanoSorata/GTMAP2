/**
 * 仪表配网协议编解码、模型与状态。
 *
 * 边界：仪表设备域；禁止与车锁/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.instrument.connection.internal

import android.annotation.SuppressLint
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import java.net.URLEncoder
import java.util.Locale
import kotlin.random.Random
import com.gtapp.gtmap.screencast.ScreencastProtocol

private const val BLE_CHUNK_DATA_BYTES = 14

    internal fun parseDeviceFirmwareVersion(fields: Map<String, String>): String? {
        return (fields["fw_version"] ?: fields["version"])
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    internal fun parseDeviceFirmwareBuild(fields: Map<String, String>): Int? {
        return fields["fw_build"]?.toIntOrNull() ?: fields["build"]?.toIntOrNull()
    }

    internal fun parseRemoteThemeMode(value: String?): RemoteThemeMode? {
        return when (value?.lowercase(Locale.US)) {
            "day", "light" -> RemoteThemeMode.Day
            "night", "dark" -> RemoteThemeMode.Night
            "auto", "sensor" -> RemoteThemeMode.Auto
            else -> null
        }
    }

    internal fun encodeControlValue(value: String): String {
        return URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
    }

    internal fun parseControlFields(body: String): Map<String, String> {
        return body.split(';')
            .drop(2)
            .mapNotNull { field ->
                val index = field.indexOf('=')
                if (index <= 0 || index >= field.lastIndex) {
                    null
                } else {
                    field.substring(0, index) to field.substring(index + 1)
                }
            }
            .toMap()
    }

    internal fun hotspotStrategyName(forcePlainStart: Boolean): String {
        return when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.O -> "unsupported_api_${Build.VERSION.SDK_INT}"
            Build.VERSION.SDK_INT >= 36 && !forcePlainStart -> "api36_configured_24g"
            Build.VERSION.SDK_INT >= 36 -> "api36_standard_fallback"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> "api33_35_standard"
            else -> "api26_32_standard"
        }
    }

    internal fun isRetryableHotspotStartFailure(reason: Int): Boolean {
        return when (reason) {
            WifiManager.LocalOnlyHotspotCallback.ERROR_GENERIC,
            WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE,
            WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL -> true
            else -> false
        }
    }

    @SuppressLint("NewApi")
    internal fun unquoteWifiValue(value: String?): String {
        return value?.trim()?.trim('"').orEmpty()
    }

    internal fun bandIncludes24GHz(band: Int): Boolean {
        return (band and SoftApConfiguration.BAND_2GHZ) != 0
    }

    @Suppress("DEPRECATION")
    internal fun mergeRememberedDevices(
        preferred: List<RememberedInstrumentDevice>,
        fallback: List<RememberedInstrumentDevice>,
    ): List<RememberedInstrumentDevice> {
        val seen = HashSet<String>()
        return (preferred + fallback).filter { device ->
            device.deviceId.isNotBlank() && seen.add(device.deviceId.trim().uppercase(Locale.US))
        }
    }

    internal fun buildProvisioningChunks(
        payload: InstrumentPairingCode,
        hotspotSsid: String,
        hotspotPassword: String,
        sessionToken: String,
    ): List<String> {
        val body = buildString {
            append("device_id=")
            append(urlEncode(payload.deviceId))
            append("&ssid=")
            append(urlEncode(hotspotSsid))
            append("&password=")
            append(urlEncode(hotspotPassword))
            append("&session=")
            append(urlEncode(sessionToken))
        }

        val chunks = mutableListOf("BEGIN:${body.length}")
        body.chunked(BLE_CHUNK_DATA_BYTES).forEach { chunk ->
            chunks += "DATA:$chunk"
        }
        chunks += "END"
        return chunks
    }

    internal fun urlEncode(value: String): String {
        return URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
    }

    internal fun hotspotFailureReason(reason: Int): String {
        return when (reason) {
            WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED ->
                "系统不允许创建手机本地热点。请关闭系统个人热点/网络共享，确认定位和附近设备权限已允许后重试"
            WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE ->
                "当前无线网络模式与本地热点冲突。请关闭手机无线网络和系统个人热点；荣耀、华为、OPPO、vivo、iQOO、中兴、小米机型可尝试开启飞行模式后手动打开蓝牙再重试"
            WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL ->
                "手机系统没有可用的 2.4GHz 热点信道。请关闭手机无线网络/系统热点后重试，必要时开启飞行模式后手动打开蓝牙"
            else ->
                "手机本地热点启动失败（错误码 $reason）。请关闭手机无线网络/系统热点后重试，必要时开启飞行模式后手动打开蓝牙"
        }
    }

    internal fun isValidIpv4(ip: String): Boolean {
        val parts = ip.trim().split(".")
        if (parts.size != 4) {
            return false
        }
        return parts.all { part ->
            val value = part.toIntOrNull() ?: return@all false
            value in 0..255 && (part == "0" || !part.startsWith("0"))
        }
    }

    internal fun randomSessionToken(): String {
        val bytes = ByteArray(8)
        Random.Default.nextBytes(bytes)
        return bytes.joinToString(separator = "") { value ->
            String.format(Locale.US, "%02X", value.toInt() and 0xFF)
        }
    }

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

internal fun parseDeviceStatus(raw: String): DeviceProvisioningStatus? {
    val values = raw
        .trim()
        .split(';')
        .mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq <= 0 || eq > part.lastIndex) {
                return@mapNotNull null
            }
            part.substring(0, eq) to part.substring(eq + 1)
        }
        .toMap()
    val state = values["state"].orEmpty()
    if (state.isBlank()) {
        return null
    }
    return DeviceProvisioningStatus(
        state = state,
        error = values["error"].orEmpty(),
        session = values["session"].orEmpty(),
        detail = values["detail"].orEmpty(),
    )
}

internal fun DeviceProvisioningStatus.toPhaseText(): String {
    return when (state) {
        "BLE_ADVERTISING" -> "设备 BLE 正在等待配网"
        "BLE_CONNECTED" -> "设备 BLE 已连接"
        "RECEIVING" -> "设备正在接收配网数据"
        "RECEIVED" -> "设备已收到配网信息"
        "BLE_STOPPING" -> "设备正在关闭蓝牙，准备连接无线网络"
        "LAST_WIFI_ERROR", "WIFI_FAILED" -> "设备无线网络连接失败，已回退蓝牙"
        else -> detail.ifBlank { "设备状态：$state" }
    }
}

internal fun DeviceProvisioningStatus.toUserFacingText(): String {
    val readableError = error.takeIf { it.isNotBlank() && it != "NONE" }
    val readableDetail = detail.takeIf { it.isNotBlank() }
    return when {
        state == "LAST_WIFI_ERROR" || state == "WIFI_FAILED" -> buildString {
            append("投屏仪表无线网络连接失败")
            if (readableError != null) {
                append("：")
                append(readableError)
            }
            if (readableDetail != null) {
                append("（")
                append(readableDetail)
                append("）")
            }
        }
        readableError != null -> "投屏仪表状态 $state：$readableError"
        readableDetail != null -> "投屏仪表状态 $state：$readableDetail"
        else -> "投屏仪表状态：$state"
    }
}

internal fun DeviceProvisioningStatus.toHandoverFailureText(fallbackDetail: String): String {
    if (!isBleFallbackAfterHandover()) {
        return toUserFacingText()
    }
    return "$fallbackDetail；投屏仪表已回到蓝牙，但无线网络没有接入手机热点。请确认手机热点为 2.4GHz，必要时先关闭手机无线网络后重试"
}

internal fun DeviceProvisioningStatus.isBleFallbackAfterHandover(): Boolean {
    return state == "BLE_CONNECTED" || state == "BLE_ADVERTISING"
}

internal data class DeviceProvisioningStatus(
    val state: String,
    val error: String,
    val session: String,
    val detail: String,
)
