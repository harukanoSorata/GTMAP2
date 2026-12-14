/**
 * 车辆运行态、会话作用域、路由与 TBOX ServerId。
 *
 * 边界：车辆域数据/运行时；设备协议在 device 层。
 */
package com.gtapp.gtmap.vehicle.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.gtapp.gtmap.LocalAccountState
import com.gtapp.gtmap.vehicle.domain.VehicleIdentity
import java.security.MessageDigest
import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import com.gtapp.gtmap.vehicle.domain.VehicleAggregate
import com.gtapp.gtmap.vehicle.domain.VehicleModule
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.domain.VehicleRepository
import kotlinx.coroutines.flow.firstOrNull
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import com.gtapp.gtmap.device.bikelock.connection.BikeLockConnectionPort
import com.gtapp.gtmap.device.core.DeviceConnectionState
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlChannel
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlEvent
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlStateStore
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

data class VehicleLocation(val latitude: Double, val longitude: Double, val receivedAt: Long)

data class ModuleRuntimeState(
    val connected: Boolean = false,
    val online: Boolean = false,
    val lastError: String? = null,
    val receivedAt: Long? = null,
)

data class VehicleRuntimeState(
    val vehicleId: String,
    val moduleStates: Map<String, ModuleRuntimeState> = emptyMap(),
    val doorsLocked: Boolean? = null,
    val poweredOn: Boolean? = null,
    val tailgateOpen: Boolean? = null,
    val location: VehicleLocation? = null,
    val receivedAt: Long? = null,
)

/** In-memory runtime state keyed by vehicle. Nothing from this class is persisted. */
class VehicleRuntimeStateStore {
    private val states = MutableStateFlow<Map<String, VehicleRuntimeState>>(emptyMap())
    val state: StateFlow<Map<String, VehicleRuntimeState>> = states.asStateFlow()

    fun update(vehicleId: String, transform: (VehicleRuntimeState) -> VehicleRuntimeState) {
        val current = states.value[vehicleId] ?: VehicleRuntimeState(vehicleId)
        states.value = states.value + (vehicleId to transform(current))
    }

    fun clearVehicle(vehicleId: String) {
        states.value = states.value - vehicleId
    }

    fun clear() {
        states.value = emptyMap()
    }
}



/** Resolves a stable local database scope without exposing a password or token. */
object AccountScopeResolver {
    fun resolve(account: LocalAccountState): String {
        if (!account.loggedIn) return VehicleIdentity.GUEST_ACCOUNT_ID
        return resolveGarageScope(account)
    }

    /**
     * Resolves the local owner of a garage. Logout removes authentication, not
     * the user's locally cached vehicles, so this deliberately does not depend
     * on [LocalAccountState.loggedIn]. Network operations must still use
     * [LocalAccountState.loggedIn] as their authorization gate.
     */
    fun resolveGarageScope(account: LocalAccountState): String {
        account.accountId.trim().takeIf { it.isNotEmpty() }?.let { return "remote:$it" }
        val phone = account.phone.trim()
        if (phone.isNotEmpty()) return "local:${sha256(phone)}"
        val username = account.username.trim()
        if (username.isNotEmpty()) return "local:${sha256(username)}"
        return VehicleIdentity.GUEST_ACCOUNT_ID
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }
}



data class ResolvedTboxServerIds(
    val serverVehicleId: String,
    val serverModuleId: String,
)

/**
 * Resolves server-backed IDs for a selected vehicle's TBOX module. When the
 * local snapshot is still local-only, this performs one reconciliation sync and
 * then refuses to fall back to local UUIDs.
 */
