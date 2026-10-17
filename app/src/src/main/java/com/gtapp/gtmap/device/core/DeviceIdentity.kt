package com.gtapp.gtmap.device.core

import java.util.Locale

/** Stable, non-secret identity information discovered from a physical device. */
data class DeviceIdentity(
    val type: DeviceType,
    val hardwareKey: String,
    val displayName: String? = null,
    val modelCode: String? = null,
    val serialNumber: String? = null,
    val imei: String? = null,
    val macAddress: String? = null,
    val firmwareVersion: String? = null,
) {
    init {
        require(type.isSupported) { "A supported device type is required" }
        require(hardwareKey.isNotBlank()) { "hardwareKey must not be blank" }
    }

    /** Alias used by the TBOX API and existing device records. */
    val moduleSn: String?
        get() = serialNumber

    /** Returns a copy with identifiers normalized for comparisons and persistence. */
    fun normalized(): DeviceIdentity = copy(
        hardwareKey = normalizeHardwareKey(hardwareKey),
        displayName = displayName?.trim()?.takeIf { it.isNotEmpty() },
        modelCode = modelCode?.trim()?.takeIf { it.isNotEmpty() },
        serialNumber = serialNumber?.trim()?.takeIf { it.isNotEmpty() },
        imei = imei?.trim()?.takeIf { it.isNotEmpty() },
        macAddress = macAddress?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() },
        firmwareVersion = firmwareVersion?.trim()?.takeIf { it.isNotEmpty() },
    )

    companion object {
        fun normalizeHardwareKey(value: String): String =
            value.trim().uppercase(Locale.ROOT)
    }
}
