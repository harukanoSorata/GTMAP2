package com.gtapp.gtmap.bikelock

import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockConnectionMode
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockConnectionModePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeLockConnectionModePolicyTest {
    @Test
    fun unavailableSystemTransportAlwaysStartsAppDirect() {
        assertEquals(
            BikeLockConnectionMode.APP_DIRECT,
            BikeLockConnectionModePolicy.initialMode(
                systemTransportAvailable = false,
                systemTransportConnected = true,
            ),
        )
    }

    @Test
    fun usableSystemTransportStartsSystemOnlyWhenConnected() {
        assertEquals(
            BikeLockConnectionMode.SYSTEM,
            BikeLockConnectionModePolicy.initialMode(true, true),
        )
        assertEquals(
            BikeLockConnectionMode.APP_DIRECT,
            BikeLockConnectionModePolicy.initialMode(true, false),
        )
    }

    @Test
    fun confirmedDisconnectIsAlwaysAppDirect() {
        assertEquals(
            BikeLockConnectionMode.APP_DIRECT,
            BikeLockConnectionModePolicy.modeAfterConfirmedDisconnect(),
        )
    }

    @Test
    fun systemDisconnectRequiresFullGracePeriod() {
        assertFalse(BikeLockConnectionModePolicy.systemDisconnectConfirmed(1_000L, 1_499L, 500L))
        assertTrue(BikeLockConnectionModePolicy.systemDisconnectConfirmed(1_000L, 1_500L, 500L))
    }
}