suspend fun resolveServerTboxIds(
    repository: VehicleRepository,
    cloudRepository: CloudVehicleRepository,
    accountId: String,
    vehicleId: String,
): Result<ResolvedTboxServerIds> = runCatching {
    var aggregate = repository.observeVehicle(vehicleId).firstOrNull()
        ?: throw VehicleTargetException("车辆不存在")
    var module = aggregate.modules.firstOrNull { it.type == VehicleModuleType.TBOX }
        ?: throw VehicleTargetException("当前车辆未绑定 4G/GPS 模块")
    if (aggregate.vehicle.serverVehicleId.isNullOrBlank() || module.serverModuleId.isNullOrBlank()) {
        val syncResult = cloudRepository.sync(accountId)
        check(syncResult.isSuccess) { syncResult.exceptionOrNull()?.message ?: "4G/GPS 模块 云端同步失败" }
        aggregate = repository.observeVehicle(vehicleId).firstOrNull()
            ?: throw VehicleTargetException("车辆不存在")
        module = aggregate.modules.firstOrNull { it.type == VehicleModuleType.TBOX }
            ?: throw VehicleTargetException("当前车辆未绑定 4G/GPS 模块")
    }
    val serverVehicleId = aggregate.vehicle.serverVehicleId?.takeIf { it.isNotBlank() }
    val serverModuleId = module.serverModuleId?.takeIf { it.isNotBlank() }
    if (serverVehicleId == null || serverModuleId == null) {
        throw VehicleTargetException("4G/GPS 模块 云端未同步，请重新扫码绑定")
    }
    ResolvedTboxServerIds(serverVehicleId, serverModuleId)
}

/**
 * Runtime-only owner for the currently selected account and vehicle.
 * It deliberately does not persist connection sessions or protocol state.
 */
class VehicleSessionScope {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val generation = AtomicLong(0L)
    private val _accountScope = MutableStateFlow(VehicleIdentity.GUEST_ACCOUNT_ID)
    private val _selectedVehicleId = MutableStateFlow<String?>(null)
    val runtimeState = VehicleRuntimeStateStore()
    /** BCM state is runtime-only and scoped to this account/session. */
    val bcmState = com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlStateStore()

    val coroutineScope: CoroutineScope = scope
    val accountScope: StateFlow<String> = _accountScope.asStateFlow()
    val selectedVehicleId: StateFlow<String?> = _selectedVehicleId.asStateFlow()

    fun switchAccount(accountScope: String) {
        val normalized = VehicleIdentity.requireAccountId(accountScope)
        if (_accountScope.value == normalized) return
        generation.incrementAndGet()
        _selectedVehicleId.value = null
        runtimeState.clear()
        bcmState.clear()
        _accountScope.value = normalized
    }

    fun selectVehicle(vehicleId: String) {
        val normalized = vehicleId.trim().takeIf { it.isNotEmpty() }
        if (_selectedVehicleId.value != normalized) {
            _selectedVehicleId.value?.let { previous ->
                bcmState.clearVehicle(previous)
                runtimeState.clearVehicle(previous)
            }
            generation.incrementAndGet()
            _selectedVehicleId.value = normalized
        }
    }

    /** Returns the current generation for a task; starting a task must not invalidate siblings. */
    fun beginVehicleTask(): Long = generation.get()

    fun invalidateTasks() {
        generation.incrementAndGet()
    }

    fun isCurrent(taskGeneration: Long, vehicleId: String): Boolean =
        taskGeneration == generation.get() && _selectedVehicleId.value == vehicleId

    fun cancel() {
        runtimeState.clear()
        bcmState.clear()
        scope.cancel()
    }
}

class VehicleTargetException(message: String) : IllegalStateException(message)

data class VehicleCoordinatorTarget(
    val vehicleId: String,
    val module: VehicleModule,
)

/** Validates coordinator targets before delegating to existing BLE/TBOX/instrument code. */
class VehicleCoordinatorTargetResolver(private val repository: VehicleRepository) {
    suspend fun requireModule(
        vehicleId: String,
        moduleId: String,
        type: VehicleModuleType,
    ): VehicleCoordinatorTarget {
        val aggregate = repository.loadAggregateOnce(vehicleId)
            ?: throw VehicleTargetException("vehicle does not exist")
        val module = aggregate.modules.firstOrNull { it.id == moduleId }
            ?: throw VehicleTargetException("module does not belong to vehicle")
        if (module.type != type) throw VehicleTargetException("module type does not match coordinator")
        return VehicleCoordinatorTarget(vehicleId, module)
    }

