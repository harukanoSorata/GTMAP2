/**
 * TBOX 配对适配器与绑定码解析。
 *
 * 边界：TBOX 设备域；禁止与车锁/仪表共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.tbox.pairing

import android.content.Context
import com.gtapp.gtmap.SettingsStore
import com.gtapp.gtmap.device.core.DeviceError
import com.gtapp.gtmap.device.core.DeviceErrorCode
import com.gtapp.gtmap.device.core.DeviceIdentity
import com.gtapp.gtmap.device.core.DevicePairingMethod
import com.gtapp.gtmap.device.core.DevicePairingRequest
import com.gtapp.gtmap.device.core.DevicePairingResult
import com.gtapp.gtmap.device.core.DevicePairingState
import com.gtapp.gtmap.device.core.DeviceType
import com.gtapp.gtmap.device.tbox.binding.TboxDetailsMapper
import com.gtapp.gtmap.device.tbox.connection.internal.TboxApiException
import com.gtapp.gtmap.device.tbox.connection.internal.TboxCoordinator
import com.gtapp.gtmap.device.tbox.connection.internal.TboxDevice
import com.gtapp.gtmap.device.tbox.connection.internal.TboxStatus
import com.gtapp.gtmap.device.tbox.connection.internal.TboxUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import com.gtapp.gtmap.device.core.DevicePairingSource



/**
 * Adapter for the legacy TBOX bind/list coordinator.
 *
 * TBOX binding is server-backed and has no local scan operation. The generic
 * [start] method therefore rejects missing identifier input; callers use
 * [pair] with a validated IMEI value. Existing network/API code remains in
 * [TboxCoordinator] and is not duplicated here.
 */
