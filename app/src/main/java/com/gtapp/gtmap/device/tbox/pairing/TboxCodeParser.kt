package com.gtapp.gtmap.device.tbox.pairing

import java.util.Locale
import com.gtapp.gtmap.device.core.DevicePairingRequest
import com.gtapp.gtmap.device.core.DevicePairingResult
import com.gtapp.gtmap.device.core.DevicePairingSource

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

enum class TboxIdentifierType {
    SN,
    IMEI,
}

data class TboxIdentifier(
    val type: TboxIdentifierType,
    val value: String,
)

/** Pairing boundary for the TBOX product. */
interface TboxPairingPort : DevicePairingSource {
    /** Binds one validated TBOX identifier through the existing server flow. */
    suspend fun pair(
        identifier: TboxIdentifier,
        request: DevicePairingRequest = DevicePairingRequest(),
    ): DevicePairingResult
}
