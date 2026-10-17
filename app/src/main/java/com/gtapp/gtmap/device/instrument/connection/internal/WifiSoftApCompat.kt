package com.gtapp.gtmap.device.instrument.connection.internal

import android.content.Context
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiConfiguration
import android.util.SparseIntArray
import java.util.Locale












internal fun isLocalOnlyHotspotSupported(): Boolean {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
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

