package com.gtapp.gtmap.vehicle.domain



enum class VehicleModuleType {
    BIKE_LOCK,
    TBOX,
    INSTRUMENT,
}

enum class BindingState {
    BOUND,
    PENDING,
    DETACHED,
    ERROR,
}

data class Vehicle(
    val id: String,
    val accountId: String,
    val displayCode: String,
    val displayName: String?,
    val profileKey: String?,
    val lastUsedAt: Long?,
    val serverVehicleId: String? = null,
    val syncState: String = "LOCAL_ONLY",
    val lastServerSyncAt: Long? = null,
)

data class VehicleModule(
    val id: String,
    val vehicleId: String,
    val type: VehicleModuleType,
    val hardwareKey: String,
    val displayName: String?,
    val modelCode: String?,
    val bindingState: BindingState = BindingState.BOUND,
    val serverModuleId: String? = null,
    val serverBindingState: String = "LOCAL_ONLY",
    val syncState: String = "LOCAL_ONLY",
)

/** Persisted endpoint hints for reconnecting a bound instrument. */
data class InstrumentConnectionHint(
    val deviceId: String,
    val wifiMac: String = "",
    val bleMac: String = "",
    val ip: String = "",
    val port: Int = 0,
    val lastSeenAt: Long = 0L,
)

data class TboxModuleSnapshot(
    val serverDeviceId: String,
    val moduleSn: String? = null,
    val imei: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationUpdatedAt: Long? = null,
    val hostProductCode: String? = null,
    val hostModelCode: String? = null,
    val hostVersionHigh: Int? = null,
    val hostVersionLow: Int? = null,
    val hostModuleVersion: Int? = null,
    val hostFirmware: String? = null,
    val hostIdentityUpdatedAt: Long? = null,
    val statusUpdatedAt: Long? = null,
    val statusSource: String? = null,
    val poweredOn: Boolean? = null,
    val doorsLocked: Boolean? = null,
    val tailgateOpen: Boolean? = null,
)

data class VehicleAggregate(
    val vehicle: Vehicle,
    val modules: List<VehicleModule>,
)

interface VehicleRepository {
    fun observeVehicles(accountId: String): kotlinx.coroutines.flow.Flow<List<Vehicle>>
    fun observeVehicle(vehicleId: String): kotlinx.coroutines.flow.Flow<VehicleAggregate?>
    suspend fun createVehicle(accountId: String): Vehicle
    /** Updates the optional user-facing name; a null name restores the A01-style code. */
    suspend fun renameVehicle(vehicleId: String, displayName: String?)
    suspend fun attachModule(vehicleId: String, module: VehicleModule)
    suspend fun detachModule(vehicleId: String, moduleId: String)
    suspend fun deleteVehicle(vehicleId: String)
    suspend fun selectVehicle(vehicleId: String)
    suspend fun selectVehicle(accountId: String, vehicleId: String)
    fun observeSelectedVehicle(accountId: String): kotlinx.coroutines.flow.Flow<String?>
    suspend fun instrumentConnectionHint(moduleId: String): InstrumentConnectionHint? = null
    suspend fun tboxServerDeviceId(moduleId: String): String? = null
    suspend fun tboxSnapshot(moduleId: String): TboxModuleSnapshot? = null
}

/** Rules shared by the local vehicle database and legacy migration. */
object VehicleIdentity {
    const val GUEST_ACCOUNT_ID = "guest"

    fun requireAccountId(accountId: String): String = accountId.trim().takeIf { it.isNotEmpty() }
        ?: throw IllegalArgumentException("accountId must not be blank")

    fun displayCodeForOrdinal(ordinal: Int): String {
        require(ordinal > 0) { "ordinal must be positive" }
        return "A${ordinal.toString().padStart(2, '0')}"
    }

    fun normalizeHardwareKey(value: String): String = value.trim().uppercase()
}

sealed interface AddDeviceContext {
    data object CreateVehicle : AddDeviceContext
    data class AttachToVehicle(val vehicleId: String) : AddDeviceContext
}
