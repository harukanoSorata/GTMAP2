/**
 * 仪表配对模块对外适配器与二维码解析。
 *
 * 边界：仪表设备域；禁止与车锁/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.instrument.pairing

import android.content.Context
import com.gtapp.gtmap.device.core.DeviceError
import com.gtapp.gtmap.device.core.DeviceErrorCode
import com.gtapp.gtmap.device.core.DeviceIdentity
import com.gtapp.gtmap.device.core.DevicePairingMethod
import com.gtapp.gtmap.device.core.DevicePairingRequest
import com.gtapp.gtmap.device.core.DevicePairingResult
import com.gtapp.gtmap.device.core.DevicePairingState
import com.gtapp.gtmap.device.core.DeviceType
import com.gtapp.gtmap.device.instrument.connection.internal.DevicePairingCoordinator
import com.gtapp.gtmap.device.instrument.connection.internal.PairingStatus
import com.gtapp.gtmap.device.instrument.connection.internal.PairingUiState
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteDisplayMode
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import com.gtapp.gtmap.device.core.DevicePairingSource
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Adapter for the legacy instrument provisioning coordinator.
 *
 * QR validation and the hotspot/BLE/UDP provisioning implementation stay in
 * [DevicePairingCoordinator]. The adapter exposes a product-neutral pairing
 * state and a suspend operation for one already validated QR payload.
 */
