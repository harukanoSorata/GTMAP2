package com.gtapp.gtmap.device.tbox.pairing

import java.util.Locale

/** Pure TBOX identifier parser. Network binding is deliberately outside this file. */
object TboxCodeParser {
    private val imeiPattern = Regex("^\\d{15}$")

    fun parse(raw: String?): TboxIdentifier? {
        val normalized = raw?.trim()?.uppercase(Locale.US).orEmpty()
        if (imeiPattern.matches(normalized)) {
            return TboxIdentifier(TboxIdentifierType.IMEI, normalized)
        }
        return null
    }
}
