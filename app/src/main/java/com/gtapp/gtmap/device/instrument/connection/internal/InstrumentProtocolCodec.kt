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