internal class TboxPairingAdapter(
    context: Context? = null,
    private val coordinator: TboxCoordinator = TboxCoordinator,
    private val adapterScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : TboxPairingPort {
    override val deviceType: DeviceType = DeviceType.TBOX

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
    private var operationToken = 0L

    @Volatile
    private var pendingIdentity: DeviceIdentity? = null

    init {
        context?.let(::initialize)
    }

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        this.context = appContext
        coordinator.initialize(appContext)
    }

    /** Product runtime state for the formal device module surface. */
    val productState: StateFlow<TboxUiState> get() = coordinator.state
    fun resetForAccount() = coordinator.resetForAccount()
    fun refresh(): Job = coordinator.refresh()
    fun unbind(deviceId: String) = coordinator.unbind(deviceId)

    override fun observeState(): StateFlow<DevicePairingState> = _state.asStateFlow()

    /** A raw identifier is intentionally not accepted by the generic port. */
    override suspend fun start(request: DevicePairingRequest): DevicePairingResult =
        failedResult(DeviceErrorCode.INVALID_PAYLOAD, "4G/GPS 模块 配对需要先扫描有效 IMEI")

    override suspend fun pair(
        identifier: TboxIdentifier,
        request: DevicePairingRequest,
    ): DevicePairingResult {
        val appContext = context
            ?: return failedResult(DeviceErrorCode.UNKNOWN, "4G/GPS 模块 配对模块尚未初始化")
        val account = SettingsStore.getLocalAccountState(appContext)
        if (!account.loggedIn || account.phone.isBlank()) {
            return failedResult(DeviceErrorCode.AUTH_REQUIRED, "绑定 4G/GPS 模块 前需要先注册或登录手机号账号")
        }
        if (identifier.type != TboxIdentifierType.IMEI) {
            return failedResult(DeviceErrorCode.DEVICE_UNSUPPORTED, "当前版本仅支持使用 IMEI 绑定 4G/GPS 模块")
        }
        val imei = identifier.value.trim()
        if (!imei.matches(Regex("^\\d{15}$"))) {
            return failedResult(DeviceErrorCode.INVALID_PAYLOAD, "4G/GPS 模块 IMEI 格式无效")
        }
        val identity = identityOf(imei)

        cancelledOverride = false
        val token = ++operationToken
        pendingIdentity = identity
        _state.value = DevicePairingState.Pairing(identity, DevicePairingMethod.QR_CODE)
        val bindResult = withTimeoutOrNull(request.timeoutMillis) {
            coordinator.bindAwait(imei)
        }

        if (token != operationToken || cancelledOverride) {
            return DevicePairingResult.Cancelled
        }
        if (bindResult == null) {
            val error = DeviceError(DeviceErrorCode.CONNECTION_TIMEOUT, "4G/GPS 模块 绑定超时", retryable = true)
            _state.value = DevicePairingState.Failed(error)
            return DevicePairingResult.Failed(error)
        }
        bindResult.exceptionOrNull()?.let { failure ->
            val code = (failure as? TboxApiException)?.code
            if (code == "ALREADY_BOUND" || failure.message.orEmpty().contains("已绑定到当前账号")) {
                val existing = coordinator.state.value.devices.firstOrNull { it.imei.trim() == imei }
                    ?: runCatching {
                        coordinator.refresh().join()
                        coordinator.state.value.devices.firstOrNull { it.imei.trim() == imei }
                    }.getOrNull()
                if (existing != null) {
                    val existingIdentity = runCatching { TboxDetailsMapper.toIdentity(existing) }.getOrDefault(identity)
                    val pairedAt = System.currentTimeMillis()
                    _state.value = DevicePairingState.Paired(existingIdentity, DevicePairingMethod.QR_CODE, pairedAt)
                    return DevicePairingResult.AlreadyPaired(existingIdentity, DevicePairingMethod.QR_CODE)
                }
            }
            if (code == "DEVICE_BOUND" || failure.message.orEmpty().contains("其他用户绑定")) {
                val error = DeviceError(DeviceErrorCode.BOUND_TO_OTHER_VEHICLE, "设备已被其他账号绑定，请联系管理员解绑")
                _state.value = DevicePairingState.Failed(error)
                return DevicePairingResult.Failed(error)
            }
            val error = errorFrom(failure.message)
            _state.value = DevicePairingState.Failed(error)
            return DevicePairingResult.Failed(error)
        }

        val bound = bindResult.getOrThrow()
        if (bound.imei.trim() != imei) {
            val error = DeviceError(DeviceErrorCode.SERVER_REJECTED, "服务器返回的 4G/GPS 模块 IMEI 与请求不一致")
            _state.value = DevicePairingState.Failed(error)
            return DevicePairingResult.Failed(error)
        }
        val resultIdentity = runCatching { TboxDetailsMapper.toIdentity(bound) }.getOrDefault(identity)
        val pairedAt = System.currentTimeMillis()
        _state.value = DevicePairingState.Paired(resultIdentity, DevicePairingMethod.QR_CODE, pairedAt)
        return DevicePairingResult.Success(resultIdentity, DevicePairingMethod.QR_CODE, pairedAt)
    }

    /** Convenience overload for callers that already have a validated IMEI. */
    suspend fun pair(imei: String, request: DevicePairingRequest = DevicePairingRequest()): DevicePairingResult =
        pair(TboxIdentifier(TboxIdentifierType.IMEI, imei), request)

    /**
     * The legacy coordinator does not expose cancellation for an in-flight HTTP
     * request. We invalidate this adapter operation and prevent its result from
     * being reported; the legacy request may still finish in the background,
     * but its result is ignored by this adapter.
     */
    override suspend fun cancel() {
        cancelledOverride = true
        ++operationToken
        pendingIdentity = null
        _state.value = DevicePairingState.Cancelled
    }

    fun close() {
        observationJob.cancel()
        adapterScope.cancel()
    }

    private fun mapState(value: TboxUiState): DevicePairingState {
        val identity = pendingIdentity ?: value.devices.firstOrNull()?.let(::identityOf)
        return when (value.status) {
            TboxStatus.Idle -> {
                val devices = value.devices.mapNotNull(::identityOf).distinctBy { it.hardwareKey }
                if (devices.isEmpty()) DevicePairingState.Idle
                else DevicePairingState.Discovered(devices, System.currentTimeMillis())
            }
            TboxStatus.Loading,
            TboxStatus.Querying,
            TboxStatus.CommandPending,
            -> identity?.let { DevicePairingState.Pairing(it, DevicePairingMethod.QR_CODE) }
                ?: DevicePairingState.Scanning(System.currentTimeMillis())
            TboxStatus.Online,
            TboxStatus.Offline,
            -> {
                val devices = value.devices.mapNotNull(::identityOf).distinctBy { it.hardwareKey }
                when {
                    pendingIdentity != null && identity != null -> DevicePairingState.Paired(identity, DevicePairingMethod.QR_CODE, System.currentTimeMillis())
                    devices.isNotEmpty() -> DevicePairingState.Discovered(devices, System.currentTimeMillis())
                    else -> DevicePairingState.Idle
                }
            }
            TboxStatus.Error -> DevicePairingState.Failed(errorFrom(value.error))
        }
    }

    private fun identityOf(imei: String): DeviceIdentity = DeviceIdentity(
        type = DeviceType.TBOX,
        hardwareKey = "TBOX_IMEI:${imei.trim()}",
        displayName = imei.trim(),
        imei = imei.trim(),
    ).normalized()

    private fun identityOf(device: TboxDevice): DeviceIdentity? =
        runCatching { TboxDetailsMapper.toIdentity(device) }.getOrNull()

    private fun failedResult(code: DeviceErrorCode, message: String, retryable: Boolean = false): DevicePairingResult.Failed =
        DevicePairingResult.Failed(DeviceError(code, message, retryable))

    private fun errorFrom(message: String?): DeviceError {
        val detail = message?.takeIf { it.isNotBlank() } ?: "4G/GPS 模块 绑定失败"
        val lower = detail.lowercase(Locale.ROOT)
        val code = when {
            detail.contains("登录") || detail.contains("账号") ||
                lower.contains("authentication") || lower.contains("unauthorized") || lower.contains("token") || lower.contains("401") ->
                DeviceErrorCode.AUTH_REQUIRED
            detail.contains("网络") || lower.contains("timeout") || lower.contains("connection") -> DeviceErrorCode.NETWORK_UNAVAILABLE
            detail.contains("绑定") && detail.contains("其他") -> DeviceErrorCode.BOUND_TO_OTHER_VEHICLE
            else -> DeviceErrorCode.SERVER_REJECTED
        }
        val userMessage = if (code == DeviceErrorCode.AUTH_REQUIRED) {
            "登录状态已失效，请重新登录后重试"
        } else {
            detail
        }
        return DeviceError(code, userMessage, retryable = code == DeviceErrorCode.NETWORK_UNAVAILABLE)
    }
}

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

