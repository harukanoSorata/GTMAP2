/**
 * 仪表本地热点凭据。
 *
 * 边界：仪表设备域；只负责 APP 侧 LocalOnlyHotspot 的固定 SSID/密码。
 *
 * 目的：LocalOnlyHotspot 的默认 SSID 每次启动都会变化，导致每次冷启动都要
 * 重新走一遍 BLE 配网。使用固定凭据后，已配网仪表可以在热点重建后自动回连，
 * 启动时只需要等待局域网发现包，不再重复 BLE 配网。
 */
package com.gtapp.gtmap.device.instrument.connection.internal

import android.content.Context
import java.util.Locale
import java.util.UUID

internal object InstrumentLocalHotspotCredentials {
    private const val PREFS_NAME = "gtmap_instrument_hotspot"
    private const val KEY_SSID = "ssid"
    private const val KEY_PASSPHRASE = "passphrase"

    /**
     * Returns the stable credentials for this phone. They are generated once and
     * reused for every provisioning/hotspot start. On Android < 11 the system
     * API cannot force an SSID, so callers keep using the system-generated
     * values there.
     */
    @Synchronized
    fun ensure(context: Context): Pair<String, String> {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedSsid = prefs.getString(KEY_SSID, null)?.trim()
        val savedPassphrase = prefs.getString(KEY_PASSPHRASE, null)?.trim()
        if (!savedSsid.isNullOrBlank() && !savedPassphrase.isNullOrBlank()) {
            return savedSsid to savedPassphrase
        }
        val random = UUID.randomUUID().toString().replace("-", "")
        val ssid = "GT-" + random.take(6).uppercase(Locale.US)
        val passphrase = random.take(12)
        prefs.edit()
            .putString(KEY_SSID, ssid)
            .putString(KEY_PASSPHRASE, passphrase)
            .apply()
        return ssid to passphrase
    }
}
