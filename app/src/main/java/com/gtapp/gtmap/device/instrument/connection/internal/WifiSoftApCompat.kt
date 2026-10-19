/**
 * 不同 Android 版本的 Wi-Fi 热点兼容层。
 *
 * 边界：仪表设备域；禁止与车锁/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.instrument.connection.internal

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.gtapp.gtmap.core.GtLog
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiConfiguration
import android.util.SparseIntArray
import java.util.Locale












internal fun isLocalOnlyHotspotSupported(): Boolean {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
}

/**
 * Builds a stable 2.4GHz SoftApConfiguration using reflection.
 *
 * The SDK 36 `android.jar` only exposes a tiny subset of
 * SoftApConfiguration.Builder (constructor/build/setChannels), while the
 * runtime methods setSsid/setPassphrase/setBand are public on Android 11+.
 * Reflection keeps this working across the SDK stub differences and falls back
 * to the system-generated hotspot when anything is unavailable.
 */
internal fun buildStableSoftApConfiguration(
    ssid: String,
    passphrase: String,
): SoftApConfiguration? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
    return runCatching {
        val builder = SoftApConfiguration.Builder()
        val setSsid = builder.javaClass.methods.firstOrNull {
            it.name == "setSsid" && it.parameterTypes.size == 1
        } ?: return null
        setSsid.invoke(builder, ssid)
        val securityType = runCatching {
            SoftApConfiguration::class.java
                .getField("SECURITY_TYPE_WPA2_PSK")
                .getInt(null)
        }.getOrDefault(1)
        builder.javaClass.methods.firstOrNull {
            it.name == "setPassphrase" && it.parameterTypes.size == 2
        }?.invoke(builder, passphrase, securityType)
        val band2Ghz = runCatching {
            SoftApConfiguration::class.java.getField("BAND_2GHZ").getInt(null)
        }.getOrDefault(1)
        builder.javaClass.methods.firstOrNull {
            it.name == "setBand" && it.parameterTypes.size == 1
        }?.invoke(builder, band2Ghz)
        builder.build()
    }.getOrNull()
}
internal fun unsupportedLocalOnlyHotspotText(): String {
    return "当前手机系统版本过低，APP 本地热点配网需要 Android 8.0 或更高版本"
}
internal fun hotspotConfigSsid(config: Any?): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && config is SoftApConfiguration) {
        return config.ssid.orEmpty()
    }
    @Suppress("DEPRECATION")
    if (config is WifiConfiguration) {
        return unquoteWifiValue(config.SSID)
    }
    return reflectNoArg(config ?: return "", "getSsid")?.toString().orEmpty()
}
internal fun hotspotConfigPassphrase(config: Any?): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && config is SoftApConfiguration) {
        return config.passphrase.orEmpty()
    }
    @Suppress("DEPRECATION")
    if (config is WifiConfiguration) {
        return unquoteWifiValue(config.preSharedKey)
    }
    return reflectNoArg(config ?: return "", "getPassphrase")?.toString().orEmpty()
}
@Suppress("DEPRECATION")
internal fun isXiaomiLikeDevice(): Boolean {
    val vendor = "${Build.MANUFACTURER} ${Build.BRAND} ${Build.MODEL}".lowercase(Locale.US)
    return "xiaomi" in vendor || "redmi" in vendor || "poco" in vendor
}
internal fun describeSoftApConfiguration(config: Any?): String {
    if (config == null) {
        return "config=unavailable"
    }
    val parts = listOfNotNull(
        reflectNoArg(config, "getSecurityType")?.let { "security=$it" },
        reflectNoArg(config, "getBand")?.let { "band=$it" },
        reflectNoArg(config, "getChannel")?.let { "channel=$it" },
        reflectNoArg(config, "getChannels")?.let { "channels=${describeChannels(it)}" },
    )
    return if (parts.isEmpty()) {
        "config=limited"
    } else {
        parts.joinToString(prefix = "config[", separator = " ", postfix = "]")
    }
}
internal fun reflectNoArg(target: Any, methodName: String): Any? {
    return runCatching {
        target.javaClass.methods
            .firstOrNull { it.name == methodName && it.parameterTypes.isEmpty() }
            ?.invoke(target)
    }.getOrNull()
}
internal fun reflectIntField(target: Any, fieldName: String): Int? {
    return runCatching {
        val field = target.javaClass.fields.firstOrNull { it.name == fieldName }
            ?: target.javaClass.declaredFields.firstOrNull { it.name == fieldName }
            ?: return@runCatching null
        field.isAccessible = true
        field.get(target) as? Int
    }.getOrNull()
}
internal fun describeChannels(value: Any): String {
    if (value is SparseIntArray) {
        return buildString {
            append("{")
            for (index in 0 until value.size()) {
                if (index > 0) {
                    append(",")
                }
                append(value.keyAt(index))
                append("=")
                append(value.valueAt(index))
            }
            append("}")
        }
    }
    return value.toString()
}
internal fun isUserHotspotEnabled(context: Context): Boolean {
    val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)
        ?: return false
    val enabled = runCatching {
        val method = wifiManager.javaClass.methods.firstOrNull {
            it.name == "isWifiApEnabled" && it.parameterTypes.isEmpty()
        } ?: return@runCatching false
        method.invoke(wifiManager) as? Boolean ?: false
    }.getOrDefault(false)
    if (enabled) {
        return true
    }
    val apState = runCatching {
        val method = wifiManager.javaClass.methods.firstOrNull {
            it.name == "getWifiApState" && it.parameterTypes.isEmpty()
        } ?: return@runCatching null
        method.invoke(wifiManager) as? Int
    }.getOrNull()
    return apState == 12 || apState == 13
}

