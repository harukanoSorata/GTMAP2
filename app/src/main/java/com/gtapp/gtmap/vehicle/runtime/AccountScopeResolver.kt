package com.gtapp.gtmap.vehicle.runtime

import com.gtapp.gtmap.LocalAccountState
import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import java.security.MessageDigest

/** Resolves a stable local database scope without exposing a password or token. */
object AccountScopeResolver {
    fun resolve(account: LocalAccountState): String {
        if (!account.loggedIn) return VehicleIdentity.GUEST_ACCOUNT_ID
        return resolveGarageScope(account)
    }

    /**
     * Resolves the local owner of a garage. Logout removes authentication, not
     * the user's locally cached vehicles, so this deliberately does not depend
     * on [LocalAccountState.loggedIn]. Network operations must still use
     * [LocalAccountState.loggedIn] as their authorization gate.
     */
    fun resolveGarageScope(account: LocalAccountState): String {
        account.accountId.trim().takeIf { it.isNotEmpty() }?.let { return "remote:$it" }
        val phone = account.phone.trim()
        if (phone.isNotEmpty()) return "local:${sha256(phone)}"
        val username = account.username.trim()
        if (username.isNotEmpty()) return "local:${sha256(username)}"
        return VehicleIdentity.GUEST_ACCOUNT_ID
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }
}
