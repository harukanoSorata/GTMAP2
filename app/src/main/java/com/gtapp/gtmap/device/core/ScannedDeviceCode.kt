package com.gtapp.gtmap.device.core

import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import com.gtapp.gtmap.device.instrument.pairing.InstrumentQrCodeParser
import com.gtapp.gtmap.device.tbox.pairing.TboxCodeParser
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifier

/** Result of parsing a user-provided device QR code. Unknown content is inert. */
sealed interface ScannedDeviceCode {
    data class Instrument(val payload: InstrumentPairingCode) : ScannedDeviceCode
    data class Tbox(val identifier: TboxIdentifier) : ScannedDeviceCode
    data object Unknown : ScannedDeviceCode
}

fun parseScannedDeviceCode(raw: String?): ScannedDeviceCode {
    InstrumentQrCodeParser.parse(raw)?.let { return ScannedDeviceCode.Instrument(it) }
    TboxCodeParser.parse(raw)?.let { return ScannedDeviceCode.Tbox(it) }
    return ScannedDeviceCode.Unknown
}
