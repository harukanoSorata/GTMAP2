package com.gtapp.gtmap.device.core

/** Pairing methods are descriptive only; each product decides which methods it supports. */
enum class DevicePairingMethod {
    BLE_DIRECT,
    ANDROID_SYSTEM_BOND,
    QR_CODE,
    IMPORTED,
}

data class DevicePairingRequest(
    val preferredMethod: DevicePairingMethod? = null,
    val accountId: String? = null,
    val vehicleId: String? = null,
    val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) {
    init {
        accountId?.let { require(it.isNotBlank()) { "accountId must not be blank" } }
        vehicleId?.let { require(it.isNotBlank()) { "vehicleId must not be blank" } }
        require(timeoutMillis > 0L) { "timeoutMillis must be positive" }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS: Long = 30_000L
    }
}

/** Static module data passed to the binding layer. Never place credentials or session data here. */
data class DeviceModulePayload(
    val identity: DeviceIdentity,
    val displayName: String? = identity.displayName,
    val modelCode: String? = identity.modelCode,
    val serialNumber: String? = identity.serialNumber,
    val imei: String? = identity.imei,
    val attributes: Map<String, String> = emptyMap(),
) {
    init {
        require(identity.type.isSupported) { "A supported device type is required" }
    }

    val moduleSn: String?
        get() = serialNumber

    /** Defensive copy keeps payload attributes immutable to callers. */
    fun immutable(): DeviceModulePayload = copy(attributes = attributes.toMap())
}

/** Context used by binding without coupling the device layer to vehicle UI/domain classes. */
sealed interface DeviceBindingTarget {
    val accountId: String

    data class CreateVehicle(
        override val accountId: String,
    ) : DeviceBindingTarget {
        init {
            require(accountId.isNotBlank()) { "accountId must not be blank" }
        }
    }

    data class AttachToVehicle(
        override val accountId: String,
        val vehicleId: String,
    ) : DeviceBindingTarget {
        init {
            require(accountId.isNotBlank()) { "accountId must not be blank" }
            require(vehicleId.isNotBlank()) { "vehicleId must not be blank" }
        }
    }
}

data class DeviceBindingRecord(
    val accountId: String,
    val vehicleId: String,
    val moduleId: String,
    val identity: DeviceIdentity,
    val serverModuleId: String? = null,
    val boundAtMillis: Long,
)
