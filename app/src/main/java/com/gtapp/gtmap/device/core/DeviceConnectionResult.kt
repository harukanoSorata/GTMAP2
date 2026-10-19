/**
 * 设备通用连接/配对结果、错误、身份与载荷契约。
 *
 * 边界：仅通用设备契约；不含任何单端业务。
 */
package com.gtapp.gtmap.device.core

import kotlinx.coroutines.flow.StateFlow
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import com.gtapp.gtmap.device.instrument.pairing.InstrumentQrCodeParser
import com.gtapp.gtmap.device.tbox.pairing.TboxCodeParser
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifier
import java.util.Locale

sealed interface DeviceConnectionResult {
    data class Connected(
        val target: DeviceConnectionTarget,
        val connectedAtMillis: Long,
    ) : DeviceConnectionResult

    data class Disconnected(
        val target: DeviceConnectionTarget,
        val disconnectedAtMillis: Long,
    ) : DeviceConnectionResult

    data class Failed(
        val target: DeviceConnectionTarget?,
        val error: DeviceError,
    ) : DeviceConnectionResult

    data object Cancelled : DeviceConnectionResult
}

/** Product-specific transport boundary. Implementations must use the explicit target. */
interface DeviceConnectionSource {
    val deviceType: DeviceType

    fun observeState(): StateFlow<DeviceConnectionState>

    suspend fun connect(target: DeviceConnectionTarget): DeviceConnectionResult

    suspend fun disconnect(target: DeviceConnectionTarget): DeviceConnectionResult
}

sealed interface DevicePairingResult {
    data class Success(
        val identity: DeviceIdentity,
        val method: DevicePairingMethod,
        val pairedAtMillis: Long,
    ) : DevicePairingResult

    data class AlreadyPaired(
        val identity: DeviceIdentity,
        val method: DevicePairingMethod? = null,
        val pairedAtMillis: Long? = null,
    ) : DevicePairingResult

    data class Failed(
        val error: DeviceError,
    ) : DevicePairingResult

    data object Cancelled : DevicePairingResult
}

/** Product-specific pairing boundary. Implementations must not create vehicles. */
interface DevicePairingSource {
    val deviceType: DeviceType

    fun observeState(): StateFlow<DevicePairingState>

    suspend fun start(request: DevicePairingRequest = DevicePairingRequest()): DevicePairingResult

    suspend fun cancel()
}

/** Product families supported by the device layer. */
enum class DeviceType(val wireName: String) {
    BIKE_LOCK("BIKE_LOCK"),
    INSTRUMENT("INSTRUMENT"),
    TBOX("4G/GPS 模块"),
    UNKNOWN("UNKNOWN"),
    ;

    val isSupported: Boolean
        get() = this != UNKNOWN

    companion object {
        fun fromWireName(value: String?): DeviceType? {
            val normalized = value?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.wireName == normalized }
        }
    }
}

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


/** State emitted by a product connection source. */
sealed interface DeviceConnectionState {
    data object Disconnected : DeviceConnectionState

    data class Connecting(
        val target: DeviceConnectionTarget,
        val startedAtMillis: Long,
    ) : DeviceConnectionState

    data class DiscoveringServices(
        val target: DeviceConnectionTarget,
    ) : DeviceConnectionState

    data class Authenticating(
        val target: DeviceConnectionTarget,
    ) : DeviceConnectionState

    data class Connected(
        val target: DeviceConnectionTarget,
        val connectedAtMillis: Long,
        val lastSeenAtMillis: Long = connectedAtMillis,
    ) : DeviceConnectionState

    data class Reconnecting(
        val target: DeviceConnectionTarget,
        val attempt: Int,
        val startedAtMillis: Long,
    ) : DeviceConnectionState

    data class Disconnecting(
        val target: DeviceConnectionTarget,
    ) : DeviceConnectionState

    data class Failed(
        val target: DeviceConnectionTarget?,
        val error: DeviceError,
    ) : DeviceConnectionState
}


