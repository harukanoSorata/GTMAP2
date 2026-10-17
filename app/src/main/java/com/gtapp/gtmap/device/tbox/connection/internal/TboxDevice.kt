package com.gtapp.gtmap.device.tbox.connection.internal

data class TboxDevice(
    val id: String,
    val moduleSn: String,
    val displayName: String,
    val online: Boolean = false,
    val lastMessageAt: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationUpdatedAt: Long? = null,
    val modelCode: String? = null,
    /** Hardware identity used for server binding; SN remains metadata only. */
    val imei: String = "",
    val hostProductCode: String? = null,
    val hostModelCode: String? = null,
    val hostVersionHigh: Int? = null,
    val hostVersionLow: Int? = null,
    val hostModuleVersion: Int? = null,
    val hostFirmware: String? = null,
    val hostIdentityUpdatedAt: Long? = null,
    val statusUpdatedAt: Long? = null,
    val statusSource: String? = null,
    val poweredOn: Boolean? = null,
    val doorsLocked: Boolean? = null,
    val tailgateOpen: Boolean? = null,
)

data class TboxCommandResult(
    val commandId: String,
    val status: String,
    val message: String = "",
    val deviceTime: String? = null,
    val data: org.json.JSONObject? = null
)