internal class InstrumentPairingAdapter(
    context: Context? = null,
    private val coordinator: DevicePairingCoordinator = DevicePairingCoordinator,
    private val adapterScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : InstrumentPairingPort {
    override val deviceType: DeviceType = DeviceType.INSTRUMENT

    private val _state = MutableStateFlow<DevicePairingState>(DevicePairingState.Idle)
    private val observationJob: Job = adapterScope.launch {
        coordinator.state.collect { legacy ->
            if (!cancelledOverride) _state.value = mapState(legacy)
        }
    }

    @Volatile
    private var context: Context? = null

    @Volatile
    private var cancelledOverride = false

    @Volatile
    private var pendingIdentity: DeviceIdentity? = null

    init {
        context?.let(::initialize)
    }

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        this.context = appContext
        coordinator.ensureRememberedDevicesLoaded(appContext)
    }

    /** Product runtime state for the formal device module surface. */
    val productState: StateFlow<PairingUiState> get() = coordinator.state
    fun prepareForAppLaunch(context: Context): Boolean = coordinator.prepareForAppLaunch(context)
    fun ensureRememberedDevicesLoaded(context: Context) = coordinator.ensureRememberedDevicesLoaded(context)
    fun startRememberedAutoProvisioning(context: Context, reason: String) =
        coordinator.startRememberedAutoProvisioning(context, reason)
    fun removeRememberedDevice(context: Context, deviceId: String) =
        coordinator.removeRememberedDevice(context, deviceId)
    fun disconnect() = coordinator.disconnect()
    fun sendDisplayMode(mode: RemoteDisplayMode) = coordinator.sendDisplayMode(mode)
    fun sendThemeMode(
        mode: RemoteThemeMode,
        effectiveNight: Boolean,
        fallbackTargetIp: String? = null,
    ) = coordinator.sendThemeMode(mode, effectiveNight, fallbackTargetIp)
    fun requestRemoteThemeStatus(fallbackTargetIp: String? = null) =
        coordinator.requestRemoteThemeStatus(fallbackTargetIp)
    fun notifyMapZoom(zoom: Float, owner: String, fallbackTargetIp: String? = null) =
        coordinator.notifyLocalMapZoomChanged(zoom, owner, fallbackTargetIp)
    fun notifyPhoneMediaStatus(state: String, title: String, artist: String): Boolean =
        coordinator.notifyPhoneMediaStatus(state, title, artist)
    fun notifyPhoneCallStatus(state: String, name: String): Boolean =
        coordinator.notifyPhoneCallStatus(state, name)
    fun probeKnownCastTarget(context: Context, targetIp: String, streamPort: Int) =
        coordinator.probeKnownCastTarget(context, targetIp, streamPort)

    override fun observeState(): StateFlow<DevicePairingState> = _state.asStateFlow()

    /** A QR payload is required; the generic request deliberately carries no raw code. */
    override suspend fun start(request: DevicePairingRequest): DevicePairingResult =
        failedResult(DeviceErrorCode.INVALID_PAYLOAD, "仪表配对需要先扫描有效二维码")

    override suspend fun pair(
        payload: InstrumentPairingCode,
        request: DevicePairingRequest,
    ): DevicePairingResult {
        val appContext = context
            ?: return failedResult(DeviceErrorCode.UNKNOWN, "仪表配对模块尚未初始化")
        val identity = identityOf(payload)
            ?: return failedResult(DeviceErrorCode.INVALID_PAYLOAD, "仪表二维码内容无效")

        // A remembered device is already in the legacy store. Do not silently
        // create a duplicate record; reconnect/provisioning can be requested by
        // the connection layer later.
        val existing = coordinator.state.value.rememberedDevices.firstOrNull {
            it.deviceId.equals(payload.deviceId.trim(), ignoreCase = true)
        }
        if (existing != null) {
            if (coordinator.probeKnownCastTarget(appContext, existing.ip, existing.port)) {
                val deadline = System.currentTimeMillis() + 2_000L
                while (System.currentTimeMillis() < deadline) {
                    val snapshot = coordinator.state.value
                    if (snapshot.status == PairingStatus.DeviceReady &&
                        snapshot.deviceId.equals(payload.deviceId, ignoreCase = true) &&
                        !snapshot.discoveredIp.isNullOrBlank()
                    ) {
                        val pairedAt = snapshot.lastSeenAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
                        val resultIdentity = identityFromState(snapshot) ?: identity
                        _state.value = DevicePairingState.Paired(resultIdentity, DevicePairingMethod.QR_CODE, pairedAt)
                        return DevicePairingResult.Success(resultIdentity, DevicePairingMethod.QR_CODE, pairedAt)
                    }
                    delay(50L)
                }
            }
        }

        cancelledOverride = false
        pendingIdentity = identity
        _state.value = DevicePairingState.Pairing(identity, DevicePairingMethod.QR_CODE)
        val initial = coordinator.state.value
        val waiter = adapterScope.async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.state.first { value ->
                value != initial && value.status in setOf(PairingStatus.DeviceReady, PairingStatus.Error)
            }
        }

        coordinator.setLegacyPersistenceEnabled(false)
        try {
            coordinator.start(appContext, payload, persistLegacy = false)
            val terminal = withTimeoutOrNull(request.timeoutMillis) { waiter.await() }
            waiter.cancel()
            if (terminal == null) {
                coordinator.stop(clearState = false)
                val error = DeviceError(DeviceErrorCode.CONNECTION_TIMEOUT, "仪表配对超时", retryable = true)
                _state.value = DevicePairingState.Failed(error)
                return DevicePairingResult.Failed(error)
            }
            if (terminal.status == PairingStatus.DeviceReady && !cancelledOverride) {
                val resultIdentity = identityFromState(terminal) ?: identity
                val pairedAt = terminal.lastSeenAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
                _state.value = DevicePairingState.Paired(resultIdentity, DevicePairingMethod.QR_CODE, pairedAt)
                return DevicePairingResult.Success(resultIdentity, DevicePairingMethod.QR_CODE, pairedAt)
            }

            val error = errorFrom(terminal.errorDetail, terminal.status)
            _state.value = DevicePairingState.Failed(error)
            return DevicePairingResult.Failed(error)
        } finally {
            coordinator.setLegacyPersistenceEnabled(false)
        }
    }

    override suspend fun cancel() {
        cancelledOverride = true
        pendingIdentity = null
        coordinator.stop(clearState = false)
        _state.value = DevicePairingState.Cancelled
    }

    fun close() {
        observationJob.cancel()
        adapterScope.cancel()
    }

    private fun mapState(value: PairingUiState): DevicePairingState {
        val identity = pendingIdentity ?: identityFromState(value)
        return when (value.status) {
            PairingStatus.Idle -> {
                val devices = value.rememberedDevices.mapNotNull(::identityOfRemembered).distinctBy { it.hardwareKey }
                if (devices.isEmpty()) DevicePairingState.Idle
                else DevicePairingState.Discovered(devices, System.currentTimeMillis())
            }
            PairingStatus.StartingHotspot,
            PairingStatus.ConnectingBluetooth,
            PairingStatus.DiscoveringBluetoothService,
            PairingStatus.ProvisioningDevice,
            PairingStatus.BluetoothHandover,
            PairingStatus.WaitingForDevice,
            PairingStatus.LinkUnstable,
            PairingStatus.AutoReconnecting,
            -> identity?.let { DevicePairingState.Pairing(it, DevicePairingMethod.QR_CODE) }
                ?: DevicePairingState.Scanning(System.currentTimeMillis())
            PairingStatus.DeviceReady -> identity?.let {
                DevicePairingState.Paired(it, DevicePairingMethod.QR_CODE, value.lastSeenAtMillis.takeIf { timestamp -> timestamp > 0L } ?: System.currentTimeMillis())
            } ?: DevicePairingState.Idle
            PairingStatus.Error -> DevicePairingState.Failed(errorFrom(value.errorDetail, value.status))
        }
    }

    private fun identityOf(payload: InstrumentPairingCode): DeviceIdentity? {
        val id = payload.deviceId.trim().uppercase(Locale.ROOT).takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            DeviceIdentity(
                type = DeviceType.INSTRUMENT,
                hardwareKey = "INSTRUMENT:$id",
                displayName = payload.deviceId.trim(),
                modelCode = null,
                macAddress = payload.bleMac.trim().uppercase(Locale.ROOT).takeIf { it.isNotBlank() },
                firmwareVersion = payload.version.takeIf { it > 0 }?.toString(),
            ).normalized()
        }.getOrNull()
    }

    private fun identityFromState(value: PairingUiState): DeviceIdentity? {
        val id = value.deviceId.trim().takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            DeviceIdentity(
                type = DeviceType.INSTRUMENT,
                hardwareKey = "INSTRUMENT:${id.uppercase(Locale.ROOT)}",
                displayName = id,
                macAddress = value.bleMac.trim().uppercase(Locale.ROOT).takeIf { it.isNotBlank() },
                firmwareVersion = value.deviceFirmwareVersion,
            ).normalized()
        }.getOrNull()
    }

    private fun identityOfRemembered(device: com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice): DeviceIdentity? =
        runCatching {
            DeviceIdentity(
                type = DeviceType.INSTRUMENT,
                hardwareKey = "INSTRUMENT:${device.deviceId.trim().uppercase(Locale.ROOT)}",
                displayName = device.deviceId.trim(),
                macAddress = device.bleMac.trim().uppercase(Locale.ROOT).takeIf { it.isNotBlank() },
            ).normalized()
        }.getOrNull()

    private fun failedResult(code: DeviceErrorCode, message: String, retryable: Boolean = false): DevicePairingResult.Failed =
        DevicePairingResult.Failed(DeviceError(code, message, retryable))

    private fun errorFrom(message: String?, status: PairingStatus): DeviceError {
        val detail = message?.takeIf { it.isNotBlank() } ?: "仪表配对失败"
        val lower = detail.lowercase(Locale.ROOT)
        val code = when {
            detail.contains("权限") -> DeviceErrorCode.PERMISSION_DENIED
            detail.contains("热点") || detail.contains("wifi", ignoreCase = true) -> DeviceErrorCode.WIFI_UNAVAILABLE
            detail.contains("超时") || lower.contains("timeout") -> DeviceErrorCode.CONNECTION_TIMEOUT
            detail.contains("蓝牙") || lower.contains("ble") -> DeviceErrorCode.GATT_ERROR
            status == PairingStatus.Error -> DeviceErrorCode.UNKNOWN
            else -> DeviceErrorCode.UNKNOWN
        }
        return DeviceError(code, detail, retryable = code in setOf(DeviceErrorCode.CONNECTION_TIMEOUT, DeviceErrorCode.GATT_ERROR))
    }
}

