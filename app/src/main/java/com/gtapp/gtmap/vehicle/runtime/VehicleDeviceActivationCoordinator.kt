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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Coordinates independent device activation for exactly one selected vehicle. */
internal class VehicleDeviceActivationCoordinator(
    context: Context,
    private val repository: com.gtapp.gtmap.vehicle.domain.VehicleRepository,
    private val session: VehicleSessionScope,
    private val bikeLock: BikeLockConnectionPort = BikeLockConnectionAdapter(context),
    private val instrument: InstrumentConnectionAdapter = InstrumentConnectionAdapter(context),
    private val tbox: TboxConnectionAdapter = TboxConnectionAdapter(context),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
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
            val aggregate = repository.observeVehicle(vehicleId).first() ?: return@launch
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
            aggregate.modules.mapNotNull { module ->
                GtLog.i(TAG, "module connecting vehicle=$vehicleId module=${module.id} type=${module.type} key=${module.hardwareKey}")
                async(Dispatchers.IO) {
                    runCatching { connectModule(accountId, aggregate, module, generation) }
                        .onFailure { error ->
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
                        }
                }
            }.awaitAll()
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

    private suspend fun connectModule(
        accountId: String,
        aggregate: VehicleAggregate,
        module: com.gtapp.gtmap.vehicle.domain.VehicleModule,
        generation: Long,
    ) {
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
        val target = DeviceConnectionTarget(
            identity = identity,
            accountId = accountId,
            vehicleId = aggregate.vehicle.id,
            moduleId = module.id,
        )
        val result = when (module.type) {
            VehicleModuleType.BIKE_LOCK -> bikeLock.connect(target)
            VehicleModuleType.INSTRUMENT -> {
                repository.instrumentConnectionHint(module.id)?.let { hint ->
                    if (hint.deviceId.equals(identity.serialNumber, ignoreCase = true) &&
                        (hint.ip.isNotBlank() || hint.bleMac.isNotBlank())
                    ) {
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
                instrument.connect(target)
            }
            VehicleModuleType.TBOX -> tbox.connect(target)
        }
        val failure = (result as? DeviceConnectionResult.Failed)?.error
        GtLog.i(TAG, "module result vehicle=${aggregate.vehicle.id} module=${module.id} type=${module.type} result=${result::class.simpleName} code=${failure?.code} message=${failure?.message}")
        val connected = result is DeviceConnectionResult.Connected
        if (!session.isCurrent(generation, aggregate.vehicle.id)) return
        session.runtimeState.update(aggregate.vehicle.id) { state ->
            state.copy(moduleStates = state.moduleStates + (module.id to ModuleRuntimeState(
                connected = connected,
                online = connected,
                lastError = (result as? DeviceConnectionResult.Failed)?.error?.message,
                receivedAt = System.currentTimeMillis(),
            )))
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
    }
}
