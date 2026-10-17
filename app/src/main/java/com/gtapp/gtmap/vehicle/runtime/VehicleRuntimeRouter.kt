package com.gtapp.gtmap.vehicle.runtime

import com.gtapp.gtmap.device.bikelock.connection.BikeLockConnectionPort
import com.gtapp.gtmap.device.core.DeviceConnectionState
import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.domain.VehicleRepository
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlChannel
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlEvent
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlStateStore
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

sealed interface VehicleAction {
    data object Lock : VehicleAction
    data object Unlock : VehicleAction
    data object PowerOn : VehicleAction
    data object PowerOff : VehicleAction
    data object OpenTailgate : VehicleAction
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

        if (action != VehicleAction.RefreshLocation && ble != null && isActiveBle(ble.hardwareKey)) {
            val command = action.toBleCommand() 
            val bleToken = bcmState?.beginAction(vehicleId, action, BcmControlChannel.BLE)
            val bleOutcome = withTimeoutOrNull(2_000L) {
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
            // A connected lock can explicitly reject a command. This is a
            // business failure, not a transport failure, so do not duplicate
            // the action through TBOX.
            if (bleOutcome?.isSuccess == true && bleOutcome.getOrNull() == false) {
                bleToken?.let { token ->
                    bcmState?.dispatch(
                        BcmControlEvent.ActionRejected(token.vehicleId, token.generation, token.requestId)
                    )
                }
                return VehicleCommandResult.Failed("蓝牙设备拒绝了当前操作", "COMMAND_REJECTED")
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
            return VehicleCommandResult.Failed("当前车辆没有可用控制通道", "NO_SAME_VEHICLE_CHANNEL")
        }
        val tboxModule = tbox
        val resolvedIds = resolveServerTboxIds(repository, cloudRepository, aggregate.vehicle.accountId, vehicleId)
        if (resolvedIds.isFailure) {
            val reason = resolvedIds.exceptionOrNull()?.message ?: "TBOX 云端未同步，请重新扫码绑定"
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
                cloudRepository.sendCommand(serverVehicleId, serverModuleId, action.toTboxAction(), requestId)
            }
            val commandId = result.optString("id").takeIf { it.isNotBlank() }
            val final = commandId?.let { cloudRepository.awaitCommandAccepted(it) } ?: result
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
                    final.optString("message").ifBlank { "TBOX 命令未成功" },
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

    private fun VehicleAction.toBleCommand(): Pair<Int, ByteArray> = when (this) {
        VehicleAction.Lock -> 0x21 to byteArrayOf(0)
        VehicleAction.Unlock -> 0x21 to byteArrayOf(1)
        VehicleAction.PowerOn -> 0x24 to byteArrayOf(1)
        VehicleAction.PowerOff -> 0x23 to byteArrayOf(1)
        VehicleAction.OpenTailgate -> 0x22 to byteArrayOf(1)
        VehicleAction.RefreshLocation -> 0x14 to byteArrayOf(1)
    }

    private fun VehicleAction.toTboxAction(): String = when (this) {
        VehicleAction.Lock -> "lock"
        VehicleAction.Unlock -> "unlock"
        VehicleAction.PowerOn -> "powerOn"
        VehicleAction.PowerOff -> "powerOff"
        VehicleAction.OpenTailgate -> "openTrunk"
        VehicleAction.RefreshLocation -> "getLocation"
    }

    private fun VehicleAction.tailgateState(current: Boolean?): Boolean? = when (this) {
        VehicleAction.OpenTailgate -> true
        else -> current
    }

    private fun VehicleAction.tboxTailgateState(current: Boolean?): Boolean? = tailgateState(current)
}