internal fun currentWifiFrequencyMhz(
    context: Context,
    capabilities: NetworkCapabilities,
): Int {
    val fromTransportInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        (capabilities.transportInfo as? WifiInfo)?.frequency ?: 0
    } else {
        0
    }
    if (fromTransportInfo > 0) {
        return fromTransportInfo
    }
    val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)
        ?: return 0
    return runCatching { wifiManager.connectionInfo?.frequency ?: 0 }.getOrDefault(0)
}


private const val TAG = "GtPairing"
private const val WIFI_5GHZ_MIN_FREQUENCY_MHZ = 4900

internal fun non24GHzHotspotReason(config: Any?): String? {
    if (config == null) {
        GtLog.w(TAG, "LocalOnlyHotspot config unavailable; continuing without 2.4GHz verification")
        return null
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && config is SoftApConfiguration) {
        val channels = reflectNoArg(config, "getChannels")
        if (channels is SparseIntArray && channels.size() > 0) {
            var has24GHzBand = false
            for (index in 0 until channels.size()) {
                if (bandIncludes24GHz(channels.keyAt(index))) {
                    has24GHzBand = true
                    break
                }
            }
            if (!has24GHzBand) {
                return "channels=${describeChannels(channels)}"
            }
            return null
        }

        val channel = reflectNoArg(config, "getChannel") as? Int
        if (channel != null && channel > 14) {
            return "channel=$channel"
        }

        val bands = reflectNoArg(config, "getBands")
        if (bands is IntArray && bands.isNotEmpty()) {
            if (bands.none { bandIncludes24GHz(it) }) {
                return "bands=${bands.joinToString(prefix = "[", postfix = "]")}"
            }
            return null
        }

        val band = reflectNoArg(config, "getBand") as? Int
        if (band != null) {
            if (!bandIncludes24GHz(band)) {
                return "band=$band"
            }
            return null
        }
    }

    @Suppress("DEPRECATION")
    if (config is WifiConfiguration) {
        val channel = reflectIntField(config, "apChannel")
        if (channel != null && channel > 14) {
            return "legacyChannel=$channel"
        }
        val band = reflectIntField(config, "apBand")
        if (band == 1) {
            return "legacyBand=$band"
        }
    }

    GtLog.w(TAG, "LocalOnlyHotspot band unknown; continuing without 2.4GHz verification")
    return null
}

internal fun activeWifiHotspotCompatibilityError(context: Context): String? {
    val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
        ?: return null
    val activeNetwork = connectivityManager.activeNetwork ?: return null
    val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return null
    if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
        return null
    }

    val frequency = currentWifiFrequencyMhz(context, capabilities)
    if (frequency >= WIFI_5GHZ_MIN_FREQUENCY_MHZ) {
        return "当前手机正连接 ${frequency}MHz 的 5GHz 无线网络，部分机型会把本地热点强制切到 5GHz，投屏仪表无法扫描。请先关闭手机无线网络后再配网"
    }
    if (frequency <= 0 && isXiaomiLikeDevice()) {
        return "当前小米/红米手机正在连接无线网络，系统可能把本地热点切到 5GHz。请先关闭手机无线网络后再配网"
    }
    return null
}