    suspend fun requireModule(
        accountId: String,
        vehicleId: String,
        moduleId: String,
        type: VehicleModuleType,
    ): VehicleCoordinatorTarget {
        val aggregate = repository.loadAggregateOnce(vehicleId)
            ?: throw VehicleTargetException("车辆不存在")
        if (aggregate.vehicle.accountId != accountId.trim()) {
            throw VehicleTargetException("车辆不属于当前账号")
        }
        val module = aggregate.modules.firstOrNull { it.id == moduleId }
            ?: throw VehicleTargetException("模块不属于当前车辆")
        if (module.type != type) throw VehicleTargetException("模块类型不匹配")
        return VehicleCoordinatorTarget(vehicleId, module)
    }

    suspend fun findModule(vehicleId: String, type: VehicleModuleType): VehicleCoordinatorTarget? {
        val aggregate = repository.loadAggregateOnce(vehicleId) ?: return null
        return aggregate.modules.firstOrNull { it.type == type }?.let {
            VehicleCoordinatorTarget(vehicleId, it)
        }
    }

    suspend fun requireAnyModule(vehicleId: String, type: VehicleModuleType): VehicleCoordinatorTarget =
        findModule(vehicleId, type) ?: throw VehicleTargetException("当前车辆未绑定${type.displayName()}")

    suspend fun requireAnyModule(accountId: String, vehicleId: String, type: VehicleModuleType): VehicleCoordinatorTarget {
        val aggregate = repository.loadAggregateOnce(vehicleId)
            ?: throw VehicleTargetException("车辆不存在")
        if (aggregate.vehicle.accountId != accountId.trim()) {
            throw VehicleTargetException("车辆不属于当前账号")
        }
        return aggregate.modules.firstOrNull { it.type == type }?.let {
            VehicleCoordinatorTarget(vehicleId, it)
        } ?: throw VehicleTargetException("当前车辆未绑定${type.displayName()}")
    }

    private fun VehicleModuleType.displayName(): String = when (this) {
        VehicleModuleType.BIKE_LOCK -> "蓝牙车锁"
        VehicleModuleType.TBOX -> "4G/GPS 模块"
        VehicleModuleType.INSTRUMENT -> "投屏仪表"
    }

    private suspend fun VehicleRepository.loadAggregateOnce(vehicleId: String): VehicleAggregate? =
        observeVehicle(vehicleId).firstOrNull()
}

sealed interface VehicleAction {
    data object Lock : VehicleAction
    data object Unlock : VehicleAction
    data object PowerOn : VehicleAction
    data object PowerOff : VehicleAction
    data object OpenTailgate : VehicleAction
    data object FindCar : VehicleAction
    data object RefreshLocation : VehicleAction
}

sealed interface VehicleCommandResult {
    data class BluetoothSuccess(val action: VehicleAction) : VehicleCommandResult
    data class TboxSubmitted(val commandId: String?, val status: String = "submitted", val message: String? = null) : VehicleCommandResult
    data class Failed(val reason: String, val code: String) : VehicleCommandResult
}