/** Explicit target for a connection; no product may resolve a global active device here. */
data class DeviceConnectionTarget(
    val identity: DeviceIdentity,
    val accountId: String? = null,
    val vehicleId: String? = null,
    val moduleId: String? = null,
    val allowReconnect: Boolean = true,
) {
    init {
        accountId?.let { require(it.isNotBlank()) { "accountId must not be blank" } }
        vehicleId?.let { require(it.isNotBlank()) { "vehicleId must not be blank" } }
        moduleId?.let { require(it.isNotBlank()) { "moduleId must not be blank" } }
    }

    fun requireVehicleScope(): DeviceConnectionTarget {
        require(!vehicleId.isNullOrBlank()) { "vehicleId is required for a vehicle-scoped connection" }
        require(!moduleId.isNullOrBlank()) { "moduleId is required for a vehicle-scoped connection" }
        return this
    }

    fun normalized(): DeviceConnectionTarget = copy(
        identity = identity.normalized(),
        accountId = accountId?.trim()?.takeIf { it.isNotEmpty() },
        vehicleId = vehicleId?.trim()?.takeIf { it.isNotEmpty() },
        moduleId = moduleId?.trim()?.takeIf { it.isNotEmpty() },
    )
}



/** Stable, non-secret identity information discovered from a physical device. */
data class DeviceIdentity(
    val type: DeviceType,
    val hardwareKey: String,
    val displayName: String? = null,
    val modelCode: String? = null,
    val serialNumber: String? = null,
    val imei: String? = null,
    val macAddress: String? = null,
    val firmwareVersion: String? = null,
) {
    init {
        require(type.isSupported) { "A supported device type is required" }
        require(hardwareKey.isNotBlank()) { "hardwareKey must not be blank" }
    }

    /** Alias used by the TBOX API and existing device records. */
    val moduleSn: String?
        get() = serialNumber

    /** Returns a copy with identifiers normalized for comparisons and persistence. */
    fun normalized(): DeviceIdentity = copy(
        hardwareKey = normalizeHardwareKey(hardwareKey),
        displayName = displayName?.trim()?.takeIf { it.isNotEmpty() },
        modelCode = modelCode?.trim()?.takeIf { it.isNotEmpty() },
        serialNumber = serialNumber?.trim()?.takeIf { it.isNotEmpty() },
        imei = imei?.trim()?.takeIf { it.isNotEmpty() },
        macAddress = macAddress?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() },
        firmwareVersion = firmwareVersion?.trim()?.takeIf { it.isNotEmpty() },
    )

    companion object {
        fun normalizeHardwareKey(value: String): String =
            value.trim().uppercase(Locale.ROOT)
    }
}


/** State emitted by a product pairing source. It contains no UI-specific values. */
sealed interface DevicePairingState {
    data object Idle : DevicePairingState

    data class Scanning(
        val startedAtMillis: Long,
    ) : DevicePairingState

    data class Discovered(
        val devices: List<DeviceIdentity>,
        val updatedAtMillis: Long,
    ) : DevicePairingState

    data class Pairing(
        val identity: DeviceIdentity,
        val method: DevicePairingMethod,
    ) : DevicePairingState

    data class Verifying(
        val identity: DeviceIdentity,
    ) : DevicePairingState

    data class Paired(
        val identity: DeviceIdentity,
        val method: DevicePairingMethod,
        val pairedAtMillis: Long,
    ) : DevicePairingState

    data class Failed(
        val error: DeviceError,
    ) : DevicePairingState

    data object Cancelled : DevicePairingState
}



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

/**
 * Android/OEM BLE stacks are prone to GATT 133 and callback cross-talk when
 * two modules create a GATT at the same instant. This gate serializes only the
 * instant `connectGatt` call; it must never cover discovery, authentication or
 * provisioning waits, otherwise the bike lock and the instrument block each
 * other instead of connecting concurrently.
 */
internal object BluetoothOperationGate {
    private val lock = Any()

    @Volatile
    var isBusy: Boolean = false
        private set

    fun <T> withConnectionStart(block: () -> T): T = synchronized(lock) {
        isBusy = true
        try {
            block()
        } finally {
            isBusy = false
        }
    }
}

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
