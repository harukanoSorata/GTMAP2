package com.gtapp.gtmap.device.core

/** Stable error categories shared by pairing, connection and binding layers. */
enum class DeviceErrorCode {
    UNKNOWN,
    CANCELLED,
    BUSY,
    PERMISSION_DENIED,
    BLUETOOTH_DISABLED,
    LOCATION_DISABLED,
    WIFI_UNAVAILABLE,
    SCAN_TIMEOUT,
    DEVICE_NOT_FOUND,
    DEVICE_UNSUPPORTED,
    INVALID_PAYLOAD,
    SYSTEM_BOND_REQUIRED,
    SYSTEM_BOND_FAILED,
    AUTHENTICATION_FAILED,
    CONNECTION_TIMEOUT,
    GATT_ERROR,
    WRITE_FAILED,
    RESPONSE_TIMEOUT,
    DISCONNECTED,
    NETWORK_UNAVAILABLE,
    SERVER_REJECTED,
    AUTH_REQUIRED,
    ACCOUNT_MISMATCH,
    VEHICLE_NOT_FOUND,
    MODULE_NOT_FOUND,
    ALREADY_BOUND,
    BOUND_TO_OTHER_VEHICLE,
    COMMAND_FAILED,
}

data class DeviceError(
    val code: DeviceErrorCode,
    val message: String,
    val retryable: Boolean = false,
    val causeType: String? = null,
) {
    init {
        require(message.isNotBlank()) { "message must not be blank" }
    }

    companion object {
        fun from(
            code: DeviceErrorCode,
            message: String,
            retryable: Boolean = false,
            cause: Throwable? = null,
        ): DeviceError = DeviceError(
            code = code,
            message = message,
            retryable = retryable,
            causeType = cause?.javaClass?.name,
        )
    }
}

/** Adapter exception for APIs that still expose Kotlin Result<T>. */
class DeviceException(
    val error: DeviceError,
) : IllegalStateException(error.message)