/** Validated payload printed by a GT投屏仪表. */
data class InstrumentPairingCode(
    val deviceId: String,
    val wifiMac: String,
    val bleMac: String,
    val version: Int,
)

/** Pairing boundary for the projection-instrument product. */
interface InstrumentPairingPort : DevicePairingSource {
    /** Runs the existing QR/hotspot/BLE provisioning flow for one validated payload. */
    suspend fun pair(
        payload: InstrumentPairingCode,
        request: DevicePairingRequest = DevicePairingRequest(),
    ): DevicePairingResult
}

/** Pure parser for the instrument QR format; it has no Android or network dependency. */
object InstrumentQrCodeParser {
    fun parse(raw: String?): InstrumentPairingCode? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.scheme != "gtstream" || uri.host != "pair") return null

        val query = parseQuery(uri.rawQuery)
        val deviceId = query["device_id"]?.trim().orEmpty()
        val wifiMac = query["wifi_mac"]?.trim()?.uppercase(Locale.US).orEmpty()
        val bleMac = query["ble_mac"]?.trim()?.uppercase(Locale.US).orEmpty()
        val version = query["ver"]?.toIntOrNull() ?: 1
        if (!isValidDeviceId(deviceId) || !isValidMac(wifiMac) || !isValidMac(bleMac)) return null
        return InstrumentPairingCode(deviceId, wifiMac, bleMac, version)
    }

    private fun isValidDeviceId(value: String): Boolean {
        if (!value.startsWith("GTSTREAM_")) return false
        val suffix = value.removePrefix("GTSTREAM_")
        return suffix.length == 6 && suffix.all { it.isDigit() || it in 'A'..'F' }
    }

    private fun isValidMac(value: String): Boolean {
        val parts = value.split(':')
        return parts.size == 6 && parts.all { part ->
            part.length == 2 && part.all { it.isDigit() || it in 'A'..'F' }
        }
    }

    private fun parseQuery(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return buildMap {
            raw.split('&').forEach { entry ->
                val separator = entry.indexOf('=')
                if (separator <= 0) return@forEach
                val key = decode(entry.substring(0, separator)) ?: return@forEach
                val value = decode(entry.substring(separator + 1)) ?: return@forEach
                if (key !in this) put(key, value)
            }
        }
    }

    private fun decode(value: String): String? = runCatching {
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    }.getOrNull()
}
