/*
 * UI/state root note:
 * This file owns Compose state and screen orchestration only. Business/device logic
 * lives in AppContainer, services and feature models. It is intentionally kept as a
 * single state host: mechanically splitting the state across composables would break
 * Compose state ownership. Do not extract further without introducing a real state holder.
 */
package com.gtapp.gtmap

import com.gtapp.gtmap.ui.component.FullScreenPanel
import com.gtapp.gtmap.ui.component.HtmlCard
import com.gtapp.gtmap.ui.component.LeadingBadge
import com.gtapp.gtmap.ui.component.SectionTitle
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors
import android.location.Location
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.garage.ui.nightSurfaceBorder
import com.gtapp.gtmap.garage.ui.nightSurfaceShadow
import androidx.compose.ui.window.Dialog
import com.gtapp.gtmap.ota.OtaUpdateStage
import com.gtapp.gtmap.ota.OtaUpdateUiState
import com.gtapp.gtmap.device.tbox.connection.internal.TboxStatus
import com.gtapp.gtmap.device.tbox.connection.internal.TboxUiState
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockStatus
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockUiState
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockVehicleCatalog
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockVehicleTemplate
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockSettingDefinition
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockControlDefinition
import com.gtapp.gtmap.garage.vehicle.bikelock.BikeLockBrandPageArgs
import com.gtapp.gtmap.garage.vehicle.bikelock.BikeLockBrandScreen
import com.gtapp.gtmap.garage.vehicle.VehicleNameDialog
import com.gtapp.gtmap.garage.navigation.FormalGarageRoute
import com.gtapp.gtmap.device.instrument.connection.internal.PairingStatus
import com.gtapp.gtmap.device.instrument.connection.internal.PairingUiState
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import com.gtapp.gtmap.screencast.ScreencastStats
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.TransportMode
import com.gtapp.gtmap.update.AppUpdateStage
import com.gtapp.gtmap.update.AppUpdateCoordinator
import com.gtapp.gtmap.update.AppUpdateUiState
import com.gtapp.gtmap.vehicle.data.LegacyVehicleMigration
import com.gtapp.gtmap.vehicle.data.VehicleBindingService
import com.gtapp.gtmap.vehicle.data.VehicleBindingOutcome
import com.gtapp.gtmap.vehicle.data.VehicleBindingException
import com.gtapp.gtmap.vehicle.data.VehicleSyncCoordinator
import com.gtapp.gtmap.vehicle.data.VehicleDatabaseProvider
import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import com.gtapp.gtmap.vehicle.cloud.CloudSyncState
import com.gtapp.gtmap.vehicle.domain.AddDeviceContext
import com.gtapp.gtmap.vehicle.runtime.AccountScopeResolver
import com.gtapp.gtmap.vehicle.runtime.VehicleSessionScope
import com.gtapp.gtmap.vehicle.runtime.VehicleDeviceActivationCoordinator
import com.gtapp.gtmap.device.tbox.connection.TboxModuleRuntimeAdapter
import com.gtapp.gtmap.device.bikelock.connection.BikeLockConnectionAdapter
import com.gtapp.gtmap.garage.navigation.FormalDeviceModules
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifier
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifierType
import com.gtapp.gtmap.device.tbox.pairing.TboxPairingAdapter
import com.gtapp.gtmap.vehicle.runtime.VehicleAction
import com.gtapp.gtmap.vehicle.runtime.VehicleCommandResult
import com.gtapp.gtmap.vehicle.runtime.VehicleRuntimeRouter
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmLockState
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmPowerState
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlRuntimeBridge
import com.gtapp.gtmap.vehicle.ui.GarageViewModel
import com.gtapp.gtmap.garage.GarageScreenReplica
import com.gtapp.gtmap.garage.GarageVehicleUi
import com.gtapp.gtmap.garage.navigation.SystemCapabilityInspector
import com.gtapp.gtmap.garage.garageDisplayName
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.gtapp.gtmap.vehicle.ui.GarageUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GtHtmlReplicaApp(args: GtHtmlReplicaArgs) {
    val darkMode = args.darkMode
    val onDarkModeChange = args.onDarkModeChange
    val mapContent = args.mapContent
    val showPhoneNavigationControl = args.showPhoneNavigationControl
    val previewImage = args.previewImage
    val rideNaviState = args.rideNaviState
    val statusText = args.statusText
    val routeOptions = args.routeOptions
    val selectedRouteId = args.selectedRouteId
    val searchKeyword = args.searchKeyword
    val onSearchKeywordChange = args.onSearchKeywordChange
    val searchResults = args.searchResults
    val searching = args.searching
    val searchError = args.searchError
    val searchPerformed = args.searchPerformed
    val selectedDestination = args.selectedDestination
    val onSelectResult = args.onSelectResult
    val onRequestNavigation = args.onRequestNavigation
    val onRequestInstrumentNavigation = args.onRequestInstrumentNavigation
    val homePlace = args.homePlace
    val companyPlaces = args.companyPlaces
    val frequentPlaces = args.frequentPlaces
    val onSaveHomePlace = args.onSaveHomePlace
    val onRemoveHomePlace = args.onRemoveHomePlace
    val onAddCompanyPlace = args.onAddCompanyPlace
    val onRemoveCompanyPlace = args.onRemoveCompanyPlace
    val onAddFrequentPlace = args.onAddFrequentPlace
    val onRemoveFrequentPlace = args.onRemoveFrequentPlace
    val onSearchSavedPlace = args.onSearchSavedPlace
    val onNavigateToSavedPlace = args.onNavigateToSavedPlace
    val onSelectRoute = args.onSelectRoute
    val onStartNavigation = args.onStartNavigation
    val onSimulateClick = args.onSimulateClick
    val onEndNavigation = args.onEndNavigation
    val navigationSessionAvailable = args.navigationSessionAvailable
    val onHidePhoneNavigationControl = args.onHidePhoneNavigationControl
    val onReenterPhoneNavigationControl = args.onReenterPhoneNavigationControl
    val isThreeDimensionalView = args.isThreeDimensionalView
    val zoomLevel = args.zoomLevel
    val onSetThreeDimensionalView = args.onSetThreeDimensionalView
    val onZoomChange = args.onZoomChange
    val lastLocation = args.lastLocation
    val hasLocationPermission = args.hasLocationPermission
    val showGpsInfo = args.showGpsInfo
    val onShowGpsInfoChange = args.onShowGpsInfoChange
    val pairingState = args.pairingState
    val instrumentPairingProgressVisible = args.instrumentPairingProgressVisible
    val bikeLockState = args.bikeLockState
    val onStartPairingClick = args.onStartPairingClick
    val onStartVehicleTboxPairing = args.onStartVehicleTboxPairing
    val onStartVehicleInstrumentPairing = args.onStartVehicleInstrumentPairing
    val onStartVehicleModulePairing = args.onStartVehicleModulePairing
    val permissionItems = args.permissionItems
    val onEnablePermission = args.onEnablePermission
    val onDisablePermission = args.onDisablePermission
    val otaUpdateState = args.otaUpdateState
    val onSelectOtaFile = args.onSelectOtaFile
    val onUploadOtaFile = args.onUploadOtaFile
    val advancedOptionsUnlocked = args.advancedOptionsUnlocked
    val onUnlockAdvancedOptions = args.onUnlockAdvancedOptions
    val streamModeSelected = args.streamModeSelected
    val remoteDisplayModeSelection = args.remoteDisplayModeSelection
    val remoteThemeMode = args.remoteThemeMode
    val remoteThemeEffectiveNight = args.remoteThemeEffectiveNight
    val onSelectRemoteThemeMode = args.onSelectRemoteThemeMode
    val onSelectStreamMode = args.onSelectStreamMode
    val onSelectDashboardMode = args.onSelectDashboardMode
    val onSelectSettingsMode = args.onSelectSettingsMode
    val onSelectOtaMode = args.onSelectOtaMode
    val castEnabled = args.castEnabled
    val sessionRunning = args.sessionRunning
    val sessionStats = args.sessionStats
    val castJpegQuality = args.castJpegQuality
    val onCastJpegQualityChange = args.onCastJpegQualityChange
    val castResolutionPercent = args.castResolutionPercent
    val onCastResolutionPercentChange = args.onCastResolutionPercentChange
    val castGrayscale = args.castGrayscale
    val onCastGrayscaleChange = args.onCastGrayscaleChange
    val castTransport = args.castTransport
    val onCastTransportChange = args.onCastTransportChange
    val castRoiEnabled = args.castRoiEnabled
    val onCastRoiEnabledChange = args.onCastRoiEnabledChange
    val castRoiBlockW = args.castRoiBlockW
    val castRoiBlockH = args.castRoiBlockH
    val onCastRoiBlockChange = args.onCastRoiBlockChange
    val castPosterizeStep = args.castPosterizeStep
    val onCastPosterizeStepChange = args.onCastPosterizeStepChange
    val castContrastPercent = args.castContrastPercent
    val onCastContrastPercentChange = args.onCastContrastPercentChange
    val castSaturationPercent = args.castSaturationPercent
    val onCastSaturationPercentChange = args.onCastSaturationPercentChange
    val castSharpenPercent = args.castSharpenPercent
    val onCastSharpenPercentChange = args.onCastSharpenPercentChange
    val appUpdateState = args.appUpdateState
    val onInstallAppUpdate = args.onInstallAppUpdate
    val appPromptState = args.appPromptState
    val onDismissAppPrompt = args.onDismissAppPrompt
    val onShowPrompt = args.onShowPrompt
    val onStartBikeLockScan = args.onStartBikeLockScan
    val onStartVehicleBikeLockPairing = args.onStartVehicleBikeLockPairing
    val onStartTboxScan = args.onStartTboxScan
    val onConnectSavedBikeLock = args.onConnectSavedBikeLock
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var selectedRoute by remember { mutableStateOf(FormalGarageRoute.Garage) }
    var searchPanelOpen by rememberSaveable { mutableStateOf(false) }
    var showUserProfile by rememberSaveable { mutableStateOf(false) }
    var localAccountState by remember { mutableStateOf(SettingsStore.getLocalAccountState(context)) }
    val appContainer = (context.applicationContext as GtMapApplication).container
    val vehicleRepository = appContainer.vehicleRepository
    val cloudVehicleRepository = appContainer.cloudVehicleRepository
    val vehicleSyncCoordinator = appContainer.vehicleSyncCoordinator
    val vehicleBindingService = appContainer.vehicleBindingService
    val garageViewModel = appContainer.garageViewModel
    val vehicleSession = appContainer.vehicleSession
    val tboxRuntimeAdapter = appContainer.tboxRuntimeAdapter
    val bikeLockConnection = appContainer.bikeLockConnection
    val vehicleActivation = appContainer.vehicleActivation
    val tboxPairingAdapter = appContainer.tboxPairingAdapter
    val vehicleRuntimeRouter = appContainer.vehicleRuntimeRouter
    val uiScope = rememberCoroutineScope()
    // Login is mandatory. Signing out clears this account's local garage; a later
    // login re-pulls the authoritative snapshot from the cloud.
    val isAuthenticated = localAccountState.loggedIn
    val accountScope = AccountScopeResolver.resolveGarageScope(localAccountState)
    val garageState by garageViewModel.state.collectAsStateWithLifecycle()
    val tboxState by FormalDeviceModules.tboxState.collectAsStateWithLifecycle()
    val bcmStates by vehicleSession.bcmState.states.collectAsStateWithLifecycle()
    val vehicleRuntimeStates by vehicleSession.runtimeState.state.collectAsStateWithLifecycle()
    val cloudSyncState by cloudVehicleRepository.state.collectAsStateWithLifecycle()
    val cloudSyncing = cloudSyncState is CloudSyncState.Syncing
    LaunchedEffect(cloudSyncState) {
        val notice = (cloudSyncState as? CloudSyncState.Ready)?.notice
        if (!notice.isNullOrBlank()) {
            onShowPrompt(
                AppPromptState(
                    title = "4G/GPS 模块 同步提醒",
                    message = notice,
                    tone = AppPromptTone.Warning,
                    confirmLabel = "知道了",
                )
            )
        }
    }
    val bcmRuntimeBridge = appContainer.bcmRuntimeBridge
    val selectedVehicleId = garageState.selectedVehicleId
    val selectedGarageVehicle = garageState.vehicles.firstOrNull { it.id == selectedVehicleId }
    val selectedBcmState = selectedVehicleId?.let { bcmStates[it] }
    val selectedTboxKey = selectedGarageVehicle?.tboxHardwareKey
    val selectedTboxDevice = selectedTboxKey?.let { key ->
        val normalizedKey = key.trim()
        when {
            normalizedKey.startsWith("TBOX_ID:", ignoreCase = true) -> {
                val id = normalizedKey.substringAfter(':').trim()
                tboxState.devices.firstOrNull { it.id.equals(id, ignoreCase = true) }
            }
            normalizedKey.startsWith("TBOX_SN:", ignoreCase = true) -> {
                val sn = normalizedKey.substringAfter(':').trim()
                tboxState.devices.firstOrNull { it.moduleSn.equals(sn, ignoreCase = true) }
            }
            normalizedKey.startsWith("TBOX_IMEI:", ignoreCase = true) -> {
                val imei = normalizedKey.substringAfter(':').trim()
                tboxState.devices.firstOrNull { it.imei == imei }
            }
            else -> tboxState.devices.firstOrNull { it.id.equals(normalizedKey, ignoreCase = true) }
        }
    }
    val selectedTboxId = selectedTboxDevice?.id
    var persistedTboxSnapshot by remember { mutableStateOf<com.gtapp.gtmap.vehicle.domain.TboxModuleSnapshot?>(null) }
    LaunchedEffect(accountScope, selectedGarageVehicle?.tboxModuleId) {
        persistedTboxSnapshot = selectedGarageVehicle?.tboxModuleId?.let { vehicleRepository.tboxSnapshot(it) }
    }
    val selectedInstrumentRuntime = selectedGarageVehicle?.instrumentModuleId?.let { moduleId ->
        vehicleRuntimeStates[selectedVehicleId]?.moduleStates?.get(moduleId)
    }
    // A persisted vehicle module is authoritative even while the legacy
    // account-wide device list is still loading or the TBOX is offline.
    val hasTboxForSelectedVehicle = selectedGarageVehicle?.tboxModuleId != null
    val hasInstrumentForSelectedVehicle = selectedGarageVehicle?.instrumentModuleId != null
    LaunchedEffect(accountScope, selectedVehicleId, hasTboxForSelectedVehicle) {
        val vehicleId = selectedVehicleId ?: return@LaunchedEffect
        if (!isAuthenticated || !hasTboxForSelectedVehicle) return@LaunchedEffect
        while (true) {
            runCatching { tboxRuntimeAdapter.pollHostStatus(accountScope, vehicleId) }
            delay(5_000L)
        }
    }
    var experiencePlanEnabled by rememberSaveable {
        mutableStateOf(SettingsStore.isExperiencePlanEnabled(context))
    }
    var addDeviceOpen by rememberSaveable { mutableStateOf(false) }
    var addDeviceContext by remember { mutableStateOf<AddDeviceContext>(AddDeviceContext.CreateVehicle) }
    var addDeviceBaseline by remember { mutableStateOf<AddDeviceBaseline?>(null) }
    var addDeviceObservedInstrumentWork by remember { mutableStateOf(false) }
    var handledAddDeviceTboxError by remember { mutableStateOf<String?>(null) }
    var pendingVehicleNaming by remember { mutableStateOf<VehicleBindingOutcome?>(null) }
    var activeSavedPlaceCategory by remember { mutableStateOf<SavedPlaceCategory?>(null) }
    var showPermissionManager by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(accountScope, isAuthenticated) {
        vehicleSession.switchAccount(accountScope)
        FormalDeviceModules.resetTboxForAccount()
        if (isAuthenticated && accountScope != com.gtapp.gtmap.vehicle.domain.VehicleIdentity.GUEST_ACCOUNT_ID) {
            // Vehicles created before login belong to this user once the user
            // signs in. Adopt them before changing the garage data source so
            // the cards never disappear during the account transition.
            vehicleRepository.adoptGuestVehicles(accountScope)
            LegacyVehicleMigration(context, vehicleRepository).migrate(accountScope)
        }
        garageViewModel.bind(accountScope)
        if (isAuthenticated && accountScope != com.gtapp.gtmap.vehicle.domain.VehicleIdentity.GUEST_ACCOUNT_ID) {
            // Restore Room first, then validate the persisted token. A failed
            // session check must never send an empty/expired token sync that
            // could replace a confirmed local snapshot.
            val session = GtAccountApi.validateSession(context)
            if (session.isSuccess) {
                // Cloud sync is best effort. A network or legacy-server
                // conflict must not hide confirmed local vehicles or block
                // new bindings.
                cloudVehicleRepository.sync(accountScope)
            } else {
                val error = session.exceptionOrNull()
                if (error is GtSessionException && error.code in setOf("AUTH_REQUIRED", "TOKEN_EXPIRED", "ACCOUNT_SCOPE_MISMATCH")) {
                    val expiredScope = accountScope
                    localAccountState = SettingsStore.logoutLocalAccount(context)
                    uiScope.launch { runCatching { vehicleRepository.clearAccount(expiredScope) } }
                    onShowPrompt(
                        AppPromptState(
                            title = "登录状态已失效",
                            message = error.message ?: "请重新登录后继续同步车辆。",
                            tone = AppPromptTone.Warning,
                            confirmLabel = "知道了",
                        )
                    )
                }
            }
        }
    }

    LaunchedEffect(accountScope, isAuthenticated) {
        if (isAuthenticated && accountScope != com.gtapp.gtmap.vehicle.domain.VehicleIdentity.GUEST_ACCOUNT_ID) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    cloudVehicleRepository.sync(accountScope)
                    delay(3_000L)
                }
            }
        }
    }
    val effectiveSelectedVehicle = selectedVehicleId
        ?.let { id -> garageState.vehicles.firstOrNull { it.id == id } }
        ?: garageState.vehicles.maxByOrNull { it.lastUsedAt ?: Long.MIN_VALUE }

    LaunchedEffect(accountScope, garageState.vehicles, selectedVehicleId) {
        val fallback = effectiveSelectedVehicle ?: return@LaunchedEffect
        if (selectedVehicleId != fallback.id) {
            garageViewModel.selectVehicle(fallback.id)
        }
    }

    LaunchedEffect(accountScope, effectiveSelectedVehicle?.id, garageState.loading) {
        if (!garageState.loading) {
            effectiveSelectedVehicle?.let { vehicleActivation.activate(accountScope, it.id) }
        }
    }
    LaunchedEffect(selectedVehicleId, bikeLockState.activeDevice, tboxState.devices, pairingState.rememberedDevices) {
        val vehicleId = selectedVehicleId ?: return@LaunchedEffect
        runCatching {
            bikeLockState.activeDevice?.let { device ->
                if (selectedGarageVehicle?.bikeLockAddress?.equals(device.address, ignoreCase = true) == true) {
                    vehicleBindingService.syncBikeLock(accountScope, vehicleId, device)
                }
            }
            tboxState.devices.firstOrNull { it.id.equals(selectedTboxId, ignoreCase = true) }?.let { device ->
                vehicleBindingService.syncTbox(accountScope, vehicleId, device)
            }
            selectedGarageVehicle?.instrumentDeviceId?.let { instrumentId ->
                pairingState.rememberedDevices.firstOrNull { it.deviceId.equals(instrumentId, ignoreCase = true) }?.let { device ->
                    vehicleBindingService.syncInstrument(accountScope, vehicleId, device)
                }
            }
        }
    }
    // VehicleDeviceActivationCoordinator owns selected-vehicle activation.
    var showAdvancedPanel by rememberSaveable { mutableStateOf(false) }
    var showStreamStatus by rememberSaveable { mutableStateOf(false) }
    var showLoginModal by rememberSaveable { mutableStateOf(!localAccountState.loggedIn) }
    LaunchedEffect(isAuthenticated) {
        if (!isAuthenticated) showLoginModal = true
    }
    var renameTargetVehicle by remember { mutableStateOf<GarageVehicleUi?>(null) }
    var handledWifiBandPromptKey by remember { mutableStateOf("") }
    var showAdvancedWarning by rememberSaveable { mutableStateOf(false) }
    var activeLegalDocument by rememberSaveable { mutableStateOf<LegalDocumentType?>(null) }
    var advancedWarningChecked by rememberSaveable { mutableStateOf(false) }
    var advancedCountdown by rememberSaveable { mutableIntStateOf(8) }
    var regionTapCount by rememberSaveable { mutableIntStateOf(0) }
    // 工厂调试模式只控制调试信息显隐，不参与设备配对业务流程。
    var factoryDebugModeEnabled by rememberSaveable { mutableStateOf(false) }
    var bikeLockCommunicationLogsEnabled by rememberSaveable {
        mutableStateOf(SettingsStore.isBikeLockCommunicationLogsEnabled(context))
    }
    var devSimEnabled by rememberSaveable { mutableStateOf(false) }
    var routeLoadingVisible by remember { mutableStateOf(false) }
    var routeLoadingStartAt by remember { mutableStateOf(0L) }
    val bikeLockPaired = bikeLockState.isReady &&
        selectedGarageVehicle?.bikeLockAddress?.equals(bikeLockState.activeDevice?.address, ignoreCase = true) == true
    val selectedBikeLockAddress = selectedGarageVehicle?.bikeLockAddress
    val selectedActiveBikeLock = bikeLockState.activeDevice?.takeIf {
        selectedBikeLockAddress?.equals(it.address, ignoreCase = true) == true
    }

    LaunchedEffect(isAuthenticated, garageState.vehicles, appPromptState) {
        delay(1_500L)
        while (true) {
            val hasBoundInstrument = garageState.vehicles.any {
                it.instrumentModuleId != null || it.instrumentDeviceId != null
            }
            val band = SystemCapabilityInspector.connectedWifiBand(context)
            val highBand = band == SystemCapabilityInspector.WifiBand.Band5G ||
                band == SystemCapabilityInspector.WifiBand.Band6G
            val promptKey = "${isAuthenticated}|${hasBoundInstrument}|${band.name}"
            if (isAuthenticated && hasBoundInstrument && highBand) {
                if (promptKey != handledWifiBandPromptKey && appPromptState == null) {
                    handledWifiBandPromptKey = promptKey
                    onShowPrompt(
                        AppPromptState(
                            title = "请断开 WIFI",
                            message = "请断开 WIFI，否则仪表无法连接工作",
                            tone = AppPromptTone.Warning,
                            confirmLabel = "知道了",
                        )
                    )
                }
            } else {
                handledWifiBandPromptKey = ""
            }
            delay(2_000L)
        }
    }
    // Feed only explicit product replies into the shared BCM state machine.
    // Null/unsupported replies intentionally leave its safe defaults intact.
    LaunchedEffect(
        selectedVehicleId,
        bikeLockState.poweredOn,
        bikeLockState.doorsLocked,
        selectedTboxDevice?.online,
        tboxState.poweredOn,
        tboxState.doorsLocked,
    ) {
        val vehicleId = selectedVehicleId ?: return@LaunchedEffect
        when {
            selectedActiveBikeLock != null &&
                (bikeLockState.poweredOn != null || bikeLockState.doorsLocked != null) -> {
                bcmRuntimeBridge.acceptBleStatus(
                    vehicleId = vehicleId,
                    locked = bikeLockState.doorsLocked,
                    poweredOn = bikeLockState.poweredOn,
                )
            }
            selectedTboxDevice?.online == true &&
                (tboxState.poweredOn != null || tboxState.doorsLocked != null) -> {
                bcmRuntimeBridge.acceptTboxStatus(
                    vehicleId = vehicleId,
                    locked = tboxState.doorsLocked,
                    poweredOn = tboxState.poweredOn,
                )
            }
        }
    }
    // Keep the last confirmed identity visible while the GATT session is
    // disconnected. Runtime connection state must not replace static model
    // data with the unsupported page.
    val selectedSavedBikeLock = selectedBikeLockAddress?.let { address ->
        bikeLockState.savedDevices.firstOrNull { it.address.equals(address, ignoreCase = true) }
    }
    val selectedBikeLockIdentity = selectedActiveBikeLock
        ?.takeIf { !it.vehicleModelCode.isNullOrBlank() || !it.vehicleBrand.isNullOrBlank() }
        ?: selectedSavedBikeLock
    val hasSavedBikeLock = selectedBikeLockAddress != null &&
        bikeLockState.savedDevices.any { it.address.equals(selectedBikeLockAddress, ignoreCase = true) }
    val hasTbox = tboxState.devices.isNotEmpty()
    val isDw01CarControl = selectedRoute == FormalGarageRoute.Vehicle &&
        (selectedGarageVehicle?.profileKey.equals("DW01A", ignoreCase = true) ||
            selectedGarageVehicle?.profileKey.equals("DW01", ignoreCase = true) ||
        selectedBikeLockIdentity?.vehicleModelCode.equals("DW01", ignoreCase = true))
    val activeBikeLockTemplate = remember(
        selectedBikeLockIdentity?.vehicleBrand,
        selectedBikeLockIdentity?.vehicleVersion,
        selectedBikeLockIdentity?.vehicleHostsUpVersion
    ) {
        BikeLockVehicleCatalog.resolve(
            selectedBikeLockIdentity?.vehicleBrand,
            selectedBikeLockIdentity?.vehicleVersion,
            selectedBikeLockIdentity?.vehicleHostsUpVersion
        )
    }
    val bikeLockConnectionLabel = when (bikeLockState.status) {
        BikeLockStatus.Ready -> "蓝牙已连接"
        BikeLockStatus.Connecting,
        BikeLockStatus.Discovering,
        BikeLockStatus.Authenticating -> "蓝牙连接中"
        BikeLockStatus.Disconnected,
        BikeLockStatus.Failed -> "蓝牙已断开"
        else -> null
    }
    val effectiveBikeLockConnectionLabel = if (bikeLockState.isReconnecting) {
        "已断开，重连中"
    } else {
        bikeLockConnectionLabel
    }
    val selectedBluetoothConnected = selectedBikeLockAddress != null &&
        selectedActiveBikeLock != null &&
        bikeLockState.status == BikeLockStatus.Ready
    val selectedBluetoothConnecting = selectedBikeLockAddress != null &&
        selectedActiveBikeLock != null &&
        (bikeLockState.isReconnecting ||
            bikeLockState.status == BikeLockStatus.Connecting ||
            bikeLockState.status == BikeLockStatus.Discovering ||
            bikeLockState.status == BikeLockStatus.Authenticating)
    val selectedInstrumentConnected = selectedGarageVehicle?.instrumentModuleId != null &&
        selectedInstrumentRuntime?.online == true &&
        pairingState.status == PairingStatus.DeviceReady &&
        (selectedGarageVehicle?.instrumentDeviceId.isNullOrBlank() ||
            selectedGarageVehicle?.instrumentDeviceId.equals(pairingState.deviceId, ignoreCase = true))
    val selectedInstrumentConnecting = selectedGarageVehicle?.instrumentModuleId != null &&
        pairingState.status in setOf(
            PairingStatus.StartingHotspot,
            PairingStatus.ConnectingBluetooth,
            PairingStatus.DiscoveringBluetoothService,
            PairingStatus.ProvisioningDevice,
            PairingStatus.BluetoothHandover,
            PairingStatus.WaitingForDevice,
            PairingStatus.LinkUnstable,
            PairingStatus.AutoReconnecting,
        )
    val navigationEnabled = selectedInstrumentConnected
    var instrumentSearchKeyword by rememberSaveable(selectedVehicleId) { mutableStateOf("") }
    var instrumentSearchResults by remember(selectedVehicleId) { mutableStateOf(emptyList<SearchResultItem>()) }
    var instrumentSearchError by remember(selectedVehicleId) { mutableStateOf<String?>(null) }
    var instrumentSearching by remember(selectedVehicleId) { mutableStateOf(false) }
    var instrumentSearchPerformed by remember(selectedVehicleId) { mutableStateOf(false) }
    var selectedInstrumentDestination by remember(selectedVehicleId) { mutableStateOf<SearchResultItem?>(null) }
    var suppressNextInstrumentSearch by remember(selectedVehicleId) { mutableStateOf(false) }
    var instrumentSearchRequestId by remember(selectedVehicleId) { mutableIntStateOf(0) }
    var instrumentNavigationControlOpen by rememberSaveable(selectedVehicleId) { mutableStateOf(false) }
    var instrumentRoutePlanning by rememberSaveable(selectedVehicleId) { mutableStateOf(false) }
    var instrumentRoutePlanned by rememberSaveable(selectedVehicleId) { mutableStateOf(false) }

    LaunchedEffect(instrumentSearchKeyword, selectedVehicleId) {
        val keyword = instrumentSearchKeyword.trim()
        if (keyword.isEmpty()) {
            instrumentSearchRequestId += 1
            instrumentSearchResults = emptyList()
            instrumentSearchError = null
            instrumentSearching = false
            instrumentSearchPerformed = false
            selectedInstrumentDestination = null
            return@LaunchedEffect
        }
        if (suppressNextInstrumentSearch) {
            instrumentSearchRequestId += 1
            suppressNextInstrumentSearch = false
            instrumentSearchResults = emptyList()
            instrumentSearchError = null
            instrumentSearching = false
            instrumentSearchPerformed = false
            return@LaunchedEffect
        }
        delay(300)
        val requestId = ++instrumentSearchRequestId
        instrumentSearchPerformed = true
        instrumentSearching = true
        instrumentSearchResults = emptyList()
        instrumentSearchError = null
        onSearchSavedPlace(
            keyword,
            { results ->
                if (requestId == instrumentSearchRequestId) {
                    instrumentSearching = false
                    instrumentSearchResults = results
                }
            },
            { error ->
                if (requestId == instrumentSearchRequestId) {
                    instrumentSearching = false
                    instrumentSearchResults = emptyList()
                    instrumentSearchError = error
                }
            }
        )
    }

    LaunchedEffect(selectedRoute) {
        if (selectedRoute != FormalGarageRoute.Vehicle) {
            instrumentSearchKeyword = ""
            instrumentSearchResults = emptyList()
            instrumentSearchError = null
            instrumentSearching = false
            instrumentSearchPerformed = false
            selectedInstrumentDestination = null
            instrumentNavigationControlOpen = false
            instrumentRoutePlanning = false
            instrumentRoutePlanned = false
        }
    }

    // The instrument card opens the controller only after AMap confirms that a
    // route exists. A request may wait for a usable GPS location first.
    LaunchedEffect(
        instrumentRoutePlanning,
        rideNaviState.routeStatus,
        rideNaviState.routeReady,
        rideNaviState.destination
    ) {
        if (!instrumentRoutePlanning) return@LaunchedEffect
        when {
            rideNaviState.routeReady &&
                rideNaviState.routeStatus in setOf(RideNaviRouteStatus.Ready, RideNaviRouteStatus.Navigating) -> {
                instrumentRoutePlanning = false
                instrumentRoutePlanned = true
                instrumentNavigationControlOpen = true
            }
            rideNaviState.routeStatus == RideNaviRouteStatus.Failed || rideNaviState.destination == null -> {
                instrumentRoutePlanning = false
                instrumentRoutePlanned = false
            }
        }
    }

    // A route can also end from the navigation SDK itself (arrival or an
    // external navigation view). Return the card to its searchable state.
    LaunchedEffect(instrumentRoutePlanned, rideNaviState.destination) {
        if (instrumentRoutePlanned && rideNaviState.destination == null) {
            instrumentRoutePlanned = false
            instrumentNavigationControlOpen = false
            instrumentSearchKeyword = ""
        }
    }

    val hasLocalBackTarget =
        appPromptState != null ||
            showAdvancedWarning ||
            showLoginModal ||
            showStreamStatus ||
            showAdvancedPanel ||
            showPermissionManager ||
            activeLegalDocument != null ||
            activeSavedPlaceCategory != null ||
            showUserProfile ||
            showPhoneNavigationControl ||
            instrumentNavigationControlOpen ||
            searchPanelOpen ||
            addDeviceOpen ||
            selectedRoute != FormalGarageRoute.Garage

    BackHandler(enabled = hasLocalBackTarget) {
        // 手机系统返回键按当前可见层级逐级收起，保持和左上角返回按钮一致的页面语义。
        when {
            appPromptState != null -> onDismissAppPrompt()
            showAdvancedWarning -> showAdvancedWarning = false
            showLoginModal -> if (isAuthenticated) showLoginModal = false
            showStreamStatus -> showStreamStatus = false
            showAdvancedPanel -> showAdvancedPanel = false
            showPermissionManager -> showPermissionManager = false
            activeLegalDocument != null -> activeLegalDocument = null
            activeSavedPlaceCategory != null -> activeSavedPlaceCategory = null
            showUserProfile -> showUserProfile = false
            instrumentRoutePlanning -> {
                onEndNavigation()
                instrumentRoutePlanning = false
                instrumentRoutePlanned = false
                instrumentSearchKeyword = ""
            }
            instrumentNavigationControlOpen -> {
                instrumentNavigationControlOpen = false
                onHidePhoneNavigationControl()
            }
            showPhoneNavigationControl -> onHidePhoneNavigationControl()
            searchPanelOpen -> {
                searchPanelOpen = false
                onSearchKeywordChange("")
            }
            addDeviceOpen -> {
                addDeviceOpen = false
                addDeviceBaseline = null
                addDeviceObservedInstrumentWork = false
            }
            selectedRoute != FormalGarageRoute.Garage -> selectedRoute = FormalGarageRoute.Garage
        }
    }

    val liveStats by rememberUpdatedState(sessionStats)
    val liveRunning by rememberUpdatedState(sessionRunning)
    val streamHistory = remember {
        mutableStateListOf<StreamPoint>().apply {
            repeat(40) { add(StreamPoint()) }
        }
    }

    LaunchedEffect(showPhoneNavigationControl) {
        if (showPhoneNavigationControl) {
            searchPanelOpen = false
            activeSavedPlaceCategory = null
            val elapsed = System.currentTimeMillis() - routeLoadingStartAt
            val remaining = (1200L - elapsed).coerceAtLeast(0L)
            delay(remaining)
            routeLoadingVisible = false
        }
    }

    LaunchedEffect(rideNaviState.routeStatus, rideNaviState.destination) {
        if (rideNaviState.destination == null ||
            rideNaviState.routeStatus == RideNaviRouteStatus.Ready ||
            rideNaviState.routeStatus == RideNaviRouteStatus.Navigating ||
            rideNaviState.routeStatus == RideNaviRouteStatus.Failed
        ) {
            routeLoadingVisible = false
        }
    }

    LaunchedEffect(hasSavedBikeLock, hasTboxForSelectedVehicle, hasInstrumentForSelectedVehicle, selectedRoute) {
        if (!hasSavedBikeLock && !hasTboxForSelectedVehicle && !hasInstrumentForSelectedVehicle && selectedRoute == FormalGarageRoute.Vehicle) {
            selectedRoute = FormalGarageRoute.Garage
        }
    }

    LaunchedEffect(
        addDeviceOpen,
        pairingState.rememberedDevices,
        pairingState.status,
        bikeLockState.savedDevices,
        tboxState.devices
    ) {
        val baseline = addDeviceBaseline ?: return@LaunchedEffect
        if (!addDeviceOpen) return@LaunchedEffect
        if (!isAuthenticated) return@LaunchedEffect
        if (pairingState.status != PairingStatus.DeviceReady) {
            addDeviceObservedInstrumentWork = true
        }
        val addedInstrument = pairingState.rememberedDevices.any { it.deviceId !in baseline.instrumentIds }
        val addedBikeLock = bikeLockState.savedDevices.any { it.address !in baseline.bikeLockAddresses }
        val instrumentBecameReady =
            (!baseline.instrumentReady || addDeviceObservedInstrumentWork) &&
                pairingState.status == PairingStatus.DeviceReady
        if (addedInstrument || addedBikeLock || instrumentBecameReady) {
            val bindingContext = addDeviceContext
            var createdVehicle: VehicleBindingOutcome? = null
            try {
                if (addedBikeLock) {
                    bikeLockState.savedDevices
                        .filter { it.address !in baseline.bikeLockAddresses }
                        .forEach {
                            val outcome = vehicleBindingService.bindBikeLock(
                                accountScope,
                                bindingContext,
                                it,
                                publishToCloud = isAuthenticated,
                            )
                            if (outcome.createdVehicle && createdVehicle == null) createdVehicle = outcome
                        }
                }
                if (addedInstrument || instrumentBecameReady) {
                    val newInstruments = pairingState.rememberedDevices
                        .filter { it.deviceId !in baseline.instrumentIds }
                    val activeInstrument = if (
                        instrumentBecameReady &&
                        pairingState.deviceId.isNotBlank() &&
                        pairingState.discoveredIp != null
                    ) {
                        RememberedInstrumentDevice(
                            deviceId = pairingState.deviceId,
                            wifiMac = pairingState.wifiMac,
                            bleMac = pairingState.bleMac,
                            ip = pairingState.discoveredIp!!,
                            port = pairingState.discoveredPort,
                            lastSeenAtMillis = pairingState.lastSeenAtMillis,
                        )
                    } else null
                    (newInstruments + listOfNotNull(activeInstrument))
                        .distinctBy { it.deviceId.trim().uppercase() }
                        .forEach {
                            val outcome = vehicleBindingService.bindInstrument(
                                accountScope,
                                bindingContext,
                                it,
                                publishToCloud = isAuthenticated,
                            )
                            if (outcome.createdVehicle && createdVehicle == null) createdVehicle = outcome
                        }
                }
            } catch (error: Exception) {
                onShowPrompt(
                    AppPromptState(
                        title = "设备绑定失败",
                        message = error.message ?: "设备未能挂载到当前车辆。",
                        tone = AppPromptTone.Warning,
                        confirmLabel = "知道了",
                    )
                )
                return@LaunchedEffect
            }
            addDeviceBaseline = null
            addDeviceObservedInstrumentWork = false
            addDeviceOpen = false
            pendingVehicleNaming = createdVehicle
        }
    }

    LaunchedEffect(addDeviceOpen, tboxState.error) {
        val error = tboxState.error?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (addDeviceOpen && error != handledAddDeviceTboxError) {
            handledAddDeviceTboxError = error
            onShowPrompt(
                AppPromptState(
                    title = "4G/GPS 模块 绑定失败",
                    message = error,
                    tone = AppPromptTone.Warning,
                    confirmLabel = "知道了"
                )
            )
        }
    }

    LaunchedEffect(regionTapCount) {
        if (regionTapCount <= 0) {
            return@LaunchedEffect
        }
        delay(1000L)
        regionTapCount = 0
    }

    LaunchedEffect(showAdvancedWarning) {
        if (!showAdvancedWarning) {
            return@LaunchedEffect
        }
        advancedCountdown = 8
        while (showAdvancedWarning && advancedCountdown > 0) {
            delay(1000L)
            advancedCountdown -= 1
        }
    }

    LaunchedEffect(showStreamStatus) {
        if (!showStreamStatus) {
            return@LaunchedEffect
        }
        while (true) {
            delay(500L)
            if (streamHistory.isNotEmpty()) {
                streamHistory.removeAt(0)
            }
            streamHistory += buildStreamPoint(
                running = liveRunning,
                stats = liveStats
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight)
    ) {
        AnimatedContent(
            targetState = selectedRoute,
            transitionSpec = {
                (fadeIn(animationSpec = tween(180)) +
                    slideInHorizontally(animationSpec = tween(260)) { it / 10 }) togetherWith
                    (fadeOut(animationSpec = tween(120)) +
                        slideOutHorizontally(animationSpec = tween(220)) { -it / 12 })
            },
            label = "formal-garage-route",
        ) { route ->
            when (route) {
            FormalGarageRoute.Garage -> {
                val garageVehicles = buildGarageVehicles(garageState, selectedActiveBikeLock, bikeLockState, tboxState)
                GarageScreenReplica(
                    darkMode = darkMode,
                    addDeviceOpen = addDeviceOpen,
                    addDeviceContext = addDeviceContext,
                    accountTitle = settingsAccountTitle(localAccountState),
                    accountSubtitle = garageAccountSubtitle(localAccountState),
                    vehicles = garageVehicles,
                    onOpenUserProfile = {
                        if (isAuthenticated) showUserProfile = true else showLoginModal = true
                    },
                    onOpenPermissionManager = { showPermissionManager = true },
                    onOpenSupport = {
                        onShowPrompt(
                            AppPromptState(
                                title = "技术支援",
                                message = "请通过项目维护渠道联系在线工程师或开发人员。",
                                confirmLabel = "知道了"
                            )
                        )
                    },
                    onOpenVehicle = { vehicle ->
                        uiScope.launch {
                            garageViewModel.selectVehicle(vehicle.id)
                            vehicleSession.selectVehicle(vehicle.id)
                            vehicleActivation.activate(accountScope, vehicle.id)
                        }
                        if (vehicle.bikeLockAddress != null ||
                            vehicle.moduleTypes.contains(com.gtapp.gtmap.vehicle.domain.VehicleModuleType.TBOX) ||
                            vehicle.moduleTypes.contains(com.gtapp.gtmap.vehicle.domain.VehicleModuleType.INSTRUMENT)
                        ) {
                            // TBOX-only and instrument-only containers expose the same vehicle shell.
                            // Each module contributes only its own cards and actions.
                            selectedRoute = FormalGarageRoute.Vehicle
                        } else {
                            addDeviceContext = AddDeviceContext.AttachToVehicle(vehicle.id)
                            addDeviceOpen = true
                        }
                    },
                    onRenameVehicle = { vehicle ->
                        if (!isAuthenticated) {
                            onShowPrompt(
                                AppPromptState(
                                    title = "请先登录",
                                    message = "登录账号后才能修改车辆名称。",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "知道了",
                                )
                            )
                            showLoginModal = true
                        } else {
                            renameTargetVehicle = vehicle
                        }
                    },
                    onDeleteVehicle = { vehicle ->
                        if (!isAuthenticated) {
                            onShowPrompt(
                                AppPromptState(
                                    title = "请先登录",
                                    message = "登录账号后才能删除车辆。",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "知道了",
                                )
                            )
                            showLoginModal = true
                        } else {
                            onShowPrompt(
                                AppPromptState(
                                    title = "彻底删除车辆",
                                    message = "删除后该车辆容器及云端绑定关系将不可恢复，确定继续吗？",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "彻底删除",
                                    dismissLabel = "取消",
                                    onConfirm = {
                                        // Leave the vehicle route before async deletion so no
                                        // screen can observe a half-deleted selected vehicle.
                                        vehicleSession.runtimeState.clearVehicle(vehicle.id)
                                        vehicleSession.invalidateTasks()
                                        selectedRoute = FormalGarageRoute.Garage
                                        uiScope.launch {
                                            runCatching {
                                                vehicleSyncCoordinator.deleteVehicle(accountScope, vehicle.id)
                                            }.onFailure { error ->
                                                onShowPrompt(
                                                    AppPromptState(
                                                        title = "删除失败",
                                                        message = error.message ?: "请稍后重试。",
                                                        tone = AppPromptTone.Warning,
                                                        confirmLabel = "知道了",
                                                    )
                                                )
                                            }
                                        }
                                    },
                                )
                            )
                        }
                    },
                    onOpenAddDevice = {
                        if (!isAuthenticated) {
                            onShowPrompt(
                                AppPromptState(
                                    title = "请先登录",
                                    message = "登录账号后才能添加车辆并同步到云端。",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "知道了",
                                )
                            )
                            showLoginModal = true
                        } else {
                            addDeviceContext = AddDeviceContext.CreateVehicle
                            addDeviceBaseline = AddDeviceBaseline(
                                instrumentIds = pairingState.rememberedDevices.mapTo(mutableSetOf()) { it.deviceId },
                                bikeLockAddresses = bikeLockState.savedDevices.mapTo(mutableSetOf()) { it.address },
                                tboxIds = tboxState.devices.mapTo(mutableSetOf()) { it.id },
                                instrumentReady = pairingState.status == PairingStatus.DeviceReady
                            )
                            handledAddDeviceTboxError = tboxState.error
                            addDeviceObservedInstrumentWork = false
                            addDeviceOpen = true
                        }
                    },
                    onCloseAddDevice = {
                        addDeviceOpen = false
                        addDeviceBaseline = null
                        addDeviceObservedInstrumentWork = false
                    },
                    onScanDeviceCode = {
                        handledAddDeviceTboxError = null
                        val bindingContext = addDeviceContext
                        onStartVehicleModulePairing(
                            { imei ->
                                uiScope.launch {                                    onShowPrompt(
                                        AppPromptState(
                                            title = "正在绑定 4G/GPS 模块",
                                            message = "正在同步车辆和设备，请稍候…",
                                            tone = AppPromptTone.Info,
                                        )
                                    )
                                    runCatching {
                                        val normalizedImei = imei.trim()
                                        val device = tboxState.devices.firstOrNull {
                                            it.imei.equals(normalizedImei, ignoreCase = true) ||
                                                it.id.equals(normalizedImei, ignoreCase = true)
                                        } ?: error("服务器未返回 4G/GPS 模块 设备")
                                        vehicleBindingService.bindTbox(
                                            accountScope = accountScope,
                                            context = bindingContext,
                                            device = device,
                                            publishToCloud = true,
                                        )
                                    }.onSuccess { outcome ->
                                        addDeviceOpen = false
                                        addDeviceBaseline = null
                                        addDeviceObservedInstrumentWork = false
                                        onDismissAppPrompt()
                                        if (outcome.createdVehicle) pendingVehicleNaming = outcome
                                        onDismissAppPrompt()
                                    }.onFailure { error ->
                                        onShowPrompt(
                                            AppPromptState(
                                                title = "无法绑定 4G/GPS 模块",
                                                message = error.message ?: "4G/GPS 模块 未能写入当前车库。",
                                                tone = AppPromptTone.Warning,
                                                confirmLabel = "知道了",
                                            )
                                        )
                                    }
                                }
                            },
                            { payload ->
                                uiScope.launch {
                                    runCatching {
                                        val device = FormalDeviceModules.currentInstrumentDevice(payload.deviceId)
                                            ?: error("仪表已配对但未取得有效局域网地址")
                                        vehicleBindingService.bindInstrument(
                                            accountScope = accountScope,
                                            context = bindingContext,
                                            device = device,
                                            publishToCloud = isAuthenticated,
                                        )
                                    }.onSuccess { outcome ->
                                        addDeviceOpen = false
                                        addDeviceBaseline = null
                                        addDeviceObservedInstrumentWork = false
                                        if (outcome.createdVehicle) pendingVehicleNaming = outcome
                                    }.onFailure { error ->
                                        onShowPrompt(
                                            AppPromptState(
                                                title = "无法添加投屏仪表",
                                                message = error.message ?: "投屏仪表未能写入当前车库。",
                                                tone = AppPromptTone.Warning,
                                                confirmLabel = "知道了",
                                            )
                                        )
                                    }
                                }
                            },
                        )
                    },
                    onSearchBluetooth = onStartBikeLockScan,
                    isRefreshing = cloudSyncing,
                    onRefresh = {
                        if (isAuthenticated && accountScope != com.gtapp.gtmap.vehicle.domain.VehicleIdentity.GUEST_ACCOUNT_ID) {
                            uiScope.launch { cloudVehicleRepository.sync(accountScope) }
                        }
                    },
                    remoteThemeMode = remoteThemeMode,
                    remoteThemeEffectiveNight = remoteThemeEffectiveNight,
                    onSelectRemoteThemeMode = onSelectRemoteThemeMode
                )
            }

            FormalGarageRoute.Vehicle -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    BikeLockBrandScreen(
                        args = BikeLockBrandPageArgs(
                    darkMode = darkMode,
                        vehicleName = selectedGarageVehicle?.displayName
                        ?: selectedGarageVehicle?.displayCode
                        ?: "车辆",
                        vehicleModelCode = selectedBikeLockIdentity?.vehicleModelCode
                            ?: selectedTboxDevice?.hostModelCode
                            ?: persistedTboxSnapshot?.hostModelCode
                            ?: selectedGarageVehicle?.profileKey?.modelCodeFromProfile(),
                        vehicleBrand = selectedBikeLockIdentity?.vehicleBrand
                            ?: selectedTboxDevice?.hostModelCode?.brandFromProfile()
                            ?: selectedGarageVehicle?.profileKey?.brandFromProfile(),
                        vehicleVersion = selectedBikeLockIdentity?.vehicleVersion,
                        hostsUpVersion = selectedBikeLockIdentity?.vehicleHostsUpVersion,
                        connectionStatus = effectiveBikeLockConnectionLabel,
                        hasBikeLockModule = selectedGarageVehicle?.bikeLockModuleId != null,
                        bluetoothConnected = selectedBluetoothConnected,
                        bluetoothConnecting = selectedBluetoothConnecting,
                        tboxOnline = selectedTboxDevice?.online == true,
                        instrumentConnected = selectedInstrumentConnected,
                        instrumentConnecting = selectedInstrumentConnecting,
                        currentLocation = lastLocation,
                        hasLocationPermission = hasLocationPermission,
                    identityRefreshing = bikeLockState.isRefreshingIdentity,
                    poweredOn = selectedBcmState?.let { it.powerState == BcmPowerState.POWERED_ON } ?: false,
                    doorsLocked = selectedBcmState?.let { it.lockState == BcmLockState.LOCKED } ?: true,
                    tailgateOpen = if (selectedTboxDevice != null) tboxState.tailgateOpen else bikeLockState.tailgateOpen,
                    vehicleStateRefreshing = bikeLockState.isRefreshingVehicleState,
                    communicationLogs = (
                        bikeLockState.communicationLogs +
                            if (selectedTboxDevice != null) tboxState.communicationLogs else emptyList()
                        ).takeLast(40),
                    showCommunicationLogs = advancedOptionsUnlocked && bikeLockCommunicationLogsEnabled,
                    tailgateCooldownRemaining = bikeLockState.tailgateCooldownRemaining,
                    imageAsset = activeBikeLockTemplate.imageAsset,
                    tboxLatitude = selectedTboxDevice?.latitude ?: persistedTboxSnapshot?.latitude,
                    tboxLongitude = selectedTboxDevice?.longitude ?: persistedTboxSnapshot?.longitude,
                    tboxLocationRefreshing = tboxState.isLocationRefreshing,
                    tboxLocationUpdatedAt = selectedTboxDevice?.locationUpdatedAt
                        ?: tboxState.statusUpdatedAt,
                    hasTboxModule = selectedGarageVehicle?.tboxModuleId != null,
                    tboxSerial = (selectedTboxDevice?.moduleSn ?: persistedTboxSnapshot?.moduleSn)?.takeIf { it.isNotBlank() },
                    tboxHostProductCode = selectedTboxDevice?.hostProductCode ?: persistedTboxSnapshot?.hostProductCode,
                    tboxHostModelCode = selectedTboxDevice?.hostModelCode ?: persistedTboxSnapshot?.hostModelCode,
                    tboxHostVersion = listOfNotNull(
                        selectedTboxDevice?.hostVersionHigh ?: persistedTboxSnapshot?.hostVersionHigh,
                        selectedTboxDevice?.hostVersionLow ?: persistedTboxSnapshot?.hostVersionLow,
                        selectedTboxDevice?.hostModuleVersion ?: persistedTboxSnapshot?.hostModuleVersion,
                    ).joinToString(".").takeIf { it.isNotBlank() },
                    isTbox = selectedBikeLockIdentity == null && selectedGarageVehicle?.tboxModuleId != null,
                    onRefreshTboxLocation = {
                        uiScope.launch {
                            selectedVehicleId?.let { tboxRuntimeAdapter.refreshLocation(accountScope, it) }
                        }
                    },
                    onQueryTboxIdentity = {
                        selectedVehicleId?.let { vehicleId ->
                            uiScope.launch {
                                tboxRuntimeAdapter.queryIdentity(accountScope, vehicleId)
                                    .onSuccess { summary ->
                                        onShowPrompt(AppPromptState(title = "4G/GPS 模块 设备信息", message = summary, tone = AppPromptTone.Info, confirmLabel = "知道了"))
                                    }
                                    .onFailure { error ->
                                        onShowPrompt(AppPromptState(title = "查询失败", message = error.message ?: "查询设备信息失败", tone = AppPromptTone.Warning, confirmLabel = "知道了"))
                                    }
                            }
                        }
                    },
                    onQueryTboxStatus = {
                        selectedVehicleId?.let { vehicleId ->
                            uiScope.launch {
                                tboxRuntimeAdapter.queryHostStatus(accountScope, vehicleId)
                                    .onSuccess { summary ->
                                        onShowPrompt(AppPromptState(title = "4G/GPS 模块 主机状态", message = summary, tone = AppPromptTone.Info, confirmLabel = "知道了"))
                                    }
                                    .onFailure { error ->
                                        onShowPrompt(AppPromptState(title = "查询失败", message = error.message ?: "查询主机状态失败", tone = AppPromptTone.Warning, confirmLabel = "知道了"))
                                    }
                            }
                        }
                    },
                    onQueryTboxSettings = {
                        selectedVehicleId?.let { vehicleId ->
                            uiScope.launch {
                                tboxRuntimeAdapter.queryHostSettings(accountScope, vehicleId)
                                    .onSuccess { summary ->
                                        onShowPrompt(AppPromptState(title = "4G/GPS 模块 主机设置", message = summary, tone = AppPromptTone.Info, confirmLabel = "知道了"))
                                    }
                                    .onFailure { error ->
                                        onShowPrompt(AppPromptState(title = "查询失败", message = error.message ?: "查询主机设置失败", tone = AppPromptTone.Warning, confirmLabel = "知道了"))
                                    }
                            }
                        }
                    },
                    onQueryTboxFirmware = {
                        selectedVehicleId?.let { vehicleId ->
                            uiScope.launch {
                                tboxRuntimeAdapter.queryHostFirmware(accountScope, vehicleId)
                                    .onSuccess { summary ->
                                        onShowPrompt(AppPromptState(title = "4G/GPS 模块 主机固件", message = summary, tone = AppPromptTone.Info, confirmLabel = "知道了"))
                                    }
                                    .onFailure { error ->
                                        onShowPrompt(AppPromptState(title = "查询失败", message = error.message ?: "查询主机固件失败", tone = AppPromptTone.Warning, confirmLabel = "知道了"))
                                    }
                            }
                        }
                    },
                    onQueryTpms = {
                        selectedVehicleId?.let { vehicleId ->
                            uiScope.launch {
                                tboxRuntimeAdapter.queryTpms(accountScope, vehicleId)
                                    .onSuccess { summary ->
                                        onShowPrompt(AppPromptState(title = "4G/GPS 模块 胎压数据", message = summary, tone = AppPromptTone.Info, confirmLabel = "知道了"))
                                    }
                                    .onFailure { error ->
                                        onShowPrompt(AppPromptState(title = "查询失败", message = error.message ?: "查询胎压数据失败", tone = AppPromptTone.Warning, confirmLabel = "知道了"))
                                    }
                            }
                        }
                    },
                        onBindTbox = {
                        val vehicleId = selectedVehicleId
                        when {
                            !isAuthenticated ->
                                onShowPrompt(
                                    AppPromptState(
                                        title = "请先登录",
                                        message = "绑定 4G/GPS 模块 前需要先注册或登录手机号账号。",
                                        tone = AppPromptTone.Warning,
                                        confirmLabel = "知道了",
                                    )
                                )
                            vehicleId == null -> Unit
                            else -> onStartVehicleTboxPairing { imei ->
                                uiScope.launch {                                        onShowPrompt(
                                            AppPromptState(
                                                title = "正在绑定 4G/GPS 模块",
                                                message = "正在同步车辆和设备，请稍候…",
                                                tone = AppPromptTone.Info,
                                            )
                                        )
                                    val device = FormalDeviceModules.tboxState.value.devices.firstOrNull {
                                        it.imei.trim() == imei.trim()
                                    }
                                    if (device == null) {
                                        onShowPrompt(
                                            AppPromptState(
                                                title = "4G/GPS 模块 绑定失败",
                                                message = "配对完成后未读取到对应的 4G/GPS 模块，请稍后重试。",
                                                tone = AppPromptTone.Warning,
                                                confirmLabel = "知道了",
                                            )
                                        )
                                        return@launch
                                    }
                                    runCatching {
                                        vehicleBindingService.bindTbox(
                                            accountScope,
                                            AddDeviceContext.AttachToVehicle(vehicleId),
                                            device,
                                            publishToCloud = true,
                                        )
                                    }.onSuccess {
                                        onDismissAppPrompt()
                                    }.onFailure { error ->
                                        onShowPrompt(
                                            AppPromptState(
                                                title = "无法添加到当前车辆",
                                                message = error.message ?: "该 4G/GPS 模块 未能绑定到当前车辆。",
                                                tone = AppPromptTone.Warning,
                                                confirmLabel = "知道了",
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    },
                    onUnbindTbox = {
                        val vehicleId = selectedVehicleId
                        val moduleId = selectedGarageVehicle?.tboxModuleId
                        if (vehicleId != null && moduleId != null) {
                            uiScope.launch {
                                runCatching {
                                    vehicleBindingService.unbindTbox(
                                        accountScope = accountScope,
                                        vehicleId = vehicleId,
                                        moduleId = moduleId,
                                        publishToCloud = isAuthenticated,
                                    )
                                }.onSuccess { vehicleDeleted ->
                                    FormalDeviceModules.resetTboxForAccount()
                                    if (vehicleDeleted) {
                                        vehicleSession.runtimeState.clearVehicle(vehicleId)
                                        vehicleSession.invalidateTasks()
                                        vehicleSession.selectVehicle("")
                                        selectedRoute = FormalGarageRoute.Garage
                                    }
                                }.onFailure { error ->
                                    onShowPrompt(
                                        AppPromptState(
                                            title = "4G/GPS 模块 解绑失败",
                                            message = error.message ?: "当前 4G/GPS 模块 未能解除绑定。",
                                            tone = AppPromptTone.Warning,
                                            confirmLabel = "知道了",
                                        )
                                    )
                                }
                            }
                        }
                    },
                    hasInstrumentModule = selectedGarageVehicle?.instrumentModuleId != null,
                    instrumentDeviceId = selectedGarageVehicle?.instrumentDeviceId,
                    hasVehicleControlModule = selectedGarageVehicle?.bikeLockModuleId != null ||
                        selectedGarageVehicle?.tboxModuleId != null,
                    onBindInstrument = {
                        val vehicleId = selectedVehicleId
                        if (vehicleId != null) {
                            onStartVehicleInstrumentPairing { payload ->
                                uiScope.launch {
                                    runCatching {
                                        val device = FormalDeviceModules.currentInstrumentDevice(payload.deviceId)
                                            ?: error("仪表已配对但未取得有效局域网地址")
                                        vehicleBindingService.bindInstrument(
                                            accountScope = accountScope,
                                            context = AddDeviceContext.AttachToVehicle(vehicleId),
                                            device = device,
                                            publishToCloud = isAuthenticated,
                                        )
                                    }.onFailure { error ->
                                        onShowPrompt(
                                            AppPromptState(
                                                title = "无法添加到当前车辆",
                                                message = error.message ?: "该投屏仪表未能绑定到当前车辆。",
                                                tone = AppPromptTone.Warning,
                                                confirmLabel = "知道了",
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    },
                    onBindBikeLock = {
                        val vehicleId = selectedVehicleId
                        when {
                            !isAuthenticated -> onShowPrompt(
                                AppPromptState(
                                    title = "请先登录",
                                    message = "绑定蓝牙车锁前需要先注册或登录手机号账号。",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "知道了",
                                )
                            )
                            vehicleId == null -> Unit
                            else -> onStartVehicleBikeLockPairing { lock ->
                                uiScope.launch {
                                    runCatching {
                                        val saved = FormalDeviceModules.importBondedBikeLock(lock)
                                            ?: error("未能读取蓝牙车锁信息")
                                        FormalDeviceModules.connectSavedBikeLock(saved)
                                        vehicleBindingService.bindBikeLock(
                                            accountScope = accountScope,
                                            context = AddDeviceContext.AttachToVehicle(vehicleId),
                                            device = saved,
                                            publishToCloud = isAuthenticated,
                                        )
                                    }.onFailure { error ->
                                        onShowPrompt(
                                            AppPromptState(
                                                title = "无法添加到当前车辆",
                                                message = error.message ?: "该蓝牙车锁未能绑定到当前车辆。",
                                                tone = AppPromptTone.Warning,
                                                confirmLabel = "知道了",
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    },
                    onBindVehicleModule = moduleBinding@{
                        val vehicleId = selectedVehicleId ?: return@moduleBinding
                        if (!isAuthenticated) {
                            onShowPrompt(
                                AppPromptState(
                                    title = "请先登录",
                                    message = "绑定 4G/GPS 模块 前需要先注册或登录手机号账号。",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "知道了",
                                )
                            )
                            return@moduleBinding
                        }
                        onStartVehicleModulePairing(
                            { imei ->
                                uiScope.launch {
                                    val device = FormalDeviceModules.tboxState.value.devices.firstOrNull {
                                        it.imei.trim() == imei.trim()
                                    } ?: run {
                                        onShowPrompt(
                                            AppPromptState(
                                                title = "4G/GPS 模块 绑定失败",
                                                message = "配对完成后未读取到对应的 4G/GPS 模块，请稍后重试。",
                                                tone = AppPromptTone.Warning,
                                                confirmLabel = "知道了",
                                            )
                                        )
                                        return@launch
                                    }
                                    runCatching {
                                        vehicleBindingService.bindTbox(
                                            accountScope,
                                            AddDeviceContext.AttachToVehicle(vehicleId),
                                            device,
                                            publishToCloud = true,
                                        )
                                    }.onFailure { error ->
                                        onShowPrompt(
                                            AppPromptState(
                                                title = "无法添加到当前车辆",
                                                message = error.message ?: "该 4G/GPS 模块 未能绑定到当前车辆。",
                                                tone = AppPromptTone.Warning,
                                                confirmLabel = "知道了",
                                            )
                                        )
                                    }
                                }
                            },
                            { payload ->
                                uiScope.launch {
                                    runCatching {
                                        val device = FormalDeviceModules.currentInstrumentDevice(payload.deviceId)
                                            ?: error("仪表已配对但未取得有效局域网地址")
                                        vehicleBindingService.bindInstrument(
                                            accountScope = accountScope,
                                            context = AddDeviceContext.AttachToVehicle(vehicleId),
                                            device = device,
                                            publishToCloud = isAuthenticated,
                                        )
                                    }.onFailure { error ->
                                        onShowPrompt(
                                            AppPromptState(
                                                title = "无法添加到当前车辆",
                                                message = error.message ?: "该投屏仪表未能绑定到当前车辆。",
                                                tone = AppPromptTone.Warning,
                                                confirmLabel = "知道了",
                                            )
                                        )
                                    }
                                }
                            },
                        )
                    },
                    instrumentSearchKeyword = instrumentSearchKeyword,
                    instrumentSearchResults = instrumentSearchResults,
                    instrumentSearching = instrumentSearching,
                    instrumentSearchError = instrumentSearchError,
                    instrumentSearchPerformed = instrumentSearchPerformed,
                    selectedInstrumentDestination = selectedInstrumentDestination,
                    instrumentNavigationPlanned = instrumentRoutePlanned,
                    onInstrumentSearchKeywordChange = { keyword ->
                        suppressNextInstrumentSearch = false
                        instrumentSearchKeyword = keyword
                        selectedInstrumentDestination = null
                    },
                    onSelectInstrumentResult = { result ->
                        instrumentSearchRequestId += 1
                        suppressNextInstrumentSearch = true
                        selectedInstrumentDestination = result
                        instrumentSearchKeyword = result.name
                        instrumentSearchResults = emptyList()
                        instrumentSearchPerformed = false
                        instrumentSearchError = null
                        instrumentSearching = false
                    },
                    onRequestInstrumentNavigation = {
                        if (instrumentRoutePlanned) {
                            instrumentNavigationControlOpen = true
                        } else {
                            selectedInstrumentDestination?.let { destination ->
                                if (onRequestInstrumentNavigation(destination)) {
                                    instrumentRoutePlanning = true
                                }
                            }
                        }
                    },
                    onCancelInstrumentNavigation = {
                        onEndNavigation()
                        instrumentRoutePlanning = false
                        instrumentRoutePlanned = false
                        instrumentNavigationControlOpen = false
                        instrumentSearchKeyword = ""
                    },
                    onUnbindInstrument = {
                        val vehicleId = selectedVehicleId
                        val moduleId = selectedGarageVehicle?.instrumentModuleId
                        if (vehicleId != null && moduleId != null) {
                            uiScope.launch {
                                // Stop UDP/hotspot resources immediately. Do
                                // not wait for cloud cleanup before disconnecting.
                                FormalDeviceModules.disconnectInstrument()
                                val result = runCatching {
                                    val vehicleDeleted = vehicleBindingService.unbindInstrument(
                                        accountScope = accountScope,
                                        vehicleId = vehicleId,
                                        moduleId = moduleId,
                                        publishToCloud = isAuthenticated,
                                    )
                                    vehicleDeleted
                                }
                                result.onSuccess { vehicleDeleted ->
                                    if (vehicleDeleted) {
                                        vehicleSession.runtimeState.clearVehicle(vehicleId)
                                        vehicleSession.invalidateTasks()
                                        vehicleSession.selectVehicle("")
                                        selectedRoute = FormalGarageRoute.Garage
                                    }
                                }.onFailure { error ->
                                    onShowPrompt(
                                        AppPromptState(
                                            title = "仪表解绑失败",
                                            message = error.message ?: "当前投屏仪表未能解除绑定。",
                                            tone = AppPromptTone.Warning,
                                            confirmLabel = "知道了",
                                        )
                                    )
                                }
                            }
                        }
                    },
                    onRefreshIdentity = { FormalDeviceModules.refreshBikeLockIdentity() },
                    onSendCommand = { command, value ->
                        val action = tboxActionForBikeLockCommand(command, value)
                        val vehicleId = selectedVehicleId
                        val routedAction = when (action) {
                            "lock" -> VehicleAction.Lock
                            "unlock" -> VehicleAction.Unlock
                            "powerOn" -> VehicleAction.PowerOn
                            "powerOff" -> VehicleAction.PowerOff
                            "openTrunk" -> VehicleAction.OpenTailgate
                            else -> null
                        }
                        if (vehicleId != null && routedAction != null) {
                            uiScope.launch {
                                when (val result = vehicleRuntimeRouter.sendForAccount(accountScope, vehicleId, routedAction)) {
                                    is VehicleCommandResult.Failed -> onShowPrompt(
                                        AppPromptState(
                                            title = "车辆命令未发送",
                                            message = "${result.reason}（错误代码：${result.code}）",
                                            tone = AppPromptTone.Warning,
                                            confirmLabel = "知道了",
                                        )
                                    )
                                    else -> Unit
                                }
                            }
                        } else if (hasTboxForSelectedVehicle && action != null) {
                            selectedVehicleId?.let { vehicleId ->
                                uiScope.launch {
                                    tboxRuntimeAdapter.send(accountScope, vehicleId, "vehicleControl", org.json.JSONObject().put("action", action))
                                }
                            }
                        }
                    },
                        onSendSetting = { settingId, command, value ->
                        if (selectedBikeLockIdentity == null && hasTboxForSelectedVehicle) {
                            selectedVehicleId?.let { vehicleId ->
                                uiScope.launch {
                                    tboxRuntimeAdapter.setHostSetting(accountScope, vehicleId, command, value)
                                        .onSuccess {
                                            onShowPrompt(
                                                AppPromptState(
                                                    title = "设置已下发",
                                                    message = "4G/GPS 模块 已收到设置命令。",
                                                    tone = AppPromptTone.Success,
                                                    confirmLabel = "知道了",
                                                )
                                            )
                                        }
                                        .onFailure { error ->
                                            onShowPrompt(
                                                AppPromptState(
                                                    title = "设置下发失败",
                                                    message = error.message ?: "4G/GPS 模块 设置命令未成功。",
                                                    tone = AppPromptTone.Warning,
                                                    confirmLabel = "知道了",
                                                )
                                            )
                                        }
                                }
                            }
                        } else {
                            FormalDeviceModules.sendBikeLockSetting(settingId, command, value)
                        }
                    },
                    onOpenSettings = {},
                    onBack = { selectedRoute = FormalGarageRoute.Garage },
                    hideBottomNavigation = isDw01CarControl
                    )
                    )
                }
            }

            }
        }

        if (instrumentNavigationControlOpen && selectedRoute == FormalGarageRoute.Vehicle) {
            val sheetHeight = (
                LocalConfiguration.current.screenHeightDp.dp -
                    WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                ).coerceAtLeast(1.dp)
            ModalBottomSheet(
                onDismissRequest = {
                    instrumentNavigationControlOpen = false
                    onHidePhoneNavigationControl()
                },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight,
                dragHandle = null
            ) {
                ControlScreenReplica(
                    modifier = Modifier.height(sheetHeight),
                    showTopSystemInset = false,
                    darkMode = darkMode,
                    previewImage = previewImage,
                    sessionRunning = sessionRunning,
                    sessionStats = sessionStats,
                    rideNaviState = rideNaviState,
                    selectedDestination = selectedInstrumentDestination,
                    statusText = statusText,
                    routeOptions = routeOptions,
                    selectedRouteId = selectedRouteId,
                    onSelectRoute = onSelectRoute,
                    onStartNavigation = onStartNavigation,
                    onSimulateClick = onSimulateClick,
                    onEndNavigation = {
                        onEndNavigation()
                        instrumentRoutePlanning = false
                        instrumentRoutePlanned = false
                        instrumentSearchKeyword = ""
                        instrumentNavigationControlOpen = false
                        onHidePhoneNavigationControl()
                    },
                    onHideNavigationControl = {
                        instrumentNavigationControlOpen = false
                        onHidePhoneNavigationControl()
                    },
                    isThreeDimensionalView = isThreeDimensionalView,
                    zoomLevel = zoomLevel,
                    onSetThreeDimensionalView = onSetThreeDimensionalView,
                    onZoomChange = onZoomChange,
                    showAdvancedOptionsEntry = advancedOptionsUnlocked,
                    onOpenAdvancedOptions = { showAdvancedPanel = true },
                    showSimulateButton = devSimEnabled,
                    showGpsOverlay = showGpsInfo,
                    gpsOverlayText = buildPreviewGpsOverlay(lastLocation)
                )
            }
        }

        AnimatedVisibility(
            visible = showPhoneNavigationControl && !instrumentNavigationControlOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            ControlScreenReplica(
                darkMode = darkMode,
                previewImage = previewImage,
                sessionRunning = sessionRunning,
                sessionStats = sessionStats,
                rideNaviState = rideNaviState,
                selectedDestination = selectedDestination,
                statusText = statusText,
                routeOptions = routeOptions,
                selectedRouteId = selectedRouteId,
                onSelectRoute = onSelectRoute,
                onStartNavigation = onStartNavigation,
                onSimulateClick = onSimulateClick,
                onEndNavigation = onEndNavigation,
                onHideNavigationControl = onHidePhoneNavigationControl,
                isThreeDimensionalView = isThreeDimensionalView,
                zoomLevel = zoomLevel,
                onSetThreeDimensionalView = onSetThreeDimensionalView,
                onZoomChange = onZoomChange,
                showAdvancedOptionsEntry = advancedOptionsUnlocked,
                onOpenAdvancedOptions = { showAdvancedPanel = true },
                showSimulateButton = devSimEnabled,
                showGpsOverlay = showGpsInfo,
                gpsOverlayText = buildPreviewGpsOverlay(lastLocation)
            )
        }

        SlideInOverlay(
            visible = showUserProfile,
            darkMode = darkMode
        ) {
            UserProfileScreenReplica(
                darkMode = darkMode,
                onBack = { showUserProfile = false },
                accountState = localAccountState,
                onOpenLogin = { showLoginModal = true },
                onLogout = {
                    val scopeToClear = accountScope
                    localAccountState = SettingsStore.logoutLocalAccount(context)
                    showUserProfile = false
                    showLoginModal = true
                    // Logout intentionally clears this account's local garage. The next
                    // login re-pulls the authoritative snapshot from the cloud.
                    uiScope.launch {
                        runCatching { vehicleRepository.clearAccount(scopeToClear) }
                    }
                },
                experiencePlanEnabled = experiencePlanEnabled,
                onExperiencePlanChange = { enabled ->
                    experiencePlanEnabled = enabled
                    SettingsStore.setExperiencePlanEnabled(context, enabled)
                },
                onShowPrompt = onShowPrompt,
                onOpenLegalDocument = { activeLegalDocument = it },
                onRegionClicked = {
                        regionTapCount += 1
                        if (regionTapCount >= 8) {
                            regionTapCount = 0
                            if (advancedOptionsUnlocked) {
                                showAdvancedPanel = true
                            } else {
                                advancedWarningChecked = false
                            showAdvancedWarning = true
                        }
                    }
                }
            )
        }

        SlideInOverlay(
            visible = activeSavedPlaceCategory != null,
            darkMode = darkMode
        ) {
            SavedPlacesScreenReplica(
                darkMode = darkMode,
                category = activeSavedPlaceCategory ?: SavedPlaceCategory.Home,
                homePlace = homePlace,
                companyPlaces = companyPlaces,
                frequentPlaces = frequentPlaces,
                onBack = { activeSavedPlaceCategory = null },
                onSaveHomePlace = onSaveHomePlace,
                onRemoveHomePlace = onRemoveHomePlace,
                onAddCompanyPlace = onAddCompanyPlace,
                onRemoveCompanyPlace = onRemoveCompanyPlace,
                onAddFrequentPlace = onAddFrequentPlace,
                onRemoveFrequentPlace = onRemoveFrequentPlace,
                onSearchPlace = onSearchSavedPlace,
                onNavigateToSavedPlace = { destination ->
                    if (navigationEnabled) {
                        activeSavedPlaceCategory = null
                        routeLoadingStartAt = System.currentTimeMillis()
                        routeLoadingVisible = true
                        if (!onNavigateToSavedPlace(destination)) {
                            routeLoadingVisible = false
                        }
                    } else {
                        onShowPrompt(
                            AppPromptState(
                                title = "请先连接设备",
                                message = context.getString(R.string.cast_mode_requires_device),
                                tone = AppPromptTone.Warning,
                                confirmLabel = "去设置",
                                dismissLabel = "稍后",
                                onConfirm = {
                                    activeSavedPlaceCategory = null
                                    selectedRoute = FormalGarageRoute.Garage
                                }
                            )
                        )
                    }
                }
            )
        }

        SlideInOverlay(
            visible = activeLegalDocument != null,
            darkMode = darkMode
        ) {
            LegalDocumentScreenReplica(
                darkMode = darkMode,
                document = activeLegalDocument ?: LegalDocumentType.UserAgreement,
                onBack = { activeLegalDocument = null }
            )
        }

        SlideInOverlay(
            visible = showPermissionManager,
            darkMode = darkMode
        ) {
            PermissionManagerScreenReplica(
                darkMode = darkMode,
                items = permissionItems,
                onBack = { showPermissionManager = false },
                onEnablePermission = onEnablePermission,
                onDisablePermission = onDisablePermission
            )
        }

        SlideInOverlay(
            visible = showAdvancedPanel,
            darkMode = darkMode
        ) {
            AdvancedOptionsScreenReplica(
                darkMode = darkMode,
                sessionRunning = sessionRunning,
                castEnabled = castEnabled,
                sessionStats = sessionStats,
                factoryDebugModeEnabled = factoryDebugModeEnabled,
                onFactoryDebugModeChange = { factoryDebugModeEnabled = it },
                bikeLockCommunicationLogsEnabled = bikeLockCommunicationLogsEnabled,
                onBikeLockCommunicationLogsChange = { enabled ->
                    bikeLockCommunicationLogsEnabled = enabled
                    SettingsStore.setBikeLockCommunicationLogsEnabled(context, enabled)
                },
                devSimEnabled = devSimEnabled,
                onDevSimEnabledChange = { devSimEnabled = it },
                showGpsInfo = showGpsInfo,
                onShowGpsInfoChange = onShowGpsInfoChange,
                castJpegQuality = castJpegQuality,
                onCastJpegQualityChange = onCastJpegQualityChange,
                castResolutionPercent = castResolutionPercent,
                onCastResolutionPercentChange = onCastResolutionPercentChange,
                castGrayscale = castGrayscale,
                onCastGrayscaleChange = onCastGrayscaleChange,
                castTransport = castTransport,
                onCastTransportChange = onCastTransportChange,
                castRoiEnabled = castRoiEnabled,
                onCastRoiEnabledChange = onCastRoiEnabledChange,
                castRoiBlockW = castRoiBlockW,
                castRoiBlockH = castRoiBlockH,
                onCastRoiBlockChange = onCastRoiBlockChange,
                castPosterizeStep = castPosterizeStep,
                onCastPosterizeStepChange = onCastPosterizeStepChange,
                castContrastPercent = castContrastPercent,
                onCastContrastPercentChange = onCastContrastPercentChange,
                castSaturationPercent = castSaturationPercent,
                onCastSaturationPercentChange = onCastSaturationPercentChange,
                castSharpenPercent = castSharpenPercent,
                onCastSharpenPercentChange = onCastSharpenPercentChange,
                onBack = { showAdvancedPanel = false },
                onOpenStreamStatus = { showStreamStatus = true },
                pairingState = pairingState,
                otaUpdateState = otaUpdateState,
                onSelectOtaFile = onSelectOtaFile,
                onUploadOtaFile = onUploadOtaFile
            )
        }

        SlideInOverlay(
            visible = showStreamStatus,
            darkMode = darkMode
        ) {
            StreamStatusScreenReplica(
                darkMode = darkMode,
                sessionRunning = sessionRunning,
                sessionStats = sessionStats,
                streamHistory = streamHistory.toList(),
                onBack = { showStreamStatus = false }
            )
        }

        if (instrumentRoutePlanning) {
            InstrumentRoutePlanningDialog(
                darkMode = darkMode,
                onCancel = {
                    onEndNavigation()
                    instrumentRoutePlanning = false
                    instrumentRoutePlanned = false
                    instrumentNavigationControlOpen = false
                    instrumentSearchKeyword = ""
                }
            )
        }

        if (routeLoadingVisible) {
            RouteLoadingOverlay(darkMode = darkMode)
        }

        if (showLoginModal) {
            BackHandler(enabled = !isAuthenticated) { }
            CenterModal(
                darkMode = darkMode,
                onDismiss = { if (isAuthenticated) showLoginModal = false }
            ) {
                LoginModalReplica(
                    darkMode = darkMode,
                    initialPhone = localAccountState.phone,
                    onClose = { if (isAuthenticated) showLoginModal = false },
                    allowClose = isAuthenticated,
                    onLogin = { phone, password, done ->
                        GtAccountApi.login(context, phone, password) { result ->
                            localAccountState = result.account
                            if (result.success) {
                                showLoginModal = false
                                val loginScope = AccountScopeResolver.resolveGarageScope(result.account)
                                uiScope.launch { cloudVehicleRepository.sync(loginScope) }
                                onShowPrompt(
                                    AppPromptState(
                                        title = "登录成功",
                                        message = "欢迎回来，" + result.account.username.ifBlank { result.account.phone },
                                        tone = AppPromptTone.Success,
                                        confirmLabel = "开始使用"
                                    )
                                )
                            }
                            done(if (result.success) null else result.message)
                        }
                    },
                    onRegister = { username, phone, password, confirmPassword, done ->
                        if (password != confirmPassword) {
                            done("两次输入的密码不一致")
                        } else {
                            GtAccountApi.register(context, username, phone, password) { result ->
                                localAccountState = result.account
                                if (result.success) {
                                    showLoginModal = false
                                    val loginScope = AccountScopeResolver.resolveGarageScope(result.account)
                                    uiScope.launch { cloudVehicleRepository.sync(loginScope) }
                                    onShowPrompt(
                                        AppPromptState(
                                            title = "注册成功",
                                            message = "已创建账号并登录：" + result.account.username.ifBlank { result.account.phone },
                                            tone = AppPromptTone.Success,
                                            confirmLabel = "开始使用"
                                        )
                                    )
                                }
                                done(if (result.success) null else result.message)
                            }
                        }
                    }
                )
            }
        }

        if (showAdvancedWarning) {
            CenterModal(
                darkMode = darkMode,
                onDismiss = { showAdvancedWarning = false }
            ) {
                AdvancedWarningModalReplica(
                    darkMode = darkMode,
                    countdown = advancedCountdown,
                    checked = advancedWarningChecked,
                    onCheckedChange = { advancedWarningChecked = it },
                    onCancel = { showAdvancedWarning = false },
                    onConfirm = {
                        onUnlockAdvancedOptions()
                        showAdvancedWarning = false
                        showAdvancedPanel = true
                    }
                )
            }
        }

        renameTargetVehicle?.let { target ->
            VehicleNameDialog(
                defaultName = target.name,
                darkMode = darkMode,
                onSkip = { renameTargetVehicle = null },
                onConfirm = { displayName ->
                    renameTargetVehicle = null
                    uiScope.launch {
                        runCatching {
                            vehicleSyncCoordinator.renameVehicle(accountScope, target.id, displayName)
                        }.onFailure { error ->
                            onShowPrompt(
                                AppPromptState(
                                    title = "车辆名称未保存",
                                    message = error.message ?: "请稍后重试。",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "知道了",
                                )
                            )
                        }
                    }
                },
            )
        }

        pendingVehicleNaming?.let { outcome ->
            VehicleNameDialog(
                defaultName = outcome.vehicle.displayCode,
                darkMode = darkMode,
                onSkip = { pendingVehicleNaming = null },
                onConfirm = { displayName ->
                    pendingVehicleNaming = null
                    uiScope.launch {
                        runCatching {
                            vehicleSyncCoordinator.renameVehicle(accountScope, outcome.vehicle.id, displayName)
                        }.onFailure { error ->
                            onShowPrompt(
                                AppPromptState(
                                    title = "车辆名称未保存",
                                    message = error.message ?: "请稍后重试。",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "知道了",
                                )
                            )
                        }
                    }
                },
            )
        }

        if (instrumentPairingProgressVisible && pairingState.status in setOf(
            PairingStatus.StartingHotspot,
            PairingStatus.ConnectingBluetooth,
            PairingStatus.DiscoveringBluetoothService,
            PairingStatus.ProvisioningDevice,
            PairingStatus.BluetoothHandover,
            PairingStatus.WaitingForDevice
        )) {
            InstrumentProvisioningDialog(
                darkMode = darkMode,
                pairingState = pairingState,
            )
        }
        AppPromptHost(
            state = appPromptState,
            darkMode = darkMode,
            onClear = onDismissAppPrompt
        )
    }
}

internal fun buildGarageVehicles(
    garageState: GarageUiState,
    selectedActiveBikeLock: BikeLockSavedDevice?,
    bikeLockState: BikeLockUiState,
    tboxState: TboxUiState,
): List<GarageVehicleUi> = garageState.vehicles.map { vehicle ->
                    val lockAddress = vehicle.bikeLockAddress
                    val lockConnected = lockAddress != null &&
                        lockAddress.equals(selectedActiveBikeLock?.address, ignoreCase = true) &&
                        bikeLockState.isReady
                    val tboxConnected = vehicle.tboxHardwareKey?.let { key ->
                        val id = key.substringAfter("TBOX_ID:", "").takeIf { it != key }
                        id != null && tboxState.devices.any { it.id == id && it.online }
                    } == true
                    GarageVehicleUi(
                        id = vehicle.id,
                        name = garageDisplayName(vehicle.displayName ?: vehicle.displayCode),
                        modelLabel = vehicle.profileKey.orEmpty(),
                        connectionLabel = when {
                            lockConnected -> "已连接"
                            tboxConnected -> "在线"
                            vehicle.moduleTypes.isNotEmpty() -> "已添加"
                            else -> "未配置"
                        },
                        connected = lockConnected || tboxConnected,
                        bikeLockAddress = lockAddress,
                        moduleTypes = vehicle.moduleTypes,
                    )
                }
