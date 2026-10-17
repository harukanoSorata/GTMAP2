package com.gtapp.gtmap.device.core

import kotlinx.coroutines.flow.StateFlow
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import com.gtapp.gtmap.device.instrument.pairing.InstrumentQrCodeParser
import com.gtapp.gtmap.device.tbox.pairing.TboxCodeParser
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifier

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
    TBOX("TBOX"),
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
