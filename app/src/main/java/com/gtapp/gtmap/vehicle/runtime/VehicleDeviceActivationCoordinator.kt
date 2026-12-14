/**
 * 车辆设备激活协调器。
 *
 * 边界：车辆域数据/运行时；设备协议在 device 层。
 */
package com.gtapp.gtmap.vehicle.runtime

import android.content.Context
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.bikelock.connection.BikeLockConnectionAdapter
import com.gtapp.gtmap.device.bikelock.connection.BikeLockConnectionPort
import com.gtapp.gtmap.vehicle.data.BikeLockDetailsEntity
import com.gtapp.gtmap.vehicle.data.RoomVehicleRepository
import com.gtapp.gtmap.device.core.DeviceConnectionResult
import com.gtapp.gtmap.device.core.DeviceConnectionTarget
import com.gtapp.gtmap.device.core.DeviceIdentity
import com.gtapp.gtmap.device.core.DeviceType
import com.gtapp.gtmap.device.instrument.connection.InstrumentConnectionAdapter
import com.gtapp.gtmap.device.tbox.connection.TboxConnectionAdapter
import com.gtapp.gtmap.vehicle.domain.VehicleAggregate
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.domain.InstrumentConnectionHint
import com.gtapp.gtmap.device.instrument.connection.internal.DevicePairingCoordinator
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Coordinates independent device activation for exactly one selected vehicle. */
internal class VehicleDeviceActivationCoordinator(
    context: Context,
    private val repository: com.gtapp.gtmap.vehicle.domain.VehicleRepository,
    private val session: VehicleSessionScope,
    private val bikeLock: BikeLockConnectionPort = BikeLockConnectionAdapter(context),
    private val instrument: InstrumentConnectionAdapter = InstrumentConnectionAdapter(context),
    private val tbox: TboxConnectionAdapter = TboxConnectionAdapter(context),
    private val scope: CoroutineScope = CoroutineScope(
        // 激活过程与“添加/删除车辆”并发，任何一次设备异常都不能冒泡成进程崩溃。
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, error ->
            if (error !is CancellationException) {
                GtLog.w(TAG, "activation coroutine failed message=${error.message}")
            }
        },
    ),
) {
    private val applicationContext = context.applicationContext
    private var activationJob: Job? = null
    private val stateObserverJobs = mutableMapOf<DeviceType, Job>()

    init {
        // The garage owns this adapter instance; initialize it explicitly rather
        // than relying on the legacy FormalDeviceModules singleton.
        (bikeLock as? BikeLockConnectionAdapter)?.initialize(context)
        instrument.initialize(context)
        tbox.initialize(context)
    }

    fun activate(accountId: String, vehicleId: String) {
        GtLog.i(TAG, "activate account=$accountId vehicle=$vehicleId")
        activationJob?.cancel()
        stateObserverJobs.values.forEach { it.cancel() }
        stateObserverJobs.clear()
        session.selectVehicle(vehicleId)
        val generation = session.beginVehicleTask()
        activationJob = scope.launch {
            val aggregate = runCatching { repository.observeVehicle(vehicleId).first() }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    GtLog.w(TAG, "load vehicle failed vehicle=$vehicleId message=${error.message}")
                }
                .getOrNull() ?: return@launch
            GtLog.i(TAG, "vehicle loaded vehicle=$vehicleId modules=${aggregate.modules.map { it.type to it.id }}")
            if (aggregate.vehicle.accountId != accountId || !session.isCurrent(generation, vehicleId)) return@launch
            val activatingAt = System.currentTimeMillis()
            aggregate.modules.forEach { module ->
                session.runtimeState.update(vehicleId) { state ->
                    state.copy(moduleStates = state.moduleStates + (module.id to ModuleRuntimeState(
                        connected = false,
                        online = false,
                        lastError = null,
                        receivedAt = activatingAt,
                    )))
                }
            }
            // Connection calls are one-shot, but adapters publish ongoing health
            // (including LAN probe loss). Keep the vehicle container current.
            aggregate.modules.firstOrNull { it.type == VehicleModuleType.BIKE_LOCK }?.let { module ->
                stateObserverJobs[DeviceType.BIKE_LOCK] = launchStateObserver(
                port = bikeLock,
                moduleId = module.id,
                accountId = accountId,
                vehicleId = vehicleId,
                generation = generation,
                )
            }
            aggregate.modules.firstOrNull { it.type == VehicleModuleType.INSTRUMENT }?.let { module ->
                stateObserverJobs[DeviceType.INSTRUMENT] = launchStateObserver(
                port = instrument,
                moduleId = module.id,
                accountId = accountId,
                vehicleId = vehicleId,
                generation = generation,
                )
            }
            aggregate.modules.firstOrNull { it.type == VehicleModuleType.TBOX }?.let { module ->
                stateObserverJobs[DeviceType.TBOX] = launchStateObserver(
                port = tbox,
                moduleId = module.id,
                accountId = accountId,
                vehicleId = vehicleId,
                generation = generation,
                )
            }
            val lockModule = aggregate.modules.firstOrNull { it.type == VehicleModuleType.BIKE_LOCK }
            val instrumentModule = aggregate.modules.firstOrNull { it.type == VehicleModuleType.INSTRUMENT }
            val tboxModule = aggregate.modules.firstOrNull { it.type == VehicleModuleType.TBOX }

            suspend fun connectSafely(module: com.gtapp.gtmap.vehicle.domain.VehicleModule) {
                val attempts = if (module.type == VehicleModuleType.INSTRUMENT) 3 else 1
                repeat(attempts) { attempt ->
                    val connected = runCatching {
                        connectModule(accountId, aggregate, module, generation)
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        GtLog.w(TAG, "module exception vehicle=$vehicleId module=${module.id} type=${module.type} message=${error.message}")
                        if (session.isCurrent(generation, vehicleId)) {
                            session.runtimeState.update(vehicleId) { state ->
                                state.copy(moduleStates = state.moduleStates + (module.id to ModuleRuntimeState(
                                    connected = false,
                                    online = false,
                                    lastError = error.message ?: "连接失败",
                                    receivedAt = System.currentTimeMillis(),
                                )))
                            }
                        }
                    }.getOrDefault(false)
                    if (connected || !session.isCurrent(generation, vehicleId)) return
                    if (attempt < attempts - 1) {
                        GtLog.w(TAG, "module retry vehicle=$vehicleId module=${module.id} type=${module.type} attempt=${attempt + 1}")
                        delay(600L)
                    }
                }
            }

            // Load the Room endpoint before the LAN fast probe so a remembered
            // instrument can be reached without waiting for the lock path.
            instrumentModule?.let { rememberInstrumentEndpoint(it) }

            // 蓝牙锁、TBOX 和仪表并发激活。早期版本就是并发连接；现在只把
            // “创建 GATT 的那一瞬间”串行化，服务发现、认证和仪表配网都不再
            // 互相阻塞。
            val lockJob = lockModule?.let { module ->
                async(Dispatchers.IO) { connectSafely(module) }
            }
            val tboxJob = tboxModule?.let { module ->
                async(Dispatchers.IO) { connectSafely(module) }
            }
            val instrumentJob = instrumentModule?.let { module ->
                async(Dispatchers.IO) { connectSafely(module) }
            }
            listOfNotNull(lockJob, tboxJob, instrumentJob).awaitAll()
        }
    }

    fun cancel() {
        activationJob?.cancel()
        activationJob = null
        stateObserverJobs.values.forEach { it.cancel() }
        stateObserverJobs.clear()
        session.invalidateTasks()
    }

    fun close() {
        cancel()
        (bikeLock as? BikeLockConnectionAdapter)?.close()
        instrument.close()
        tbox.close()
        scope.coroutineContext[Job]?.cancel()
    }

    private fun deviceTarget(
        accountId: String,
        aggregate: VehicleAggregate,
        module: com.gtapp.gtmap.vehicle.domain.VehicleModule,
    ): DeviceConnectionTarget {
        val identity = when (module.type) {
            VehicleModuleType.BIKE_LOCK -> DeviceIdentity(
                type = DeviceType.BIKE_LOCK,
                hardwareKey = module.hardwareKey,
                displayName = module.displayName,
                modelCode = module.modelCode,
                macAddress = module.hardwareKey.substringAfter("BIKE_LOCK:", "").takeIf { it.isNotBlank() },
            )
            VehicleModuleType.INSTRUMENT -> DeviceIdentity(
                type = DeviceType.INSTRUMENT,
                hardwareKey = module.hardwareKey,
                displayName = module.displayName,
                modelCode = module.modelCode,
                serialNumber = module.hardwareKey.substringAfter("INSTRUMENT:", "").takeIf { it.isNotBlank() },
            )
            VehicleModuleType.TBOX -> DeviceIdentity(
                type = DeviceType.TBOX,
                hardwareKey = module.hardwareKey,
                displayName = module.displayName,
                modelCode = module.modelCode,
                serialNumber = module.hardwareKey.substringAfter("TBOX_SN:", "").takeIf { module.hardwareKey.startsWith("TBOX_SN:", true) },
            )
        }
        return DeviceConnectionTarget(
            identity = identity,
            accountId = accountId,
            vehicleId = aggregate.vehicle.id,
            moduleId = module.id,
        )
    }

    private suspend fun rememberInstrumentEndpoint(
        module: com.gtapp.gtmap.vehicle.domain.VehicleModule,
    ) {
        val hint = repository.instrumentConnectionHint(module.id) ?: return
        if (hint.deviceId.isBlank() || (hint.ip.isBlank() && hint.bleMac.isBlank())) return
        val expectedSerial = module.hardwareKey
            .substringAfter("INSTRUMENT:", "")
            .takeIf { it.isNotBlank() }
        if (expectedSerial != null && !hint.deviceId.equals(expectedSerial, ignoreCase = true)) return
        runCatching {
            DevicePairingCoordinator.rememberVehicleEndpoint(
                context = applicationContext,
                device = RememberedInstrumentDevice(
                    deviceId = hint.deviceId,
                    wifiMac = hint.wifiMac,
                    bleMac = hint.bleMac,
                    ip = hint.ip,
                    port = hint.port,
                    lastSeenAtMillis = hint.lastSeenAt,
                ),
            )
        }
    }

    private suspend fun connectModule(
        accountId: String,
        aggregate: VehicleAggregate,
        module: com.gtapp.gtmap.vehicle.domain.VehicleModule,
        generation: Long,
    ): Boolean {
        val target = deviceTarget(accountId, aggregate, module)
        val result = when (module.type) {
            VehicleModuleType.BIKE_LOCK -> {
                val connected = bikeLock.connect(target)
                // Identity is authoritative once observed: persist it immediately
                // so a later restart uses Room instead of requerying/guessing.
                if (connected is DeviceConnectionResult.Connected) {
                    persistBikeLockIdentity(module.id)
                }
                connected
            }
            VehicleModuleType.INSTRUMENT -> {
                rememberInstrumentEndpoint(module)
                instrument.connect(target)
            }
            VehicleModuleType.TBOX -> tbox.connect(target)
        }
        val failure = (result as? DeviceConnectionResult.Failed)?.error
        GtLog.i(TAG, "module result vehicle=${aggregate.vehicle.id} module=${module.id} type=${module.type} result=${result::class.simpleName} code=${failure?.code} message=${failure?.message}")
        val connected = result is DeviceConnectionResult.Connected
        if (!session.isCurrent(generation, aggregate.vehicle.id)) return false
        session.runtimeState.update(aggregate.vehicle.id) { state ->
            state.copy(moduleStates = state.moduleStates + (module.id to ModuleRuntimeState(
                connected = connected,
                online = connected,
                lastError = (result as? DeviceConnectionResult.Failed)?.error?.message,
                receivedAt = System.currentTimeMillis(),
            )))
        }
        return connected
    }

    private suspend fun persistBikeLockIdentity(moduleId: String) {
        val adapter = bikeLock as? BikeLockConnectionAdapter ?: return
        val device = adapter.currentDevice() ?: return
        val model = device.vehicleModelCode?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val repo = repository as? RoomVehicleRepository ?: return
        val profileKey = if (model.equals("DW01", ignoreCase = true)) "DW01A" else model.uppercase()
        runCatching {
            repo.updateModuleIdentity(moduleId, model, profileKey)
            repo.syncBikeLockDetails(
                moduleId = moduleId,
                details = BikeLockDetailsEntity(
                    moduleId = moduleId,
                    address = device.address,
                    profile = device.profile.name,
                    vehicleBrand = device.vehicleBrand,
                    vehicleVersion = device.vehicleVersion,
                    vehicleHostsUpVersion = device.vehicleHostsUpVersion,
                    vehiclePageKey = device.vehiclePageKey,
                    vehicleImageAsset = device.vehicleImageAsset,
                    systemBonded = device.systemBonded,
                    identityConfirmedAt = device.identityConfirmedAt,
                    lastSuccessfulConnectionAt = System.currentTimeMillis(),
                    lastSelectedAt = device.lastSelectedAt,
                    vehicleModelCode = model,
                ),
            )
        }.onFailure { error ->
            GtLog.w(TAG, "persist bike identity failed module=$moduleId message=${error.message}")
        }
    }

    private fun launchStateObserver(
        port: com.gtapp.gtmap.device.core.DeviceConnectionSource,
        moduleId: String,
        accountId: String,
        vehicleId: String,
        generation: Long,
    ): Job = scope.launch {
        port.observeState().collect { state ->
            val target = when (state) {
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Connected -> state.target
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Connecting -> state.target
                is com.gtapp.gtmap.device.core.DeviceConnectionState.DiscoveringServices -> state.target
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Authenticating -> state.target
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Reconnecting -> state.target
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Disconnecting -> state.target
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Failed -> state.target
                com.gtapp.gtmap.device.core.DeviceConnectionState.Disconnected -> null
            }
            if ((target != null && target.accountId != accountId) ||
                (target != null && target.vehicleId != vehicleId) ||
                (target != null && target.moduleId != moduleId) ||
                !session.isCurrent(generation, vehicleId)
            ) return@collect
            val targetModuleId = target?.moduleId ?: moduleId
            val connected: Boolean
            val online: Boolean
            val error: String?
            val receivedAt: Long
            when (state) {
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Connected -> {
                    connected = true
                    online = true
                    error = null
                    receivedAt = state.lastSeenAtMillis
                }
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Connecting,
                is com.gtapp.gtmap.device.core.DeviceConnectionState.DiscoveringServices,
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Authenticating,
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Reconnecting -> {
                    connected = false
                    online = false
                    error = null
                    receivedAt = System.currentTimeMillis()
                }
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Failed -> {
                    connected = false
                    online = false
                    error = state.error.message
                    receivedAt = System.currentTimeMillis()
                }
                is com.gtapp.gtmap.device.core.DeviceConnectionState.Disconnecting,
                com.gtapp.gtmap.device.core.DeviceConnectionState.Disconnected -> {
                    connected = false
                    online = false
                    error = null
                    receivedAt = System.currentTimeMillis()
                }
            }
            session.runtimeState.update(vehicleId) { current ->
                current.copy(moduleStates = current.moduleStates + (targetModuleId to ModuleRuntimeState(
                    connected = connected,
                    online = online,
                    lastError = error,
                    receivedAt = receivedAt,
                )))
            }
            GtLog.d(TAG, "state vehicle=$vehicleId module=$targetModuleId state=${state::class.simpleName} online=$online")
        }
    }

    private companion object {
        const val TAG = "VehicleActivation"
        const val INSTRUMENT_FAST_LAN_TIMEOUT_MS = 2_500L
    }
}
