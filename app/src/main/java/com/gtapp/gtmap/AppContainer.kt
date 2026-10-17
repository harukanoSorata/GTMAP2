package com.gtapp.gtmap

import android.content.Context
import com.gtapp.gtmap.device.bikelock.connection.BikeLockConnectionAdapter
import com.gtapp.gtmap.device.tbox.connection.TboxModuleRuntimeAdapter
import com.gtapp.gtmap.device.tbox.pairing.TboxPairingAdapter
import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import com.gtapp.gtmap.vehicle.data.VehicleBindingService
import com.gtapp.gtmap.vehicle.data.VehicleDatabaseProvider
import com.gtapp.gtmap.vehicle.data.VehicleSyncCoordinator
import com.gtapp.gtmap.vehicle.runtime.VehicleDeviceActivationCoordinator
import com.gtapp.gtmap.vehicle.runtime.VehicleRuntimeRouter
import com.gtapp.gtmap.vehicle.runtime.VehicleSessionScope
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlRuntimeBridge
import com.gtapp.gtmap.vehicle.ui.GarageViewModel

/**
 * Process-scoped object graph.
 *
 * The Compose root must not construct repositories/coordinators. It reads them
 * from this container, which is created once in [GtMapApplication].
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val vehicleRepository by lazy { VehicleDatabaseProvider.repository(appContext) }
    val cloudVehicleRepository by lazy { CloudVehicleRepository(appContext, vehicleRepository) }
    val vehicleSyncCoordinator by lazy { VehicleSyncCoordinator(vehicleRepository, cloudVehicleRepository) }
    val vehicleBindingService by lazy { VehicleBindingService(vehicleRepository, cloudVehicleRepository) }
    val garageViewModel by lazy { GarageViewModel(vehicleRepository) }
    val vehicleSession by lazy { VehicleSessionScope() }
    val tboxRuntimeAdapter by lazy { TboxModuleRuntimeAdapter(vehicleRepository, cloudVehicleRepository) }
    internal val bikeLockConnection by lazy { BikeLockConnectionAdapter(appContext) }
    internal val vehicleActivation by lazy {
        VehicleDeviceActivationCoordinator(
            context = appContext,
            repository = vehicleRepository,
            session = vehicleSession,
            bikeLock = bikeLockConnection,
        )
    }
    internal val tboxPairingAdapter by lazy { TboxPairingAdapter(appContext) }
    val vehicleRuntimeRouter by lazy {
        VehicleRuntimeRouter(
            vehicleRepository,
            cloudVehicleRepository,
            vehicleSession.runtimeState,
            bikeLockConnection,
            vehicleSession.bcmState,
        )
    }
    val bcmRuntimeBridge by lazy { BcmControlRuntimeBridge(vehicleSession.bcmState) }
}
