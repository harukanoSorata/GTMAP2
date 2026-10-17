package com.gtapp.gtmap.vehicle

import com.gtapp.gtmap.LocalAccountState
import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import com.gtapp.gtmap.vehicle.runtime.AccountScopeResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AccountScopeResolverTest {
    @Test fun `logged in server id is preferred`() {
        assertEquals(
            "remote:user-1",
            AccountScopeResolver.resolve(LocalAccountState(accountId = "user-1", loggedIn = true))
        )
    }

    @Test fun `legacy phones are isolated and never expose the phone`() {
        val first = AccountScopeResolver.resolve(LocalAccountState(phone = "13800138000", loggedIn = true))
        val second = AccountScopeResolver.resolve(LocalAccountState(phone = "13900139000", loggedIn = true))
        assertNotEquals(first, second)
        assertEquals("guest", AccountScopeResolver.resolve(LocalAccountState(loggedIn = false)))
        assertEquals(false, first.contains("13800138000"))
        assertEquals(false, first == VehicleIdentity.GUEST_ACCOUNT_ID)
    }
}
