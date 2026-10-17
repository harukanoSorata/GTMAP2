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
        ?: throw VehicleTargetException("当前车辆未绑定 TBOX")
    if (aggregate.vehicle.serverVehicleId.isNullOrBlank() || module.serverModuleId.isNullOrBlank()) {
        val syncResult = cloudRepository.sync(accountId)
        check(syncResult.isSuccess) { syncResult.exceptionOrNull()?.message ?: "TBOX 云端同步失败" }
        aggregate = repository.observeVehicle(vehicleId).firstOrNull()
            ?: throw VehicleTargetException("车辆不存在")
        module = aggregate.modules.firstOrNull { it.type == VehicleModuleType.TBOX }
            ?: throw VehicleTargetException("当前车辆未绑定 TBOX")
    }
    val serverVehicleId = aggregate.vehicle.serverVehicleId?.takeIf { it.isNotBlank() }
    val serverModuleId = module.serverModuleId?.takeIf { it.isNotBlank() }
    if (serverVehicleId == null || serverModuleId == null) {
        throw VehicleTargetException("TBOX 云端未同步，请重新扫码绑定")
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
        VehicleModuleType.TBOX -> "TBOX"
        VehicleModuleType.INSTRUMENT -> "投屏仪表"
    }

    private suspend fun VehicleRepository.loadAggregateOnce(vehicleId: String): VehicleAggregate? =
        observeVehicle(vehicleId).firstOrNull()
}
