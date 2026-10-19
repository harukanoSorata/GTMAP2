/**
 * 仪表连接模块对外适配器。
 *
 * 边界：仪表设备域；禁止与车锁/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.instrument.connection

import android.content.Context
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.core.DeviceConnectionResult
import com.gtapp.gtmap.device.core.DeviceConnectionState
import com.gtapp.gtmap.device.core.DeviceConnectionTarget
import com.gtapp.gtmap.device.core.DeviceError
import com.gtapp.gtmap.device.core.DeviceErrorCode
import com.gtapp.gtmap.device.core.DeviceType
import com.gtapp.gtmap.device.instrument.connection.internal.DevicePairingCoordinator
import com.gtapp.gtmap.device.instrument.connection.internal.PairingStatus
import com.gtapp.gtmap.device.instrument.connection.internal.PairingUiState
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.Locale
import com.gtapp.gtmap.device.core.DeviceConnectionSource

/**
 * Connection bridge for the existing instrument provisioning/LAN coordinator.
 *
 * A remembered instrument is addressed by its exact device id. The adapter
 * probes that id first and only then starts the existing QR/hotspot flow with
 * the same payload. It never falls back to another remembered instrument.
 */
internal class InstrumentConnectionAdapter(
    context: Context? = null,
    private val coordinator: DevicePairingCoordinator = DevicePairingCoordinator,
    private val adapterScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val connectionTimeoutMillis: Long = DEFAULT_CONNECTION_TIMEOUT_MILLIS,
    private val knownDeviceProbeTimeoutMillis: Long = DEFAULT_KNOWN_DEVICE_PROBE_TIMEOUT_MILLIS,
) : InstrumentConnectionPort {
    override val deviceType: DeviceType = DeviceType.INSTRUMENT

    private val _state = MutableStateFlow<DeviceConnectionState>(DeviceConnectionState.Disconnected)
    private val observationJob: Job = adapterScope.launch {
        coordinator.state.collect { legacy ->
            _state.value = mapState(legacy)
        }
    }

    @Volatile
    private var initialized = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var requestedTarget: DeviceConnectionTarget? = null

    /**
     * Timestamp of the last failed LAN-only fast probe. The activation
     * coordinator already probes once in parallel with the lock connection; do
     * not repeat that same 1 s wait immediately afterwards.
     */
    @Volatile
    private var lastKnownLanProbeFailedAtMillis: Long = 0L

    init {
        require(connectionTimeoutMillis > 0L) { "connectionTimeoutMillis must be positive" }
        require(knownDeviceProbeTimeoutMillis > 0L) { "knownDeviceProbeTimeoutMillis must be positive" }
        context?.let(::initialize)
    }

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        this.appContext = appContext
        coordinator.prepareForAppLaunch(appContext)
        coordinator.ensureRememberedDevicesLoaded(appContext)
        initialized = true
        GtLog.i(TAG, "initialized remembered=${coordinator.state.value.rememberedDevices.map { it.deviceId }}")
    }

    override fun observeState(): StateFlow<DeviceConnectionState> = _state.asStateFlow()

    override suspend fun connect(target: DeviceConnectionTarget): DeviceConnectionResult {
        val normalized = target.normalized()
        GtLog.i(TAG, "connect vehicle=${normalized.vehicleId} module=${normalized.moduleId} target=${normalized.identity.hardwareKey}")
        runCatching { normalized.requireVehicleScope() }.onFailure {
            return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "投屏仪表连接缺少车辆或模块目标")
        }
        if (normalized.identity.type != deviceType) {
            return failed(normalized, DeviceErrorCode.DEVICE_UNSUPPORTED, "连接目标不是投屏仪表")
        }
        if (!initialized) {
            return failed(normalized, DeviceErrorCode.UNKNOWN, "投屏仪表连接模块尚未初始化")
        }
        val deviceId = deviceIdOf(normalized)
            ?: return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "投屏仪表缺少设备编号")
        requestedTarget = normalized

        val current = coordinator.state.value
        if (current.status == PairingStatus.DeviceReady &&
            current.deviceId.equals(deviceId, ignoreCase = true) &&
            current.lastSeenAtMillis > 0L &&
            System.currentTimeMillis() - current.lastSeenAtMillis < 2_000L
        ) {
            current.discoveredIp?.let { ip ->
                coordinator.monitorKnownTargetHealth(
                    appContext = appContextOrNull() ?: return@let,
                    payload = InstrumentPairingCode(
                        deviceId = deviceId,
                        wifiMac = current.wifiMac,
                        bleMac = current.bleMac,
                        version = 2,
                    ),
                    targetIp = ip,
                    streamPort = current.discoveredPort,
                )
            }
            return DeviceConnectionResult.Connected(
                normalized,
                current.lastSeenAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
            )
        }

            val remembered = current.rememberedDevices.firstOrNull {
            it.deviceId.equals(deviceId, ignoreCase = true)
        } ?: return failed(normalized, DeviceErrorCode.DEVICE_NOT_FOUND, "未找到已保存的投屏仪表")
        GtLog.i(TAG, "remembered instrument found deviceId=$deviceId ip=${remembered.ip} port=${remembered.port}")

        // A known LAN target can reconnect without creating a new hotspot.
        val appContext = appContextOrNull()
            ?: return failed(normalized, DeviceErrorCode.UNKNOWN, "投屏仪表连接缺少应用上下文")
        val recentlyProbedWithoutResult =
            System.currentTimeMillis() - lastKnownLanProbeFailedAtMillis < 5_000L
        if (!recentlyProbedWithoutResult && coordinator.probeKnownCastTarget(
                context = appContext,
                targetIp = remembered.ip,
                streamPort = remembered.port,
            )
        ) {
            GtLog.i(TAG, "known LAN probe started deviceId=$deviceId")
            val probeDeadline = System.currentTimeMillis() +
                knownDeviceProbeTimeoutMillis.coerceAtMost(connectionTimeoutMillis)
            while (System.currentTimeMillis() < probeDeadline) {
                val snapshot = coordinator.state.value
                if (snapshot.status == PairingStatus.DeviceReady &&
                    snapshot.deviceId.equals(deviceId, ignoreCase = true)
                ) {
                    return DeviceConnectionResult.Connected(
                        normalized,
                        snapshot.lastSeenAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    )
                }
                delay(POLL_INTERVAL_MILLIS)
            }
        }
        GtLog.i(TAG, "known LAN probe did not complete; starting targeted recovery deviceId=$deviceId")

        val payload = InstrumentPairingCode(
            deviceId = remembered.deviceId,
            wifiMac = remembered.wifiMac,
            bleMac = remembered.bleMac,
            version = 2,
        )
        coordinator.setLegacyPersistenceEnabled(false)
        try {
            coordinator.start(appContext, payload, persistLegacy = false)
            val terminal = awaitTerminal(deviceId, connectionTimeoutMillis)
            if (terminal == null) {
                if (coordinator.state.value.deviceId.equals(deviceId, ignoreCase = true)) {
                    coordinator.stop(clearState = false)
                }
                val error = DeviceError(
                    DeviceErrorCode.CONNECTION_TIMEOUT,
                    "投屏仪表连接超时（错误代码：CONNECTION_TIMEOUT）",
                    retryable = true,
                )
                GtLog.w(TAG, "connect timeout vehicle=${normalized.vehicleId} module=${normalized.moduleId} deviceId=$deviceId")
                _state.value = DeviceConnectionState.Failed(normalized, error)
                return DeviceConnectionResult.Failed(normalized, error)
            }
            return when (terminal.status) {
                PairingStatus.DeviceReady -> DeviceConnectionResult.Connected(
                    normalized,
                    terminal.lastSeenAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                )
                PairingStatus.Error -> {
                    val error = errorFrom(terminal.errorDetail)
                    GtLog.w(TAG, "coordinator error vehicle=${normalized.vehicleId} module=${normalized.moduleId} deviceId=$deviceId detail=${terminal.errorDetail}")
                    _state.value = DeviceConnectionState.Failed(normalized, error)
                    DeviceConnectionResult.Failed(normalized, error)
                }
                else -> {
                    val error = DeviceError(
                        DeviceErrorCode.CONNECTION_TIMEOUT,
                        "投屏仪表连接未完成（错误代码：CONNECTION_TIMEOUT）",
                        retryable = true,
                    )
                    DeviceConnectionResult.Failed(normalized, error)
                }
            }
        } finally {
            coordinator.setLegacyPersistenceEnabled(false)
        }
    }

    /**
     * Wi-Fi-only fast path used while the bike lock is still connecting.
     * It never creates a hotspot and never sends BLE provisioning data, so it
     * cannot disturb the lock link. Returns true only when this exact
     * instrument answered on the LAN.
     */
    override suspend fun tryKnownLan(
        target: DeviceConnectionTarget,
        timeoutMillis: Long,
    ): Boolean {
        val normalized = runCatching { target.normalized() }.getOrNull() ?: return false
        if (normalized.identity.type != deviceType) return false
        val deviceId = deviceIdOf(normalized) ?: return false
        val appContext = appContextOrNull() ?: return false
        val remembered = coordinator.state.value.rememberedDevices.firstOrNull {
            it.deviceId.equals(deviceId, ignoreCase = true)
        } ?: return false
        if (remembered.ip.isBlank()) return false
        if (!coordinator.probeKnownCastTarget(
                context = appContext,
                targetIp = remembered.ip,
                streamPort = remembered.port,
            )
        ) {
            lastKnownLanProbeFailedAtMillis = System.currentTimeMillis()
            return false
        }
        requestedTarget = normalized
        GtLog.i(TAG, "known LAN fast probe started deviceId=$deviceId ip=${remembered.ip}")
        val deadline = System.currentTimeMillis() + timeoutMillis.coerceAtLeast(1L)
        while (System.currentTimeMillis() < deadline) {
            val snapshot = coordinator.state.value
            if (snapshot.status == PairingStatus.DeviceReady &&
                snapshot.deviceId.equals(deviceId, ignoreCase = true)
            ) {
                coordinator.monitorKnownTargetHealth(
                    appContext = appContext,
                    payload = InstrumentPairingCode(
                        deviceId = deviceId,
                        wifiMac = remembered.wifiMac,
                        bleMac = remembered.bleMac,
                        version = 2,
                    ),
                    targetIp = snapshot.discoveredIp ?: remembered.ip,
                    streamPort = snapshot.discoveredPort,
                )
                lastKnownLanProbeFailedAtMillis = 0L
                return true
            }
            delay(POLL_INTERVAL_MILLIS)
        }
        lastKnownLanProbeFailedAtMillis = System.currentTimeMillis()
        return false
    }

    override suspend fun disconnect(target: DeviceConnectionTarget): DeviceConnectionResult {        val normalized = target.normalized()
        runCatching { normalized.requireVehicleScope() }.onFailure {
            return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "投屏仪表断开缺少车辆或模块目标")
        }
        if (normalized.identity.type != deviceType) {
            return failed(normalized, DeviceErrorCode.DEVICE_UNSUPPORTED, "连接目标不是投屏仪表")
        }
        val deviceId = deviceIdOf(normalized)
            ?: return failed(normalized, DeviceErrorCode.INVALID_PAYLOAD, "投屏仪表缺少设备编号")
        requestedTarget = normalized
        if (coordinator.state.value.deviceId.equals(deviceId, ignoreCase = true)) {
            coordinator.stop(clearState = true)
        }
        return DeviceConnectionResult.Disconnected(normalized, System.currentTimeMillis())
    }

    fun close() {
        observationJob.cancel()
        adapterScope.cancel()
    }

    private suspend fun awaitTerminal(
        deviceId: String,
        timeoutMillis: Long,
    ): PairingUiState? {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val snapshot = coordinator.state.value
            if (snapshot.deviceId.equals(deviceId, ignoreCase = true)) {
                if (snapshot.status == PairingStatus.DeviceReady || snapshot.status == PairingStatus.Error) {
                    return snapshot
                }
            }
            delay(POLL_INTERVAL_MILLIS)
        }
        return null
    }

    private fun mapState(value: PairingUiState): DeviceConnectionState {
        val requested = requestedTarget ?: return DeviceConnectionState.Disconnected
        val deviceId = deviceIdOf(requested)
        if (deviceId == null || (!value.deviceId.equals(deviceId, ignoreCase = true) && value.deviceId.isNotBlank())) {
            return DeviceConnectionState.Disconnected
        }
        return when (value.status) {
            PairingStatus.StartingHotspot,
            PairingStatus.ConnectingBluetooth,
            PairingStatus.ProvisioningDevice,
            PairingStatus.BluetoothHandover,
            PairingStatus.WaitingForDevice,
            PairingStatus.AutoReconnecting,
            -> DeviceConnectionState.Connecting(requested, System.currentTimeMillis())
            PairingStatus.DiscoveringBluetoothService -> DeviceConnectionState.DiscoveringServices(requested)
            PairingStatus.DeviceReady -> DeviceConnectionState.Connected(
                requested,
                value.lastSeenAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                value.lastSeenAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
            )
            PairingStatus.LinkUnstable -> DeviceConnectionState.Reconnecting(
                requested,
                value.connectionRetryCount,
                System.currentTimeMillis(),
            )
            PairingStatus.Error -> DeviceConnectionState.Failed(requested, errorFrom(value.errorDetail))
            PairingStatus.Idle -> DeviceConnectionState.Disconnected
        }
    }

    private fun deviceIdOf(target: DeviceConnectionTarget): String? {
        val key = target.identity.hardwareKey.trim()
        val prefix = "INSTRUMENT:"
        return when {
            key.startsWith(prefix, ignoreCase = true) -> key.substring(prefix.length)
                .trim()
                .takeIf { it.isNotBlank() }
            !target.identity.serialNumber.isNullOrBlank() -> target.identity.serialNumber!!.trim()
            !target.identity.displayName.isNullOrBlank() -> target.identity.displayName!!.trim()
            else -> null
        }
    }

    private fun appContextOrNull(): Context? = appContext

    private fun failed(
        target: DeviceConnectionTarget,
        code: DeviceErrorCode,
        message: String,
    ): DeviceConnectionResult.Failed {
        GtLog.w(TAG, "connect failed vehicle=${target.vehicleId} module=${target.moduleId} code=$code message=$message target=${target.identity.hardwareKey}")
        return DeviceConnectionResult.Failed(target, DeviceError(code, message))
    }

    private fun errorFrom(message: String?): DeviceError {
        val detail = message?.takeIf { it.isNotBlank() } ?: "投屏仪表连接失败"
        val upper = detail.uppercase(Locale.ROOT)
        val code = when {
            upper.contains("TIMEOUT") || detail.contains("超时") -> DeviceErrorCode.CONNECTION_TIMEOUT
            upper.contains("BLUETOOTH") || detail.contains("蓝牙") -> DeviceErrorCode.GATT_ERROR
            upper.contains("WIFI") || detail.contains("热点") || detail.contains("网络") -> DeviceErrorCode.WIFI_UNAVAILABLE
            detail.contains("权限") -> DeviceErrorCode.PERMISSION_DENIED
            else -> DeviceErrorCode.UNKNOWN
        }
        return DeviceError(code, detail, retryable = code in RETRYABLE_ERRORS)
    }

    private companion object {
        const val TAG = "InstrumentTarget"
        const val DEFAULT_CONNECTION_TIMEOUT_MILLIS = 15_000L
        // A reachable instrument answers the LAN discovery packet in well under
        // 100 ms. Keep this probe short so an unreachable remembered endpoint
        // does not delay the hotspot/provisioning fallback.
        const val DEFAULT_KNOWN_DEVICE_PROBE_TIMEOUT_MILLIS = 1_000L
        const val POLL_INTERVAL_MILLIS = 50L
        val RETRYABLE_ERRORS = setOf(
            DeviceErrorCode.CONNECTION_TIMEOUT,
            DeviceErrorCode.GATT_ERROR,
            DeviceErrorCode.WIFI_UNAVAILABLE,
        )
    }

}

/** Connection boundary for the projection-instrument product. */
interface InstrumentConnectionPort : DeviceConnectionSource {
    /**
     * Non-invasive Wi-Fi/LAN reconnect attempt. Implementations must not create
     * a hotspot or start BLE provisioning here.
     */
    suspend fun tryKnownLan(target: DeviceConnectionTarget, timeoutMillis: Long = 1_500L): Boolean = false
}
