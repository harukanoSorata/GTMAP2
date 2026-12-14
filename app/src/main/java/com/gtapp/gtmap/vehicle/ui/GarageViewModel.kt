/**
 * 车库 Compose ViewModel 与 UI 状态。
 *
 * 边界：车辆域数据/运行时；设备协议在 device 层。
 */
package com.gtapp.gtmap.vehicle.ui

import com.gtapp.gtmap.vehicle.domain.VehicleAggregate
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import com.gtapp.gtmap.vehicle.domain.VehicleRepository
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class GarageVehicleSummary(
    val id: String,
    val displayCode: String,
    val displayName: String?,
    val profileKey: String?,
    val moduleTypes: Set<VehicleModuleType>,
    val bikeLockAddress: String?,
    val bikeLockModuleId: String? = null,
    val tboxHardwareKey: String?,
    val tboxModuleId: String? = null,
    val tboxModelCode: String? = null,
    val instrumentDeviceId: String?,
    val instrumentModuleId: String? = null,
    val instrumentModelCode: String? = null,
    val lastUsedAt: Long? = null,
)

data class GarageUiState(
    val accountScope: String? = null,
    val vehicles: List<GarageVehicleSummary> = emptyList(),
    val selectedVehicleId: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

/** Reads vehicle aggregates and exposes a UI-safe, runtime-independent garage state. */
class GarageViewModel(private val repository: VehicleRepository) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, error ->
            if (error !is CancellationException) {
                com.gtapp.gtmap.core.GtLog.w(
                    "Garage",
                    "coroutine failed message=${error.message} ${error::class.simpleName}",
                )
            }
        }
    )
    private var accountJob: Job? = null
    private var loadWatchdogJob: Job? = null
    private val accountRef = AtomicReference<String?>(null)
    private val _state = MutableStateFlow(GarageUiState())
    val state: StateFlow<GarageUiState> = _state.asStateFlow()

    fun bind(accountScope: String) {
        if (accountRef.getAndSet(accountScope) == accountScope && accountJob?.isActive == true) return
        accountJob?.cancel()
        loadWatchdogJob?.cancel()
        _state.value = GarageUiState(accountScope = accountScope, loading = true)
        loadWatchdogJob = scope.launch {
            kotlinx.coroutines.delay(8_000L)
            if (accountRef.get() == accountScope && _state.value.loading) {
                _state.value = _state.value.copy(
                    loading = false,
                    error = "车辆数据加载超时，请下拉重试",
                )
                com.gtapp.gtmap.core.GtLog.w(
                    "Garage",
                    "loading watchdog fired account=$accountScope",
                )
            }
        }
        accountJob = scope.launch {
            repository.observeVehicles(accountScope)
                .flatMapLatest { vehicles ->
                    if (vehicles.isEmpty()) flowOf(emptyList())
                    else combine(vehicles.map { repository.observeVehicle(it.id) }) { values ->
                        values.filterNotNull()
                    }
                }
                .map { aggregates -> aggregates.map(::toSummary) }
                .combine(repository.observeSelectedVehicle(accountScope)) { vehicles, selectedId ->
                    GarageUiState(accountScope, vehicles, selectedId, loading = false)
                }
                .catch { error ->
                    _state.value = GarageUiState(
                        accountScope = accountScope,
                        loading = false,
                        error = error.message ?: "车辆数据读取失败",
                    )
                }
                .collect { _state.value = it }
        }
    }

    /**
     * Persists the selected vehicle. The Room row can be gone by the time this
     * runs (cloud sync / delete races), which used to throw
     * IllegalArgumentException out of a Compose LaunchedEffect and kill the
     * process. Selection is best-effort: a missing vehicle is ignored because
     * the garage state flow immediately exposes the new authoritative list.
     */
    suspend fun selectVehicle(vehicleId: String): Boolean {
        val accountScope = accountRef.get() ?: return false
        val selected = runCatching {
            repository.selectVehicle(accountScope, vehicleId)
        }.onFailure { error ->
            com.gtapp.gtmap.core.GtLog.w(
                "Garage",
                "select vehicle skipped id=$vehicleId account=$accountScope message=${error.message}",
            )
        }.isSuccess
        if (selected) {
            _state.value = _state.value.copy(selectedVehicleId = vehicleId)
        }
        return selected
    }

    fun close() {
        accountJob?.cancel()
        loadWatchdogJob?.cancel()
        scope.cancel()
    }

    private fun toSummary(aggregate: VehicleAggregate): GarageVehicleSummary {
        val lock = aggregate.modules.firstOrNull { it.type == VehicleModuleType.BIKE_LOCK }
        val tbox = aggregate.modules.firstOrNull { it.type == VehicleModuleType.TBOX }
        val instrument = aggregate.modules.firstOrNull { it.type == VehicleModuleType.INSTRUMENT }
        return GarageVehicleSummary(
            id = aggregate.vehicle.id,
            displayCode = aggregate.vehicle.displayCode,
            displayName = aggregate.vehicle.displayName,
            profileKey = aggregate.vehicle.profileKey,
            moduleTypes = aggregate.modules.mapTo(linkedSetOf()) { it.type },
            bikeLockAddress = lock?.hardwareKey?.substringAfter("BIKE_LOCK:")?.takeIf { it.isNotBlank() },
            bikeLockModuleId = lock?.id,
            tboxHardwareKey = tbox?.hardwareKey,
            tboxModuleId = tbox?.id,
            tboxModelCode = tbox?.modelCode,
            instrumentDeviceId = instrument?.hardwareKey?.substringAfter("INSTRUMENT:")?.takeIf { it.isNotBlank() },
            instrumentModuleId = instrument?.id,
            instrumentModelCode = instrument?.modelCode,
            lastUsedAt = aggregate.vehicle.lastUsedAt,
        )
    }
}
