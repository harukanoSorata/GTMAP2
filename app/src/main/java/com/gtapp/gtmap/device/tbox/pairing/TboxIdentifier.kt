package com.gtapp.gtmap.device.tbox.pairing

enum class TboxIdentifierType {
    SN,
    IMEI,
}

data class TboxIdentifier(
    val type: TboxIdentifierType,
    val value: String,
)
