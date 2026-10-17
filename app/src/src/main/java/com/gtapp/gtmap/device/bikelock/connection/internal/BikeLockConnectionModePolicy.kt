package com.gtapp.gtmap.device.bikelock.connection.internal

/** Pure policy so connection ownership cannot oscillate between transports. */
internal object BikeLockConnectionModePolicy {
    fun initialMode(
        systemTransportAvailable: Boolean,
        systemTransportConnected: Boolean,
    ): BikeLockConnectionMode = if (systemTransportAvailable && systemTransportConnected) {
        BikeLockConnectionMode.SYSTEM
    } else {
        BikeLockConnectionMode.APP_DIRECT
    }

    fun modeAfterConfirmedDisconnect(): BikeLockConnectionMode = BikeLockConnectionMode.APP_DIRECT

    fun systemDisconnectConfirmed(
        firstMissingAtElapsedMillis: Long?,
        nowElapsedMillis: Long,
        graceMillis: Long,
    ): Boolean = firstMissingAtElapsedMillis != null &&
        nowElapsedMillis - firstMissingAtElapsedMillis >= graceMillis
}
