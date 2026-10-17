package com.gtapp.gtmap.device.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

/**
 * Android/OEM BLE stacks are prone to GATT 133 and callback cross-talk when
 * two modules create a GATT at the same instant. This gate serializes only
 * the connection-establishment critical section; normal LAN and protocol
 * monitoring remain independent.
 */
internal object BluetoothOperationGate {
    private val mutex = Mutex()
    @Volatile
    var isBusy: Boolean = false
        private set

    suspend fun <T> withConnectionStart(block: suspend () -> T): T = mutex.withLock {
        isBusy = true
        try {
            block()
        } finally {
            isBusy = false
        }
    }
}
