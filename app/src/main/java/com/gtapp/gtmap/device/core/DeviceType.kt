package com.gtapp.gtmap.device.core

/** Product families supported by the device layer. */
enum class DeviceType(val wireName: String) {
    BIKE_LOCK("BIKE_LOCK"),
    INSTRUMENT("INSTRUMENT"),
    TBOX("TBOX"),
    UNKNOWN("UNKNOWN"),
    ;

    val isSupported: Boolean
        get() = this != UNKNOWN

    companion object {
        fun fromWireName(value: String?): DeviceType? {
            val normalized = value?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.wireName == normalized }
        }
    }
}
