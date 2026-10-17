package com.gtapp.gtmap.device.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
