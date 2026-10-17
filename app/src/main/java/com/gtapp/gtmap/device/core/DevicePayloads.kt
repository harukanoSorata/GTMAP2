package com.gtapp.gtmap.device.core

/** Pairing methods are descriptive only; each product decides which methods it supports. */
enum class DevicePairingMethod {
    BLE_DIRECT,
    ANDROID_SYSTEM_BOND,
    QR_CODE,
    IMPORTED,
}

data class DevicePairingRequest(
    val preferredMethod: DevicePairingMethod? = null,
    val accountId: String? = null,
    val vehicleId: String? = null,
    val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) {
    init {
        accountId?.let { require(it.isNotBlank()) { "accountId must not be blank" } }
        vehicleId?.let { require(it.isNotBlank()) { "vehicleId must not be blank" } }
        require(timeoutMillis > 0L) { "timeoutMillis must be positive" }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS: Long = 30_000L
    }
}