/** Selects a module owned by one vehicle; never falls back to a global active device. */
class VehicleRuntimeRouter(
    private val repository: VehicleRepository,
    private val cloudRepository: CloudVehicleRepository,
    private val runtimeState: VehicleRuntimeStateStore? = null,
    private val bikeLockConnection: BikeLockConnectionPort? = null,
    private val bcmState: BcmControlStateStore? = null,
) {
    suspend fun send(vehicleId: String, action: VehicleAction): VehicleCommandResult {
        val aggregate = repository.observeVehicle(vehicleId).first()
            ?: return VehicleCommandResult.Failed("车辆不存在", "VEHICLE_NOT_FOUND")
        val ble = aggregate.modules.firstOrNull { it.type == VehicleModuleType.BIKE_LOCK }
        val tbox = aggregate.modules.firstOrNull { it.type == VehicleModuleType.TBOX }

        bcmState?.ensureSession(vehicleId)

        // A control command is often issued immediately after a transient GATT
        // reconnect. Give the auto-reconnect a short grace period instead of
        // reporting "no control channel" while the lock is still coming back.
        if (action != VehicleAction.RefreshLocation && ble != null && !isActiveBle(ble.hardwareKey)) {
            awaitBleActive(ble.hardwareKey)
        }

        if (action != VehicleAction.RefreshLocation && ble != null && isActiveBle(ble.hardwareKey)) {
            val command = action.toBleCommand() 
            val bleToken = bcmState?.beginAction(vehicleId, action, BcmControlChannel.BLE)
            val bleOutcome = withTimeoutOrNull(3_500L) {
                bikeLockConnection?.sendCommand(
                    target = com.gtapp.gtmap.device.core.DeviceConnectionTarget(
                        identity = com.gtapp.gtmap.device.core.DeviceIdentity(
                            type = com.gtapp.gtmap.device.core.DeviceType.BIKE_LOCK,
                            hardwareKey = ble.hardwareKey,
                            macAddress = ble.hardwareKey.substringAfter("BIKE_LOCK:").takeIf { it.isNotBlank() },
                        ),
                        vehicleId = vehicleId,
                        moduleId = ble.id,
                    ),
                    command = command.first,
                    payload = command.second,
                )
            }
            if (bleOutcome?.getOrNull() == true) {
                bleToken?.let { token ->
                    bcmState?.dispatch(
                        BcmControlEvent.ActionAcknowledged(
                            vehicleId = token.vehicleId,
                            generation = token.generation,
                            action = token.action,
                            channel = token.channel,
                            requestId = token.requestId,
                        )
                    )
                }
                runtimeState?.update(vehicleId) { current ->
                    current.copy(
                        moduleStates = current.moduleStates + (ble.id to ModuleRuntimeState(
                            connected = true,
                            online = true,
                            receivedAt = System.currentTimeMillis(),
                        )),
                        tailgateOpen = action.tailgateState(current.tailgateOpen),
                        receivedAt = System.currentTimeMillis(),
                    )
                }
                return VehicleCommandResult.BluetoothSuccess(action)
            }
            // A connected lock answered but did not acknowledge the command.
            // Treat this as a business-level "unsupported/no reply" result and
            // keep the link alive; it must never look like a transport failure.
            if (bleOutcome?.isSuccess == true && bleOutcome.getOrNull() == false) {
                bleToken?.let { token ->
                    bcmState?.dispatch(
                        BcmControlEvent.ActionRejected(token.vehicleId, token.generation, token.requestId)
                    )
                }
                return VehicleCommandResult.Failed("设备未响应该操作，当前主机可能不支持该功能", "COMMAND_NOT_SUPPORTED")
            }
            bleToken?.let { token ->
                bcmState?.dispatch(
                    BcmControlEvent.ActionRejected(token.vehicleId, token.generation, token.requestId)
                )
            }
        }

        if (tbox == null) {
            runtimeState?.update(vehicleId) { current ->
                current.copy(receivedAt = System.currentTimeMillis())
            }
            return if (ble != null) {
                // The vehicle does have a Bluetooth control module, but its
                // session is still reconnecting. This is a "wait" state, not a
                // missing-channel configuration error.
                VehicleCommandResult.Failed("蓝牙正在重连，请稍后再试", "BLE_RECONNECTING")
            } else {
                VehicleCommandResult.Failed("当前车辆没有可用控制通道", "NO_SAME_VEHICLE_CHANNEL")
            }
        }
        val tboxModule = tbox
        val resolvedIds = resolveServerTboxIds(repository, cloudRepository, aggregate.vehicle.accountId, vehicleId)
        if (resolvedIds.isFailure) {
            val reason = resolvedIds.exceptionOrNull()?.message ?: "4G/GPS 模块 云端未同步，请重新扫码绑定"
            return VehicleCommandResult.Failed(reason, "TBOX_NOT_SYNCED")
        }
        val serverVehicleId = resolvedIds.getOrThrow().serverVehicleId
        val serverModuleId = resolvedIds.getOrThrow().serverModuleId
        val requestId = UUID.randomUUID().toString()
        val tboxToken = bcmState?.beginAction(vehicleId, action, BcmControlChannel.TBOX)
        return runCatching {
            val result = if (action == VehicleAction.RefreshLocation) {
                cloudRepository.sendLocationCommand(serverVehicleId, serverModuleId, requestId)
            } else {
                cloudRepository.sendCommand(
                    serverVehicleId = serverVehicleId,
                    serverModuleId = serverModuleId,
                    action = action.toTboxAction(),
                    clientRequestId = requestId,
                    controlKey = action.toControlKey(),
                    desired = action.toControlDesired(),
                )
            }
            fun recordSequence(info: org.json.JSONObject) {
                val controlKey = info.optString("controlKey").takeIf { it.isNotBlank() }
                val commandSeq = info.optLong("commandSeq", 0L)
                if (controlKey != null && commandSeq > 0L) {
                    tboxToken?.let { token ->
                        bcmState?.dispatch(
                            BcmControlEvent.CommandSequenced(
                                vehicleId = token.vehicleId,
                                generation = token.generation,
                                controlKey = controlKey,
                                seq = commandSeq,
                            )
                        )
                    }
                }
            }
            // Record the server-assigned K as soon as the submit response is
            // available, before the status poll can deliver an older snapshot.
            recordSequence(result)
            val commandId = result.optString("id").takeIf { it.isNotBlank() }
            // 只认设备终态（accepted 不是成功）；统一 12s 生命周期。
            val final = commandId?.let { cloudRepository.awaitCommand(it, attempts = 60) } ?: result
            recordSequence(final)
            val finalStatus = final.optString("status", "submitted").lowercase()
            if (finalStatus in setOf("failed", "error", "timeout", "offline")) {
                tboxToken?.let { token ->
                    bcmState?.dispatch(BcmControlEvent.ActionRejected(token.vehicleId, token.generation, token.requestId))
                }
                runtimeState?.update(vehicleId) { current ->
                    current.copy(moduleStates = current.moduleStates + (tboxModule.id to ModuleRuntimeState(
                        online = false,
                        lastError = final.optString("message").ifBlank { finalStatus },
                        receivedAt = System.currentTimeMillis(),
                    )))
                }
                return@runCatching VehicleCommandResult.Failed(
                    final.optString("message").ifBlank { "4G/GPS 模块 命令未成功" },
                    "TBOX_COMMAND_${finalStatus.uppercase()}",
                )
            }
            if (finalStatus !in setOf("success", "succeeded", "completed", "accepted")) {
                tboxToken?.let { token ->
                    bcmState?.dispatch(BcmControlEvent.ActionRejected(token.vehicleId, token.generation, token.requestId))
                }
                return@runCatching VehicleCommandResult.TboxSubmitted(
                    commandId = commandId,
                    status = finalStatus,
                    message = final.optString("message").takeIf { it.isNotBlank() },
                )
            }
            tboxToken?.let { token ->
                bcmState?.dispatch(
                    BcmControlEvent.ActionAcknowledged(
                        vehicleId = token.vehicleId,
                        generation = token.generation,
                        action = token.action,
                        channel = token.channel,
                        requestId = token.requestId,
                    )
                )
            }
            runtimeState?.update(vehicleId) { current ->
                current.copy(
                    moduleStates = current.moduleStates + (tboxModule.id to ModuleRuntimeState(
                        online = true,
                        receivedAt = System.currentTimeMillis(),
                    )),
                    tailgateOpen = action.tboxTailgateState(current.tailgateOpen),
                    receivedAt = System.currentTimeMillis(),
                )
            }
            VehicleCommandResult.TboxSubmitted(
                commandId = commandId,
                status = finalStatus,
                message = final.optString("message").takeIf { it.isNotBlank() },
            )
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            tboxToken?.let { token ->
                bcmState?.dispatch(BcmControlEvent.ActionRejected(token.vehicleId, token.generation, token.requestId))
            }
            runtimeState?.update(vehicleId) { current ->
                current.copy(moduleStates = current.moduleStates + (tboxModule.id to ModuleRuntimeState(
                    lastError = error.message ?: "命令下发失败",
                    receivedAt = System.currentTimeMillis(),
                )))
            }
            VehicleCommandResult.Failed(error.message ?: "车辆命令下发失败", "COMMAND_ROUTE_FAILED")
        }
    }

    /** Account-scoped entry point for callers that already have the session scope. */
    suspend fun sendForAccount(
        accountId: String,
        vehicleId: String,
        action: VehicleAction,
    ): VehicleCommandResult {
        val aggregate = repository.observeVehicle(vehicleId).first()
            ?: return VehicleCommandResult.Failed("车辆不存在", "VEHICLE_NOT_FOUND")
        if (aggregate.vehicle.accountId != accountId.trim()) {
            return VehicleCommandResult.Failed("车辆不属于当前账号", "ACCOUNT_MISMATCH")
        }
        return send(vehicleId, action)
    }

    private fun isActiveBle(hardwareKey: String): Boolean {
        val state = bikeLockConnection?.observeState()?.value ?: return false
        return state is DeviceConnectionState.Connected &&
            state.target.identity.hardwareKey.equals(hardwareKey, ignoreCase = true)
    }

    /**
     * Waits briefly for the lock's automatic reconnect to finish. Device
     * connections are owner-scoped, so this never moves the command to another
     * vehicle or another module.
     */
    private suspend fun awaitBleActive(hardwareKey: String, timeoutMillis: Long = 5_000L): Boolean {
        if (bikeLockConnection == null) return false
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (isActiveBle(hardwareKey)) return true
            delay(150L)
        }
        return isActiveBle(hardwareKey)
    }

    private fun VehicleAction.toBleCommand(): Pair<Int, ByteArray> = when (this) {
        VehicleAction.Lock -> 0x21 to byteArrayOf(0)
        VehicleAction.Unlock -> 0x21 to byteArrayOf(1)
        VehicleAction.PowerOn -> 0x24 to byteArrayOf(1)
        VehicleAction.PowerOff -> 0x23 to byteArrayOf(1)
        VehicleAction.OpenTailgate -> 0x22 to byteArrayOf(1)
        VehicleAction.FindCar -> 0x29 to byteArrayOf(1)
        VehicleAction.RefreshLocation -> 0x14 to byteArrayOf(1)
    }

    private fun VehicleAction.toTboxAction(): String = when (this) {
        VehicleAction.Lock -> "lock"
        VehicleAction.Unlock -> "unlock"
        VehicleAction.PowerOn -> "powerOn"
        VehicleAction.PowerOff -> "powerOff"
        VehicleAction.OpenTailgate -> "openTrunk"
        VehicleAction.FindCar -> "findCar"
        VehicleAction.RefreshLocation -> "getLocation"
    }

    /**
     * Logical control key. Physical buttons such as power-on/power-off or
     * lock/unlock share one key so a delayed reply for the same control can
     * be ordered independently from other controls.
     */
    private fun VehicleAction.toControlKey(): String? = when (this) {
        VehicleAction.Lock, VehicleAction.Unlock -> "lock"
        VehicleAction.PowerOn, VehicleAction.PowerOff -> "power"
        VehicleAction.OpenTailgate -> "trunk"
        VehicleAction.FindCar -> "find"
        VehicleAction.RefreshLocation -> null
    }

    private fun VehicleAction.toControlDesired(): Int? = when (this) {
        VehicleAction.Lock, VehicleAction.PowerOn, VehicleAction.OpenTailgate, VehicleAction.FindCar -> 1
        VehicleAction.Unlock, VehicleAction.PowerOff -> 0
        VehicleAction.RefreshLocation -> null
    }

    private fun VehicleAction.tailgateState(current: Boolean?): Boolean? = when (this) {
        VehicleAction.OpenTailgate -> true
        else -> current
    }

    private fun VehicleAction.tboxTailgateState(current: Boolean?): Boolean? = tailgateState(current)
}
