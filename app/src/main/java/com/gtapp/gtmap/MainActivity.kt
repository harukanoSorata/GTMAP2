package com.gtapp.gtmap

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.content.pm.PackageManager
import android.location.Location
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.MyLocationStyle
import com.amap.api.maps.model.LatLng
import com.amap.api.navi.enums.AMapNaviViewShowMode
import com.amap.api.navi.model.NaviLatLng
import com.amap.api.services.core.AMapException
import com.amap.api.services.core.PoiItem
import com.amap.api.services.poisearch.PoiResult
import com.amap.api.services.poisearch.PoiSearch
import com.gtapp.gtmap.ota.OtaUpdateCoordinator
import com.gtapp.gtmap.ota.RemoteOtaPromptType
import com.gtapp.gtmap.ota.RemoteOtaUpdateCoordinator
import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import com.gtapp.gtmap.device.bikelock.pairing.BikeLockPairingBottomSheet
import com.gtapp.gtmap.device.bikelock.connection.BikeLockProtocol
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingAdapter
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifier
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifierType
import com.gtapp.gtmap.device.tbox.pairing.TboxPairingAdapter
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockStatus
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import com.gtapp.gtmap.device.instrument.connection.internal.PairingStatus
import com.gtapp.gtmap.device.instrument.connection.internal.PairingUiState
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteDisplayMode
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import com.gtapp.gtmap.device.core.ScannedDeviceCode
import com.gtapp.gtmap.device.core.DevicePairingResult
import com.gtapp.gtmap.device.core.parseScannedDeviceCode
import com.gtapp.gtmap.garage.navigation.FormalDeviceModules
import com.gtapp.gtmap.garage.navigation.PairingFailureAdvice
import com.gtapp.gtmap.garage.navigation.PairingReadinessAction
import com.gtapp.gtmap.garage.navigation.PairingReadinessCheck
import com.gtapp.gtmap.garage.navigation.SystemCapabilityInspector
import com.gtapp.gtmap.phone.PhoneStatusCoordinator
import com.gtapp.gtmap.screencast.CaptureMode
import com.gtapp.gtmap.screencast.ScreencastConfig
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.ScreenCaptureService
import com.gtapp.gtmap.screencast.ScreenCaptureToken
import com.gtapp.gtmap.screencast.ScreencastSession
import com.gtapp.gtmap.screencast.TransportMode
import com.gtapp.gtmap.ui.theme.GTMAPTheme
import com.gtapp.gtmap.update.AppUpdateCoordinator
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.regex.Pattern
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private const val ENABLE_PAIRING_FAILURE_ERROR_PROMPTS = false
private const val ENABLE_PAIRING_CONNECTED_PROMPTS = false

private typealias ConnectedWifiBand = SystemCapabilityInspector.WifiBand

class MainActivity : ComponentActivity() {
    internal val hasLocationPermissionState = mutableStateOf(false)
    internal val promptState = mutableStateOf<AppPromptState?>(null)
    private val permissionRefreshTick = mutableStateOf(0)
    private var searchRequestId = 0
    internal val locationPermissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )
    private var bikeLockBondReceiverRegistered = false
    private var awaitingBikeLockSystemPairing = false
    private var pendingBikeLockBondAddress: String? = null
    private var bikeLockPairingSheet: BikeLockPairingBottomSheet? = null

    private val bikeLockBondReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            val device = intent.bluetoothDeviceExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
            val expectedAddress = pendingBikeLockBondAddress ?: return
            if (!device.address.equals(expectedAddress, ignoreCase = true)) return

            when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                BluetoothDevice.BOND_BONDED -> {
                    pendingBikeLockBondAddress = null
                    FormalDeviceModules.supportedBikeLock(device, assumeBikeLock = true)?.let { lock ->
                        FormalDeviceModules.importBondedBikeLock(lock)
                        FormalDeviceModules.connectSavedBikeLock(
                            FormalDeviceModules.bikeLockState.value.savedDevices.firstOrNull {
                                it.address.equals(lock.address, ignoreCase = true)
                            } ?: return@let
                        )
                    }
                }

                BluetoothDevice.BOND_NONE -> {
                    pendingBikeLockBondAddress = null
                    awaitingBikeLockSystemPairing = false
                    showPrompt(
                        AppPromptState(
                            title = "蓝牙车锁配对未完成",
                            message = "请让车锁保持配对模式后重试。",
                            tone = AppPromptTone.Warning
                        )
                    )
                }
            }
        }
    }

    private val bikeLockAssociationLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) {
                awaitingBikeLockSystemPairing = false
                return@registerForActivityResult
            }

            val device = result.data?.bluetoothDeviceExtra(CompanionDeviceManager.EXTRA_DEVICE)
            if (device == null) {
                awaitingBikeLockSystemPairing = false
                showPrompt(
                    AppPromptState(
                        title = "未获取到蓝牙设备",
                        message = "请重新打开系统蓝牙配对界面后再试。",
                        tone = AppPromptTone.Warning
                    )
                )
                return@registerForActivityResult
            }

            val lock = FormalDeviceModules.supportedBikeLock(device, assumeBikeLock = true)
            if (lock == null) {
                awaitingBikeLockSystemPairing = false
                return@registerForActivityResult
            }

            if (device.bondState == BluetoothDevice.BOND_BONDED) {
                FormalDeviceModules.importBondedBikeLock(lock)
                FormalDeviceModules.connectSavedBikeLock(
                    FormalDeviceModules.bikeLockState.value.savedDevices.firstOrNull {
                        it.address.equals(lock.address, ignoreCase = true)
                    } ?: return@registerForActivityResult
                )
                return@registerForActivityResult
            }

            pendingBikeLockBondAddress = device.address
            val bondRequested = runCatching { device.createBond() }.getOrDefault(false)
            if (!bondRequested && device.bondState == BluetoothDevice.BOND_BONDED) {
                pendingBikeLockBondAddress = null
                FormalDeviceModules.importBondedBikeLock(lock)
                FormalDeviceModules.connectSavedBikeLock(
                    FormalDeviceModules.bikeLockState.value.savedDevices.firstOrNull {
                        it.address.equals(lock.address, ignoreCase = true)
                    } ?: return@registerForActivityResult
                )
            } else if (!bondRequested && device.bondState != BluetoothDevice.BOND_BONDING) {
                pendingBikeLockBondAddress = null
                awaitingBikeLockSystemPairing = false
                showPrompt(
                    AppPromptState(
                        title = "无法发起系统配对",
                        message = "请在系统蓝牙设置中完成 ${lock.name} 的配对后，再返回本页添加。",
                        tone = AppPromptTone.Warning,
                        confirmLabel = "打开蓝牙设置",
                        dismissLabel = "取消",
                        onConfirm = {
                            awaitingBikeLockSystemPairing = true
                            openBluetoothSettings()
                        }
                    )
                )
            }
        }

    internal val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = locationPermissions.any { result[it] == true }
            hasLocationPermissionState.value = granted
            permissionRefreshTick.value += 1
            if (!granted) {
                showLocationPermissionPrompt()
            } else {
                RideNaviSession.onLocationPermissionAvailable(applicationContext)
            }
        }

    internal val startupPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            hasLocationPermissionState.value = hasLocationPermission()
            permissionRefreshTick.value += 1
            if (hasLocationPermission()) {
                RideNaviSession.onLocationPermissionAvailable(applicationContext)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RideNaviSession.ensureInitialized(applicationContext)
        FormalDeviceModules.initializeBikeLock(applicationContext)
        FormalDeviceModules.initializeTbox(applicationContext)
        registerBikeLockBondReceiver()
        SettingsStore.enforceCastRoiDisabled(applicationContext)
        requestStartupPermissions()
        setContent {
            val initialRemoteThemeMode = SettingsStore.getRemoteThemeMode(this@MainActivity)
            var darkModeEnabled by rememberSaveable {
                mutableStateOf(
                    when (initialRemoteThemeMode) {
                        RemoteThemeMode.Day -> false
                        RemoteThemeMode.Night -> true
                        RemoteThemeMode.Auto -> SettingsStore.isDarkModeEnabled(this@MainActivity)
                    }
                )
            }
            var remoteThemeMode by rememberSaveable {
                mutableStateOf(initialRemoteThemeMode)
            }
            GTMAPTheme(darkTheme = darkModeEnabled, dynamicColor = false) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val context = this@MainActivity
                    val activity = this@MainActivity
                    val hasLocationPermission = hasLocationPermissionState.value
                    val mapView = rememberMapViewWithLifecycle()

                    var showGpsInfo by rememberSaveable {
                        mutableStateOf(SettingsStore.isShowGpsInfo(context))
                    }
                    var streamModeSelected by rememberSaveable {
                        mutableStateOf(SettingsStore.isStreamModeSelected(context))
                    }
                    var remoteDisplayModeSelection by rememberSaveable {
                        mutableStateOf(
                            if (streamModeSelected) {
                                RemoteDisplayModeSelection.Stream
                            } else {
                                RemoteDisplayModeSelection.Dashboard
                            }
                        )
                    }
                    var castEnabled by remember {
                        mutableStateOf(SettingsStore.isCastEnabled(context))
                    }
                    var castTargetIp by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastTargetIp(context))
                    }
                    var castTargetPort by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastTargetPort(context).toString())
                    }
                    var castTransport by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastTransport(context))
                    }
                    var castJpegQuality by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastJpegQuality(context))
                    }
                    var castResolutionPercent by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastResolutionPercent(context))
                    }
                    var castGrayscale by rememberSaveable {
                        mutableStateOf(SettingsStore.isCastGrayscale(context))
                    }
                    var castRoiEnabled by remember {
                        mutableStateOf(false)
                    }
                    var castRoiBlockW by remember {
                        mutableStateOf(16)
                    }
                    var castRoiBlockH by remember {
                        mutableStateOf(16)
                    }
                    var castPosterizeStep by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastPosterizeStep(context))
                    }
                    var castContrastPercent by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastContrastPercent(context))
                    }
                    var castSaturationPercent by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastSaturationPercent(context))
                    }
                    var castSharpenPercent by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastSharpenPercent(context))
                    }
                    var savedHomePlace by remember {
                        mutableStateOf(SettingsStore.getHomePlace(context))
                    }
                    var savedCompanyPlaces by remember {
                        mutableStateOf(SettingsStore.getCompanyPlaces(context))
                    }
                    var savedFrequentPlaces by remember {
                        mutableStateOf(SettingsStore.getFrequentPlaces(context))
                    }
                    var advancedOptionsUnlocked by rememberSaveable {
                        mutableStateOf(SettingsStore.isAdvancedOptionsUnlocked(context))
                    }
                    var screenCaptureToken by remember { mutableStateOf<ScreenCaptureToken?>(null) }
                    var screenCaptureRequested by remember { mutableStateOf(false) }
                    var pendingScreenCaptureEnable by remember { mutableStateOf(false) }
                    var pendingStartupAutoProvision by remember { mutableStateOf(false) }
                    var secondaryCastRequested by rememberSaveable {
                        mutableStateOf(SettingsStore.isCastEnabled(context))
                    }
                    val sessionRunning by ScreencastSession.running.collectAsState()
                    val sessionStats by ScreencastSession.stats.collectAsState()
                    val rideNaviState by RideNaviSession.uiState.collectAsState()
                    val rideDisplayState by RideNaviSession.displayState.collectAsState()
                    val pairingState by FormalDeviceModules.instrumentState.collectAsState()
                    val bikeLockState by FormalDeviceModules.bikeLockState.collectAsState()
                    val otaUpdateState by OtaUpdateCoordinator.state.collectAsState()
                    val remoteOtaState by RemoteOtaUpdateCoordinator.state.collectAsState()
                    val appUpdateState by AppUpdateCoordinator.state.collectAsState()
                    val mainScope = rememberCoroutineScope()
                    val instrumentPairingAdapter = remember(context) { InstrumentPairingAdapter(context) }
                    val tboxPairingAdapter = remember(context) { TboxPairingAdapter(context) }
                    DisposableEffect(instrumentPairingAdapter, tboxPairingAdapter) {
                        onDispose {
                            instrumentPairingAdapter.close()
                            tboxPairingAdapter.close()
                        }
                    }
                    var applyingRemoteTheme by remember { mutableStateOf(false) }
                    var darkModeEffectInitialized by remember { mutableStateOf(false) }
                    var handledRemoteOtaPromptId by rememberSaveable { mutableStateOf(0L) }
                    var handledPairingFailurePromptKey by rememberSaveable { mutableStateOf("") }
                    var handledRuntimeRequirementKey by rememberSaveable { mutableStateOf("") }
                    var handledNetworkUnavailableKey by rememberSaveable { mutableStateOf(false) }
                    var pendingPairingPayload by remember { mutableStateOf<InstrumentPairingCode?>(null) }
                    var instrumentPairingProgressVisible by remember { mutableStateOf(false) }
                    var pendingInstrumentScanConsumer by remember {
                        mutableStateOf<((InstrumentPairingCode) -> Unit)?>(null)
                    }
                    var resumeBikeLockPairingFlow by remember { mutableStateOf(false) }
                    var pendingBikeLockPairingCompletion by remember {
                        mutableStateOf<((BikeLockDevice) -> Unit)?>(null)
                    }
                    val projectionManager = remember {
                        context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    }
                    var requestNotificationPermission by remember {
                        mutableStateOf<(() -> Unit)?>(null)
                    }
                    var requestPairingPermissions by remember {
                        mutableStateOf<((List<String>) -> Unit)?>(null)
                    }
                    var requestCameraPermission by remember {
                        mutableStateOf<(() -> Unit)?>(null)
                    }
                    var requestBluetoothEnable by remember {
                        mutableStateOf<(() -> Unit)?>(null)
                    }
                    fun continueStartupAutoProvisioning() {
                        if (FormalDeviceModules.prepareInstrument(context)) {
                            pendingStartupAutoProvision = false
                            FormalDeviceModules.startInstrumentRecovery(
                                context,
                                "APP 启动，自动创建热点并刷新设备配网"
                            )
                        } else {
                            pendingStartupAutoProvision = true
                        }
                    }
                    fun payloadFromPairingState(): InstrumentPairingCode? {
                        val deviceId = pairingState.deviceId.takeIf { it.isNotBlank() } ?: return null
                        val wifiMac = pairingState.wifiMac.takeIf { it.isNotBlank() } ?: return null
                        val bleMac = pairingState.bleMac.takeIf { it.isNotBlank() } ?: return null
                        return InstrumentPairingCode(
                            deviceId = deviceId,
                            wifiMac = wifiMac,
                            bleMac = bleMac,
                            version = 2
                        )
                    }
                                        fun startInstrumentPairing(payload: InstrumentPairingCode) {
                        instrumentPairingProgressVisible = true
                        mainScope.launch {
                            try {
                                when (val result = instrumentPairingAdapter.pair(payload)) {
                                    is DevicePairingResult.Success,
                                    is DevicePairingResult.AlreadyPaired ->
                                        pendingInstrumentScanConsumer?.invoke(payload)
                                    is DevicePairingResult.Failed ->
                                        activity.showPrompt(
                                            AppPromptState(
                                                title = "仪表配网失败",
                                                message = result.error.message,
                                                tone = AppPromptTone.Warning,
                                                confirmLabel = "知道了",
                                            )
                                        )
                                    DevicePairingResult.Cancelled -> Unit
                                }
                            } finally {
                                instrumentPairingProgressVisible = false
                                pendingInstrumentScanConsumer = null
                            }
                        }
                    }
                    fun continuePendingPairingIfReady() {
                        val payload = pendingPairingPayload
                        if (payload != null) {
                            val readiness = activity.buildPairingReadinessCheck()
                            if (readiness.ready) {
                                pendingPairingPayload = null
                                startInstrumentPairing(payload)
                            } else {
                                activity.showPairingReadinessPrompt(
                                    check = readiness,
                                    onRequestPermissions = requestPairingPermissions,
                                    onRequestBluetooth = requestBluetoothEnable
                                )
                            }
                            return
                        }
                        if (pendingStartupAutoProvision) {
                            val readiness = activity.buildPairingReadinessCheck()
                            if (readiness.ready) {
                                continueStartupAutoProvisioning()
                            } else {
                                activity.showPairingReadinessPrompt(
                                    check = readiness,
                                    onRequestPermissions = requestPairingPermissions,
                                    onRequestBluetooth = requestBluetoothEnable
                                )
                            }
                        }
                    }
                    val screenCaptureLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.StartActivityForResult()
                    ) { result ->
                        screenCaptureRequested = false
                        val data = result.data
                        if (result.resultCode == Activity.RESULT_OK && data != null) {
                            screenCaptureToken = ScreenCaptureToken(result.resultCode, data)
                            if (castEnabled) {
                                val config = buildScreencastConfig(
                                    castTargetIp,
                                    castTargetPort,
                                    castJpegQuality,
                                    castResolutionPercent,
                                    castGrayscale,
                                    castRoiEnabled,
                                    castRoiBlockW,
                                    castRoiBlockH,
                                    castPosterizeStep,
                                    castContrastPercent,
                                    castSaturationPercent,
                                    castSharpenPercent,
                                    castTransport
                                )
                                if (config != null) {
                                    when (config.captureMode) {
                                        CaptureMode.MEDIA_PROJECTION -> {
                                            ScreenCaptureService.start(context, screenCaptureToken!!, config)
                                        }
                                        CaptureMode.SECONDARY_NAV_DISPLAY -> {
                                            ScreenCaptureService.start(context, config)
                                        }
                                    }
                                }
                            }
                        } else {
                            screenCaptureToken = null
                            castEnabled = false
                            ScreenCaptureService.stop(context)
                            SettingsStore.setCastEnabled(context, false)
                            showInfoPrompt(
                                title = "录屏未开启",
                                message = context.getString(R.string.cast_screen_capture_permission_denied)
                            )
                        }
                    }
                    val notificationPermissionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestPermission()
                    ) { granted ->
                        permissionRefreshTick.value += 1
                        if (granted && pendingScreenCaptureEnable) {
                            pendingScreenCaptureEnable = false
                            val config = buildScreencastConfig(
                                castTargetIp,
                                castTargetPort,
                                castJpegQuality,
                                castResolutionPercent,
                                castGrayscale,
                                castRoiEnabled,
                                castRoiBlockW,
                                castRoiBlockH,
                                castPosterizeStep,
                                castContrastPercent,
                                castSaturationPercent,
                                castSharpenPercent,
                                castTransport
                            )
                            if (config?.captureMode == CaptureMode.SECONDARY_NAV_DISPLAY) {
                                if (castEnabled) {
                                    ScreenCaptureService.start(context, config)
                                }
                            } else if (screenCaptureToken == null && !screenCaptureRequested) {
                                screenCaptureRequested = true
                                screenCaptureLauncher.launch(
                                    projectionManager.createScreenCaptureIntent()
                                )
                            }
                        } else if (!granted) {
                            pendingScreenCaptureEnable = false
                            showNotificationPermissionPrompt(
                                onRequest = requestNotificationPermission,
                                onCancel = null
                            )
                        }
                    }
                    val ensureNotificationPermission = {
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            true
                        } else {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted && !pendingScreenCaptureEnable) {
                                showNotificationPermissionPrompt(
                                    onRequest = requestNotificationPermission,
                                    onCancel = {
                                        pendingScreenCaptureEnable = false
                                    }
                                )
                            }
                            true
                        }
                    }
                    val pairingPermissionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestMultiplePermissions()
                    ) { result ->
                        permissionRefreshTick.value += 1
                        val payload = pendingPairingPayload
                        pendingPairingPayload = null
                        val denied = result.any { !it.value }
                        if (!denied && payload != null) {
                            val readiness = activity.buildPairingReadinessCheck()
                            if (readiness.ready) {
                                startInstrumentPairing(payload)
                            } else {
                                pendingPairingPayload = payload
                                activity.showPairingReadinessPrompt(
                                    check = readiness,
                                    onRequestPermissions = requestPairingPermissions,
                                    onRequestBluetooth = requestBluetoothEnable
                                )
                            }
                        } else if (!denied && pendingStartupAutoProvision) {
                            val readiness = activity.buildPairingReadinessCheck()
                            if (readiness.ready) {
                                continueStartupAutoProvisioning()
                            } else {
                                activity.showPairingReadinessPrompt(
                                    check = readiness,
                                    onRequestPermissions = requestPairingPermissions,
                                    onRequestBluetooth = requestBluetoothEnable
                                )
                            }
                        } else if (denied) {
                            if (payload != null) {
                                pendingPairingPayload = payload
                            }
                            val readiness = activity.buildPairingReadinessCheck()
                            activity.showPairingReadinessPrompt(
                                check = readiness,
                                onRequestPermissions = requestPairingPermissions,
                                onRequestBluetooth = requestBluetoothEnable
                            )
                        }
                    }
                    val bluetoothEnableLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.StartActivityForResult()
                    ) {
                        permissionRefreshTick.value += 1
                        continuePendingPairingIfReady()
                    }
                    var tboxOnlyScan by remember { mutableStateOf(false) }
                    var instrumentOnlyScan by remember { mutableStateOf(false) }
                    var pendingTboxScanConsumer by remember { mutableStateOf<((String) -> Unit)?>(null) }
                    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
                        val raw = result.contents
                        if (raw.isNullOrBlank()) {
                            pendingTboxScanConsumer = null
                            pendingInstrumentScanConsumer = null
                            tboxOnlyScan = false
                            instrumentOnlyScan = false
                            return@rememberLauncherForActivityResult
                        }
                        when (val code = parseScannedDeviceCode(raw)) {
                            is ScannedDeviceCode.Instrument -> {
                                if (tboxOnlyScan) {
                                    pendingTboxScanConsumer = null
                                    tboxOnlyScan = false
                                    showInfoPrompt("无法添加此设备", "当前入口只能绑定 TBOX。")
                                    return@rememberLauncherForActivityResult
                                }
                                val readiness = activity.buildPairingReadinessCheck()
                                if (!readiness.ready) {
                                    pendingPairingPayload = code.payload
                                    activity.showPairingReadinessPrompt(
                                        check = readiness,
                                        onRequestPermissions = requestPairingPermissions,
                                        onRequestBluetooth = requestBluetoothEnable
                                    )
                                } else {
                                    pendingPairingPayload = null
                                    startInstrumentPairing(code.payload)
                                }
                            }
                            is ScannedDeviceCode.Tbox -> {
                                if (instrumentOnlyScan) {
                                    pendingInstrumentScanConsumer = null
                                    instrumentOnlyScan = false
                                    showInfoPrompt("无法添加此设备", "当前入口只能绑定投屏仪表。")
                                    return@rememberLauncherForActivityResult
                                }
                                if (!SettingsStore.getLocalAccountState(context).loggedIn) {
                                    showInfoPrompt(
                                        title = "请先登录",
                                        message = "绑定 TBOX 前需要先注册或登录账号。"
                                    )
                                    pendingTboxScanConsumer = null
                                    pendingInstrumentScanConsumer = null
                                    tboxOnlyScan = false
                                    instrumentOnlyScan = false
                                } else {
                                    when (code.identifier.type) {
                                        TboxIdentifierType.IMEI -> mainScope.launch {
                                            activity.showPrompt(
                                                AppPromptState(
                                                    title = "正在绑定 TBOX",
                                                    message = "正在绑定 TBOX，请稍候…",
                                                    tone = AppPromptTone.Info,
                                                )
                                            )
                                            val pairingResult = tboxPairingAdapter.pair(
                                                TboxIdentifier(TboxIdentifierType.IMEI, code.identifier.value)
                                            )
                                            when (pairingResult) {
                                                is DevicePairingResult.Success,
                                                is DevicePairingResult.AlreadyPaired -> {
                                                    activity.dismissPrompt()
                                                    pendingTboxScanConsumer?.invoke(code.identifier.value)
                                                }
                                                is DevicePairingResult.Failed -> showInfoPrompt(
                                                    title = "TBOX 绑定失败",
                                                    message = pairingResult.error.message,
                                                )
                                                DevicePairingResult.Cancelled -> activity.dismissPrompt()
                                            }
                                            pendingTboxScanConsumer = null
                                            pendingInstrumentScanConsumer = null
                                            tboxOnlyScan = false
                                            instrumentOnlyScan = false
                                        }
                                        TboxIdentifierType.SN -> showInfoPrompt("无法添加此设备", "当前版本仅支持使用 IMEI 绑定 TBOX。")
                                    }
                                }
                            }
                            ScannedDeviceCode.Unknown -> {
                                pendingTboxScanConsumer = null
                                pendingInstrumentScanConsumer = null
                                tboxOnlyScan = false
                                instrumentOnlyScan = false
                            }
                        }
                    }
                    val otaFileLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocument()
                    ) { uri ->
                        if (uri == null) {
                            return@rememberLauncherForActivityResult
                        }
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        OtaUpdateCoordinator.selectFile(context, uri)
                    }
                    val cameraPermissionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestPermission()
                    ) { granted ->
                        permissionRefreshTick.value += 1
                        if (granted) {
                            scanLauncher.launch(
                                buildPairingScanOptions(
                                    context.getString(R.string.device_scan_prompt),
                                    tboxOnly = tboxOnlyScan,
                                    instrumentOnly = instrumentOnlyScan,
                                )
                            )
                        } else {
                            showCameraPermissionPrompt(onRequest = requestCameraPermission)
                        }
                    }
                    val launchUnifiedDeviceScanner: ((InstrumentPairingCode) -> Unit) -> Unit = { onPaired ->
                        tboxOnlyScan = false
                        instrumentOnlyScan = false
                        pendingTboxScanConsumer = null
                        pendingInstrumentScanConsumer = onPaired
                        val hasCameraPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasCameraPermission) {
                            scanLauncher.launch(
                                buildPairingScanOptions(
                                    context.getString(R.string.device_scan_prompt),
                                )
                            )
                        } else {
                            showCameraPermissionPrompt(onRequest = requestCameraPermission)
                        }
                    }
                    val launchVehicleTboxScanner: ((String) -> Unit) -> Unit = { onPaired ->
                        tboxOnlyScan = true
                        instrumentOnlyScan = false
                        pendingTboxScanConsumer = onPaired
                        pendingInstrumentScanConsumer = null
                        val hasCameraPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasCameraPermission) {
                            scanLauncher.launch(
                                buildPairingScanOptions(
                                    prompt = "扫描当前车辆要绑定的 TBOX 设备码",
                                    tboxOnly = true,
                                )
                            )
                        } else {
                            showCameraPermissionPrompt(onRequest = requestCameraPermission)
                        }
                    }
                    val launchVehicleInstrumentScanner: ((InstrumentPairingCode) -> Unit) -> Unit = { onPaired ->
                        tboxOnlyScan = false
                        instrumentOnlyScan = true
                        pendingTboxScanConsumer = null
                        pendingInstrumentScanConsumer = onPaired
                        val hasCameraPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasCameraPermission) {
                            scanLauncher.launch(
                                buildPairingScanOptions(
                                    prompt = "扫描当前车辆要绑定的投屏仪表二维码",
                                    instrumentOnly = true,
                                )
                            )
                        } else {
                            showCameraPermissionPrompt(onRequest = requestCameraPermission)
                        }
                    }
                    val launchVehicleModuleScanner: ((String) -> Unit, (InstrumentPairingCode) -> Unit) -> Unit = { onTboxPaired, onInstrumentPaired ->
                        // This uses the same type-detecting scanner as the add-device
                        // flow, but both consumers attach only to the already selected
                        // vehicle. It never opens or creates a vehicle container.
                        tboxOnlyScan = false
                        instrumentOnlyScan = false
                        pendingTboxScanConsumer = onTboxPaired
                        pendingInstrumentScanConsumer = onInstrumentPaired
                        val hasCameraPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasCameraPermission) {
                            scanLauncher.launch(
                                buildPairingScanOptions(
                                    prompt = "扫描当前车辆要添加的 TBOX 或投屏仪表二维码",
                                )
                            )
                        } else {
                            showCameraPermissionPrompt(onRequest = requestCameraPermission)
                        }
                    }
                    requestNotificationPermission = {
                        pendingScreenCaptureEnable = true
                        markPermissionsRequested(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    requestPairingPermissions = { permissions ->
                        val request = permissions.toTypedArray()
                        markPermissionsRequested(request)
                        pairingPermissionLauncher.launch(request)
                    }
                    requestCameraPermission = {
                        markPermissionsRequested(arrayOf(Manifest.permission.CAMERA))
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                    requestBluetoothEnable = {
                        activity.launchIntentSafely(
                            Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),
                            fallback = { activity.openBluetoothSettings() },
                            launcher = { bluetoothEnableLauncher.launch(it) }
                        )
                    }
                    fun startBikeLockPairingFlow(onBonded: (BikeLockDevice) -> Unit) {
                        val missing = activity.missingBikeLockRuntimePermissions()
                        if (missing.isNotEmpty()) {
                            activity.showPrompt(
                                AppPromptState(
                                    title = "需要蓝牙权限",
                                    message = "请允许附近设备权限，才能检测系统已配对的蓝牙车锁。",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "允许",
                                    dismissLabel = "取消",
                                    onConfirm = {
                                        resumeBikeLockPairingFlow = true
                                        pendingBikeLockPairingCompletion = onBonded
                                        requestPairingPermissions?.invoke(missing)
                                    }
                                )
                            )
                        } else {
                            val adapter = runCatching {
                                activity.getSystemService(BluetoothManager::class.java)?.adapter
                            }.getOrNull()
                            if (adapter == null) {
                                activity.showPrompt(
                                    AppPromptState(
                                        title = "蓝牙不可用",
                                        message = "当前设备没有可用的蓝牙功能。",
                                        tone = AppPromptTone.Warning
                                    )
                                )
                            } else if (!adapter.isEnabled) {
                                activity.showPrompt(
                                    AppPromptState(
                                        title = "开启蓝牙",
                                        message = "请先开启系统蓝牙，再检测已配对的蓝牙车锁。",
                                        tone = AppPromptTone.Warning,
                                        confirmLabel = "打开蓝牙",
                                        dismissLabel = "取消",
                                        onConfirm = {
                                            resumeBikeLockPairingFlow = true
                                            pendingBikeLockPairingCompletion = onBonded
                                            requestBluetoothEnable?.invoke()
                                        }
                                    )
                                )
                            } else {
                                resumeBikeLockPairingFlow = false
                                pendingBikeLockPairingCompletion = null
                                // 旧车先静默录入车库；随后无论是否发现旧车，都继续新车的应用内配对流程。
                                FormalDeviceModules.syncBondedLocks()
                                activity.startBikeLockPairingSheet(onBonded)
                            }
                        }
                    }
                    val startBikeLockScan: () -> Unit = {
                        startBikeLockPairingFlow(activity::offerSystemBikeLockForAdding)
                    }
                    val startVehicleBikeLockPairing: ((BikeLockDevice) -> Unit) -> Unit = { onBonded ->
                        startBikeLockPairingFlow(onBonded)
                    }
                    var mapInitialized by remember { mutableStateOf(false) }
                    var locationListenerSet by remember { mutableStateOf(false) }
                    var lastLocation by remember { mutableStateOf<Location?>(null) }

                    val locationMapType = if (darkModeEnabled) {
                        AMap.MAP_TYPE_NIGHT
                    } else {
                        AMap.MAP_TYPE_NORMAL
                    }
                    val naviMapType = if (darkModeEnabled) {
                        RideNaviDisplayState.MAP_TYPE_NIGHT
                    } else {
                        RideNaviDisplayState.MAP_TYPE_DAY
                    }

                    var searchKeyword by rememberSaveable { mutableStateOf("") }
                    var searchResults by remember { mutableStateOf(emptyList<SearchResultItem>()) }
                    var searchError by remember { mutableStateOf<String?>(null) }
                    var searching by remember { mutableStateOf(false) }
                    var searchPerformed by remember { mutableStateOf(false) }
                    var selectedDestination by remember { mutableStateOf<SearchResultItem?>(null) }
                    var suppressNextSearch by remember { mutableStateOf(false) }
                    var phoneNavigationVisible by rememberSaveable { mutableStateOf(false) }
                    val permissionVersion = permissionRefreshTick.value
                    val deviceReadyForSecondaryDisplay =
                        pairingState.status == PairingStatus.DeviceReady &&
                            pairingState.discoveredIp != null
                    val secondaryDisplayTargetIp = pairingState.discoveredIp ?: castTargetIp
                    val secondaryDisplayTargetPort =
                        if (deviceReadyForSecondaryDisplay) {
                            SettingsStore.normalizeCastTargetPort(
                                pairingState.discoveredPort,
                                castTransport
                            ).toString()
                        } else {
                            castTargetPort
                        }
                    val hasPhoneNavigationSession = sessionRunning && rideNaviState.destination != null
                    val preferSecondaryNavigation =
                        deviceReadyForSecondaryDisplay &&
                            (secondaryCastRequested || castEnabled || sessionRunning)
                    val showPhoneNavigationControl = hasPhoneNavigationSession && phoneNavigationVisible
                    val permissionItems = remember(permissionVersion, hasLocationPermission) {
                        activity.buildManagedPermissionItems()
                    }
                    // 始终订阅最新预览帧，避免副屏控制弹窗打开时错过首帧而长期停留在占位文案。
                    val previewJpegState = ScreencastSession.previewJpeg.collectAsState()
                    val previewJpeg = previewJpegState.value
                    val previewImage by produceState<ImageBitmap?>(
                        initialValue = null,
                        key1 = previewJpeg
                    ) {
                        // 仪表控制页使用底部弹窗承载，不能再依赖手机控制页显隐状态；
                        // 否则弹窗打开时会错误地清空已收到的副屏预览帧。
                        if (previewJpeg == null) {
                            value = null
                            return@produceState
                        }
                        val bytes = previewJpeg
                        value = withContext(Dispatchers.Default) {
                            bytes?.let {
                                BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
                            }
                        }
                    }
                    LaunchedEffect(sessionRunning) {
                        if (sessionRunning) {
                            secondaryCastRequested = true
                        }
                    }
                    LaunchedEffect(hasPhoneNavigationSession) {
                        if (!hasPhoneNavigationSession) {
                            phoneNavigationVisible = false
                        } else {
                            phoneNavigationVisible = true
                        }
                    }
                    LaunchedEffect(showPhoneNavigationControl) {
                        if (!showPhoneNavigationControl) {
                            lastLocation?.let { location ->
                                mapView.map.myLocationStyle = MyLocationStyle().apply {
                                    myLocationType(MyLocationStyle.LOCATION_TYPE_FOLLOW)
                                }
                                mapView.map.animateCamera(
                                    CameraUpdateFactory.newLatLngZoom(
                                        LatLng(location.latitude, location.longitude),
                                        16f
                                    )
                                )
                            }
                        }
                    }

                    LaunchedEffect(darkModeEnabled) {
                        if (applyingRemoteTheme) {
                            applyingRemoteTheme = false
                            SettingsStore.setRemoteThemeMode(context, remoteThemeMode, darkModeEnabled)
                        } else if (!darkModeEffectInitialized) {
                            darkModeEffectInitialized = true
                            SettingsStore.setRemoteThemeMode(context, remoteThemeMode, darkModeEnabled)
                        } else {
                            val targetTheme = if (darkModeEnabled) {
                                RemoteThemeMode.Night
                            } else {
                                RemoteThemeMode.Day
                            }
                            remoteThemeMode = targetTheme
                            SettingsStore.setRemoteThemeMode(context, targetTheme, darkModeEnabled)
                            FormalDeviceModules.sendInstrumentThemeMode(
                                targetTheme,
                                darkModeEnabled,
                                secondaryDisplayTargetIp
                            )
                        }
                        mapView.map.mapType = locationMapType
                        RideNaviSession.updateDisplayState(
                            RideNaviDisplayState(mapType = naviMapType)
                        )
                    }

                    LaunchedEffect(pairingState.remoteThemeStatus) {
                        val status = pairingState.remoteThemeStatus
                        if (status.lastUpdatedAtMillis == 0L) {
                            return@LaunchedEffect
                        }
                        remoteThemeMode = status.theme
                        SettingsStore.setRemoteThemeMode(context, status.theme, status.effectiveNight)
                        if (darkModeEnabled != status.effectiveNight) {
                            applyingRemoteTheme = true
                            darkModeEnabled = status.effectiveNight
                        } else {
                            mapView.map.mapType = locationMapType
                            RideNaviSession.updateDisplayState(
                                RideNaviDisplayState(mapType = naviMapType)
                            )
                        }
                    }

                    LaunchedEffect(pairingState.remoteMapZoomStatus) {
                        val status = pairingState.remoteMapZoomStatus
                        if (status.lastUpdatedAtMillis == 0L) {
                            return@LaunchedEffect
                        }
                        RideNaviSession.setZoom(status.zoomX10 / 10f)
                    }

                    LaunchedEffect(pairingState.remoteMapZoomCommand) {
                        val command = pairingState.remoteMapZoomCommand
                        if (command.lastUpdatedAtMillis == 0L) {
                            return@LaunchedEffect
                        }
                        val currentZoom = RideNaviSession.displayState.value.zoom
                            ?: RideNaviSession.DEFAULT_NAVI_ZOOM
                        val nextZoom = currentZoom + command.deltaX10 / 10f
                        RideNaviSession.setZoom(nextZoom)
                        val appliedZoom = RideNaviSession.displayState.value.zoom ?: nextZoom
                        FormalDeviceModules.notifyInstrumentMapZoom(
                            zoom = appliedZoom,
                            owner = "esp32",
                            fallbackTargetIp = secondaryDisplayTargetIp
                        )
                    }

                    LaunchedEffect(pairingState.status, pairingState.discoveredIp) {
                        if (pairingState.status == PairingStatus.DeviceReady &&
                            pairingState.discoveredIp != null
                        ) {
                            PhoneStatusCoordinator.initialize(context)
                            PhoneStatusCoordinator.refreshAndSend("device_ready", force = true)
                        }
                    }

                    LaunchedEffect(bikeLockState.status, bikeLockState.error) {
                        if (bikeLockState.status == BikeLockStatus.Failed) {
                            activity.showPrompt(
                                AppPromptState(
                                    title = "蓝牙车锁连接失败",
                                    message = bikeLockState.error ?: "请确认车锁已配对并处于可连接状态。",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "知道了"
                                )
                            )
                        }
                    }

                    LaunchedEffect(
                        secondaryDisplayTargetIp,
                        secondaryDisplayTargetPort,
                        castTransport,
                        castEnabled,
                        secondaryCastRequested,
                        sessionRunning,
                        pairingState.status
                    ) {
                        val targetIp = secondaryDisplayTargetIp.trim()
                        val targetPort = SettingsStore.normalizeCastTargetPort(
                            parsePort(secondaryDisplayTargetPort) ?: ScreencastProtocol.UDP_DATA_PORT,
                            castTransport
                        )
                        if (!isValidIpv4(targetIp) ||
                            !(castEnabled || secondaryCastRequested || sessionRunning) ||
                            pairingState.status == PairingStatus.DeviceReady
                        ) {
                            return@LaunchedEffect
                        }
                        while (true) {
                            FormalDeviceModules.probeInstrument(
                                context = context,
                                targetIp = targetIp,
                                streamPort = targetPort
                            )
                            delay(1500L)
                        }
                    }

                    LaunchedEffect(Unit) {
                        AppUpdateCoordinator.checkForUpdate(context)
                    }

                    LaunchedEffect(Unit) {
                        PhoneStatusCoordinator.initialize(context)
                        FormalDeviceModules.ensureInstrumentLoaded(context)
                        delay(600)
                        val readiness = activity.buildPairingReadinessCheck()
                        if (!readiness.ready) {
                            // Permissions are requested when a selected vehicle
                            // actually owns an instrument; do not start a global
                            // remembered-device recovery here.
                            pendingStartupAutoProvision = false
                        } else {
                            // Formal vehicle activation is owned by the garage and
                            // targets the selected vehicle explicitly.
                            pendingStartupAutoProvision = false
                        }
                    }

                    LaunchedEffect(permissionVersion) {
                        if (permissionVersion <= 0) {
                            return@LaunchedEffect
                        }
                        continuePendingPairingIfReady()
                        if (activity.missingBikeLockRuntimePermissions().isEmpty()) {
                            val adapter = activity.getSystemService(BluetoothManager::class.java)?.adapter
                            if (resumeBikeLockPairingFlow && adapter?.isEnabled == true) {
                                resumeBikeLockPairingFlow = false
                                val completion = pendingBikeLockPairingCompletion
                                    ?: activity::offerSystemBikeLockForAdding
                                pendingBikeLockPairingCompletion = null
                                startBikeLockPairingFlow(completion)
                            }
                        }
                    }

                    LaunchedEffect(Unit) {
                        // Detect permissions or system switches being disabled while the app is running.
                        delay(1200L)
                        while (true) {
                            val warning = activity.buildRuntimeRequirementWarning()
                            if (warning == null) {
                                handledRuntimeRequirementKey = ""
                                val networkMissing = !activity.hasValidatedNetwork()
                                if (networkMissing && !handledNetworkUnavailableKey && promptState.value == null) {
                                    handledNetworkUnavailableKey = true
                                    activity.showInfoPrompt(
                                        title = "网络不可用",
                                        message = "当前没有可用网络，车辆同步和云端功能可能暂时无法使用。",
                                        tone = AppPromptTone.Warning,
                                    )
                                } else if (!networkMissing) {
                                    handledNetworkUnavailableKey = false
                                }
                            } else {
                                val warningKey = "${warning.action}|${warning.title}"
                                if (warningKey != handledRuntimeRequirementKey && promptState.value == null) {
                                    handledRuntimeRequirementKey = warningKey
                                    activity.showPairingReadinessPrompt(
                                        check = warning,
                                        onRequestPermissions = requestPairingPermissions,
                                        onRequestBluetooth = requestBluetoothEnable
                                    )
                                }
                            }
                            delay(1000L)
                        }
                    }

                    LaunchedEffect(
                        pairingState.status,
                        pairingState.errorDetail,
                        pairingState.phaseDetail
                    ) {
                        if (pairingState.status != PairingStatus.Error) {
                            handledPairingFailurePromptKey = ""
                            return@LaunchedEffect
                        }
                        val failurePromptKey = listOf(
                            pairingState.status.name,
                            pairingState.errorDetail.orEmpty(),
                            pairingState.phaseDetail.orEmpty()
                        ).joinToString("|")
                        if (failurePromptKey == handledPairingFailurePromptKey) {
                            return@LaunchedEffect
                        }
                        if (!ENABLE_PAIRING_FAILURE_ERROR_PROMPTS) {
                            handledPairingFailurePromptKey = failurePromptKey
                            return@LaunchedEffect
                        }
                        if (activity.shouldDiagnosePairingReadinessFailure(pairingState.errorDetail)) {
                            val readiness = activity.buildPairingReadinessCheck()
                            if (!readiness.ready) {
                                handledPairingFailurePromptKey = failurePromptKey
                                if (pendingPairingPayload == null) {
                                    pendingPairingPayload = payloadFromPairingState()
                                }
                                activity.showPairingReadinessPrompt(
                                    check = readiness,
                                    onRequestPermissions = requestPairingPermissions,
                                    onRequestBluetooth = requestBluetoothEnable
                                )
                                return@LaunchedEffect
                            }
                        }
                        val advice = activity.buildPairingFailureAdvice(
                            errorDetail = pairingState.errorDetail,
                            phaseDetail = pairingState.phaseDetail
                        ) ?: return@LaunchedEffect
                        handledPairingFailurePromptKey = failurePromptKey
                        activity.showPairingFailurePrompt(
                            advice = advice,
                            onRequestBluetooth = requestBluetoothEnable
                        )
                    }

                    LaunchedEffect(pairingState.discoveryGeneration) {
                        if (pairingState.discoveryGeneration <= 0L) {
                            return@LaunchedEffect
                        }
                        val discoveredIp = pairingState.discoveredIp ?: return@LaunchedEffect
                        val discoveredPort = SettingsStore.normalizeCastTargetPort(
                            pairingState.discoveredPort,
                            castTransport
                        )
                        castTargetIp = discoveredIp
                        castTargetPort = discoveredPort.toString()
                        SettingsStore.setCastTargetIp(context, discoveredIp)
                        SettingsStore.setCastTargetPort(context, discoveredPort)
                        SettingsStore.setCastEnabled(context, true)
                        secondaryCastRequested = true
                        castEnabled = true
                        if (ENABLE_PAIRING_CONNECTED_PROMPTS && promptState.value == null) {
                            showPrompt(
                                AppPromptState(
                                    title = "设备已连接",
                                    message = getString(R.string.pairing_device_connected, discoveredIp),
                                    tone = AppPromptTone.Success,
                                    confirmLabel = "",
                                    autoDismissMillis = 1600L
                                )
                            )
                        }
                        FormalDeviceModules.requestInstrumentThemeStatus(secondaryDisplayTargetIp)
                        delay(600L)
                        val firmwareState = FormalDeviceModules.instrumentState.value
                        RemoteOtaUpdateCoordinator.checkForUpdate(
                            context = context,
                            currentBuild = firmwareState.deviceFirmwareBuild,
                            currentVersion = firmwareState.deviceFirmwareVersion
                        )
                    }

                    LaunchedEffect(remoteOtaState.promptId, remoteOtaState.promptType) {
                        val promptType = remoteOtaState.promptType ?: return@LaunchedEffect
                        val promptId = remoteOtaState.promptId
                        if (promptId == 0L || promptId == handledRemoteOtaPromptId) {
                            return@LaunchedEffect
                        }
                        handledRemoteOtaPromptId = promptId

                        when (promptType) {
                            RemoteOtaPromptType.UpdateReady -> {
                                val manifest = remoteOtaState.manifest
                                val notes = manifest?.releaseNotes.orEmpty()
                                val noteText = if (notes.isNotEmpty()) {
                                    notes.joinToString(separator = "\n") { "· $it" }
                                } else {
                                    "· 优化仪表固件稳定性"
                                }
                                val versionText = manifest?.version?.takeIf { it.isNotBlank() }?.let {
                                    "版本 $it\n"
                                }.orEmpty()
                                showPrompt(
                                    AppPromptState(
                                        title = "检测到仪表软件更新",
                                        message = "${versionText}本次优化项目：\n$noteText",
                                        tone = AppPromptTone.Info,
                                        confirmLabel = "立即升级",
                                        dismissLabel = "稍后",
                                        onConfirm = {
                                            RemoteOtaUpdateCoordinator.dismissPrompt()
                                            if (!FormalDeviceModules.sendInstrumentDisplayMode(RemoteDisplayMode.Ota)) {
                                                RemoteOtaUpdateCoordinator.reportUpgradeError(
                                                    "未发现投屏仪表。请先完成设备连接，再重试仪表 OTA 升级。"
                                                )
                                            } else {
                                                mainScope.launch {
                                                    delay(1200)
                                                    RemoteOtaUpdateCoordinator.beginConfirmedUpdate(
                                                        context = context,
                                                         targetIp = FormalDeviceModules.instrumentState.value.discoveredIp
                                                    )
                                                }
                                            }
                                        },
                                        onDismiss = {
                                            RemoteOtaUpdateCoordinator.dismissPrompt()
                                        }
                                    )
                                )
                            }
                            RemoteOtaPromptType.ManualOtaModeRequired -> {
                                showPrompt(
                                    AppPromptState(
                                        title = "请打开仪表 OTA 模式",
                                        message = remoteOtaState.errorDetail
                                            ?: "未检测到仪表 OTA 服务。请在仪表端手动进入 OTA 模式后，再点击继续升级。",
                                        tone = AppPromptTone.Warning,
                                        confirmLabel = "继续检测",
                                        dismissLabel = "稍后",
                                        onConfirm = {
                                            RemoteOtaUpdateCoordinator.dismissPrompt()
                                            RemoteOtaUpdateCoordinator.beginConfirmedUpdate(
                                                context = context,
                                                 targetIp = FormalDeviceModules.instrumentState.value.discoveredIp
                                            )
                                        },
                                        onDismiss = {
                                            RemoteOtaUpdateCoordinator.dismissPrompt()
                                        }
                                    )
                                )
                            }
                            RemoteOtaPromptType.Error -> {
                                showPrompt(
                                    AppPromptState(
                                        title = remoteOtaState.statusText,
                                        message = remoteOtaState.errorDetail ?: "远程 OTA 暂时不可用。",
                                        tone = AppPromptTone.Warning,
                                        onDismiss = {
                                            RemoteOtaUpdateCoordinator.dismissPrompt()
                                        }
                                    )
                                )
                            }
                        }
                    }

                    LaunchedEffect(
                        castEnabled,
                        deviceReadyForSecondaryDisplay,
                        secondaryDisplayTargetIp,
                        secondaryDisplayTargetPort,
                        castJpegQuality,
                        castResolutionPercent,
                        castGrayscale,
                        castRoiEnabled,
                        castRoiBlockW,
                        castRoiBlockH,
                        castPosterizeStep,
                        castContrastPercent,
                        castSaturationPercent,
                        castSharpenPercent,
                        castTransport,
                        permissionVersion,
                        screenCaptureToken,
                        sessionRunning
                    ) {
                        if (!castEnabled) {
                            ScreenCaptureService.stop(context)
                            return@LaunchedEffect
                        }
                        if (!deviceReadyForSecondaryDisplay) {
                            return@LaunchedEffect
                        }
                        if (!ensureNotificationPermission()) {
                            return@LaunchedEffect
                        }
                        val config = buildScreencastConfig(
                            secondaryDisplayTargetIp,
                            secondaryDisplayTargetPort,
                            castJpegQuality,
                            castResolutionPercent,
                            castGrayscale,
                            castRoiEnabled,
                            castRoiBlockW,
                            castRoiBlockH,
                            castPosterizeStep,
                            castContrastPercent,
                            castSaturationPercent,
                            castSharpenPercent,
                            castTransport
                        )
                        if (config == null) {
                            showInfoPrompt(
                                title = "投屏配置不可用",
                                message = context.getString(R.string.cast_config_invalid)
                            )
                            castEnabled = false
                            SettingsStore.setCastEnabled(context, false)
                            ScreenCaptureService.stop(context)
                            return@LaunchedEffect
                        }
                        if (sessionRunning) {
                            ScreenCaptureService.updateConfig(context, config)
                            return@LaunchedEffect
                        }
                        if (config.captureMode == CaptureMode.SECONDARY_NAV_DISPLAY) {
                            secondaryCastRequested = true
                            ScreenCaptureService.start(context, config)
                            return@LaunchedEffect
                        }
                        if (screenCaptureToken == null) {
                            if (!screenCaptureRequested) {
                                screenCaptureRequested = true
                                screenCaptureLauncher.launch(
                                    projectionManager.createScreenCaptureIntent()
                                )
                            }
                            return@LaunchedEffect
                        }
                        ScreenCaptureService.start(context, screenCaptureToken!!, config)
                    }

                    LaunchedEffect(searchKeyword) {
                        val keyword = searchKeyword.trim()
                        if (keyword.isEmpty()) {
                            activity.searchRequestId++
                            searchResults = emptyList()
                            searchError = null
                            searching = false
                            searchPerformed = false
                            selectedDestination = null
                            return@LaunchedEffect
                        }
                        if (suppressNextSearch) {
                            activity.searchRequestId++
                            suppressNextSearch = false
                            searchResults = emptyList()
                            searchError = null
                            searching = false
                            searchPerformed = false
                            return@LaunchedEffect
                        }
                        delay(300)
                        val requestId = ++activity.searchRequestId
                        searchPerformed = true
                        searching = true
                        searchResults = emptyList()
                        searchError = null
                        activity.performPoiSearch(
                            keyword = keyword,
                            onResult = onResult@{ results ->
                                if (requestId != activity.searchRequestId) return@onResult
                                searching = false
                                searchResults = results
                                searchError = null
                            },
                            onError = onError@{ error ->
                                if (requestId != activity.searchRequestId) return@onError
                                searching = false
                                searchResults = emptyList()
                                searchError = error
                            }
                        )
                    }
                    GtHtmlReplicaApp(
                        darkMode = darkModeEnabled,
                        onDarkModeChange = { darkModeEnabled = it },
                        mapContent = {
                            if (!showPhoneNavigationControl) {
                                AndroidView(
                                    factory = { mapView },
                                    modifier = Modifier.fillMaxSize(),
                                    update = { view ->
                                        val map = view.map
                                        if (!mapInitialized) {
                                            mapInitialized = true
                                            map.uiSettings.isZoomControlsEnabled = false
                                            map.uiSettings.isMyLocationButtonEnabled = false
                                            val style = MyLocationStyle().apply {
                                                myLocationType(MyLocationStyle.LOCATION_TYPE_FOLLOW)
                                            }
                                            map.myLocationStyle = style
                                            map.moveCamera(CameraUpdateFactory.zoomTo(16f))
                                        }
                                        map.mapType = locationMapType
                                        if (!locationListenerSet) {
                                            map.setOnMyLocationChangeListener { location ->
                                                lastLocation = location
                                            }
                                            locationListenerSet = true
                                        }
                                        map.isMyLocationEnabled = hasLocationPermission
                                    }
                                )
                            }
                        },
                        showPhoneNavigationControl = showPhoneNavigationControl,
                        previewImage = previewImage,
                        rideNaviState = rideNaviState,
                        statusText = buildRideNaviStatusText(context, rideNaviState),
                        routeOptions = rideNaviState.routeOptions,
                        selectedRouteId = rideNaviState.selectedRouteId,
                        searchKeyword = searchKeyword,
                        onSearchKeywordChange = {
                            suppressNextSearch = false
                            searchKeyword = it
                            selectedDestination = null
                        },
                        searchResults = searchResults,
                        searching = searching,
                        searchError = searchError,
                        searchPerformed = searchPerformed,
                        selectedDestination = selectedDestination,
                        onSelectResult = { result ->
                            activity.searchRequestId++
                            suppressNextSearch = true
                            selectedDestination = result
                            searchKeyword = result.name
                            searchResults = emptyList()
                            searchPerformed = false
                            searchError = null
                            searching = false
                        },
                        onRequestNavigation = requestNavigation@{
                            if (!hasLocationPermission) {
                                showLocationPermissionPrompt(
                                    onRequest = { activity.ensureLocationPermission() }
                                )
                                return@requestNavigation false
                            }
                            val destination = selectedDestination
                            if (destination == null) {
                                showInfoPrompt(
                                    title = "请选择目的地",
                                    message = context.getString(R.string.error_select_destination)
                                )
                                return@requestNavigation false
                            }
                            val started = activity.startRideNavigation(
                                destination = destination,
                                preferSecondaryOnly = preferSecondaryNavigation
                            )
                            if (started && preferSecondaryNavigation) {
                                // 复用同一个副屏会话重新算路时，hasPhoneNavigationSession 不会重新跳变；这里主动回到手机控制页。
                                phoneNavigationVisible = true
                            }
                            started
                        },
                        onRequestInstrumentNavigation = { destination ->
                            if (!hasLocationPermission) {
                                showLocationPermissionPrompt(
                                    onRequest = { activity.ensureLocationPermission() }
                                )
                                false
                            } else {
                                activity.startRideNavigation(
                                    destination = destination,
                                    // Vehicle-card navigation always belongs to
                                    // the paired instrument flow. It must keep
                                    // the user on the vehicle page and open its
                                    // in-app secondary-control sheet after route planning.
                                    preferSecondaryOnly = true
                                )
                            }
                        },
                        homePlace = savedHomePlace,
                        companyPlaces = savedCompanyPlaces,
                        frequentPlaces = savedFrequentPlaces,
                        onSaveHomePlace = { place ->
                            savedHomePlace = place
                            SettingsStore.setHomePlace(context, place)
                            showPrompt(
                                AppPromptState(
                                    title = "家的地点已保存",
                                    message = place.name,
                                    tone = AppPromptTone.Success,
                                    confirmLabel = "",
                                    autoDismissMillis = 1200L
                                )
                            )
                        },
                        onRemoveHomePlace = {
                            savedHomePlace = null
                            SettingsStore.setHomePlace(context, null)
                        },
                        onAddCompanyPlace = { place ->
                            val updated = savedCompanyPlaces.appendUniquePlace(place)
                            savedCompanyPlaces = updated
                            SettingsStore.setCompanyPlaces(context, updated)
                            showPrompt(
                                AppPromptState(
                                    title = "公司地点已加入列表",
                                    message = place.name,
                                    tone = AppPromptTone.Success,
                                    confirmLabel = "",
                                    autoDismissMillis = 1200L
                                )
                            )
                        },
                        onRemoveCompanyPlace = { place ->
                            val updated = savedCompanyPlaces.removePlace(place)
                            savedCompanyPlaces = updated
                            SettingsStore.setCompanyPlaces(context, updated)
                        },
                        onAddFrequentPlace = { place ->
                            val updated = savedFrequentPlaces.appendUniquePlace(place)
                            savedFrequentPlaces = updated
                            SettingsStore.setFrequentPlaces(context, updated)
                            showPrompt(
                                AppPromptState(
                                    title = "常去地点已加入列表",
                                    message = place.name,
                                    tone = AppPromptTone.Success,
                                    confirmLabel = "",
                                    autoDismissMillis = 1200L
                                )
                            )
                        },
                        onRemoveFrequentPlace = { place ->
                            val updated = savedFrequentPlaces.removePlace(place)
                            savedFrequentPlaces = updated
                            SettingsStore.setFrequentPlaces(context, updated)
                        },
                        onSearchSavedPlace = { keyword, onResult, onError ->
                            activity.performPoiSearch(keyword, onResult, onError)
                        },
                        onNavigateToSavedPlace = { destination ->
                            if (!hasLocationPermission) {
                                showLocationPermissionPrompt(
                                    onRequest = { activity.ensureLocationPermission() }
                                )
                                false
                            } else {
                                val started = activity.startRideNavigation(
                                    destination = destination,
                                    preferSecondaryOnly = preferSecondaryNavigation
                                )
                                if (started && preferSecondaryNavigation) {
                                    // 同上：收藏地点重新发起导航也必须显式恢复手机端副屏控制态。
                                    phoneNavigationVisible = true
                                }
                                started
                            }
                        },
                        onSelectRoute = { routeId ->
                            if (!RideNaviSession.selectRoute(routeId)) {
                                showInfoPrompt(
                                    title = "路线切换失败",
                                    message = context.getString(R.string.route_failed)
                                )
                            }
                        },
                        onStartNavigation = {
                            if (!activity.isInstrumentConnected()) {
                                showInfoPrompt(
                                    title = "请先连接仪表",
                                    message = "请靠近仪表并确认仪表已开机后再开始导航。",
                                    tone = AppPromptTone.Warning,
                                )
                            } else {
                                val started = RideNaviSession.startGpsNavigation()
                                if (!started) {
                                    showInfoPrompt(
                                        title = "暂时不能开始导航",
                                        message = context.getString(R.string.begin_navi_unavailable)
                                    )
                                } else {
                                    RideNaviSession.toggleCurrentThemeAfterNaviStart(
                                        context = context,
                                        targetNight = darkModeEnabled,
                                        reason = "mainGps"
                                    )
                                }
                            }
                        },
                        onSimulateClick = {
                            if (!activity.isInstrumentConnected()) {
                                showInfoPrompt(
                                    title = "请先连接仪表",
                                    message = "请靠近仪表并确认仪表已开机后再开始模拟导航。",
                                    tone = AppPromptTone.Warning,
                                )
                            } else {
                                val started = RideNaviSession.startSimulationNavigation()
                                if (!started) {
                                    showInfoPrompt(
                                        title = "暂时不能开始模拟",
                                        message = context.getString(R.string.simulate_route_unavailable)
                                    )
                                } else {
                                    RideNaviSession.toggleCurrentThemeAfterNaviStart(
                                        context = context,
                                        targetNight = darkModeEnabled,
                                        reason = "mainSimulation"
                                    )
                                }
                            }
                        },
                        onEndNavigation = {
                            RideNaviSession.endNavigation(stopGps = false)
                        },
                        navigationSessionAvailable = hasPhoneNavigationSession,
                        onHidePhoneNavigationControl = {
                            phoneNavigationVisible = false
                        },
                        onReenterPhoneNavigationControl = {
                            phoneNavigationVisible = true
                        },
                        isThreeDimensionalView = (rideDisplayState.tilt ?: 55) > 0,
                        zoomLevel = rideDisplayState.zoom ?: RideNaviSession.DEFAULT_NAVI_ZOOM,
                        onSetThreeDimensionalView = { enabled ->
                            RideNaviSession.setPerspectiveMode(enabled)
                        },
                        onZoomChange = { zoom ->
                            RideNaviSession.setZoom(zoom)
                            val appliedZoom = RideNaviSession.displayState.value.zoom ?: zoom
                            FormalDeviceModules.notifyInstrumentMapZoom(
                                zoom = appliedZoom,
                                owner = "phone",
                                fallbackTargetIp = secondaryDisplayTargetIp
                            )
                        },
                        lastLocation = lastLocation,
                        hasLocationPermission = hasLocationPermission,
                        showGpsInfo = showGpsInfo,
                        onShowGpsInfoChange = { enabled ->
                            showGpsInfo = enabled
                            SettingsStore.setShowGpsInfo(context, enabled)
                        },
                        pairingState = pairingState,
                        instrumentPairingProgressVisible = instrumentPairingProgressVisible,
                        bikeLockState = bikeLockState,
                        onStartPairingClick = launchUnifiedDeviceScanner,
                        onStartVehicleTboxPairing = launchVehicleTboxScanner,
                        onStartVehicleInstrumentPairing = launchVehicleInstrumentScanner,
                        onStartVehicleModulePairing = launchVehicleModuleScanner,
                        permissionItems = permissionItems,
                        onEnablePermission = { type ->
                            activity.requestManagedPermission(
                                type = type,
                                locationPermissionLauncher = {
                                    markPermissionsRequested(locationPermissions)
                                    locationPermissionLauncher.launch(locationPermissions)
                                },
                                cameraPermissionLauncher = {
                                    markPermissionsRequested(arrayOf(Manifest.permission.CAMERA))
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                                pairingPermissionLauncher = { permissions ->
                                    markPermissionsRequested(permissions)
                                    pairingPermissionLauncher.launch(permissions)
                                },
                                notificationPermissionLauncher = {
                                    markPermissionsRequested(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            )
                        },
                        onDisablePermission = { type ->
                            activity.confirmDisableManagedPermission(type)
                        },
                        otaUpdateState = otaUpdateState,
                        onSelectOtaFile = {
                            otaFileLauncher.launch(
                                arrayOf(
                                    "application/octet-stream",
                                    "application/macbinary",
                                    "application/x-binary",
                                    "*/*"
                                )
                            )
                        },
                        onUploadOtaFile = {
                            OtaUpdateCoordinator.upload(pairingState.discoveredIp)
                        },
                        advancedOptionsUnlocked = advancedOptionsUnlocked,
                        onUnlockAdvancedOptions = {
                            advancedOptionsUnlocked = true
                            SettingsStore.setAdvancedOptionsUnlocked(context, true)
                        },
                        streamModeSelected = streamModeSelected,
                        remoteDisplayModeSelection = remoteDisplayModeSelection,
                        remoteThemeMode = remoteThemeMode,
                        remoteThemeEffectiveNight = darkModeEnabled,
                        onSelectRemoteThemeMode = { mode ->
                            remoteThemeMode = mode
                            val effectiveNight = when (mode) {
                                RemoteThemeMode.Day -> false
                                RemoteThemeMode.Night -> true
                                RemoteThemeMode.Auto -> darkModeEnabled
                            }
                            SettingsStore.setRemoteThemeMode(context, mode, effectiveNight)
                            FormalDeviceModules.sendInstrumentThemeMode(
                                mode,
                                effectiveNight,
                                secondaryDisplayTargetIp
                            )
                            if (darkModeEnabled != effectiveNight) {
                                applyingRemoteTheme = true
                                darkModeEnabled = effectiveNight
                            }
                        },
                        onSelectStreamMode = {
                            streamModeSelected = true
                            SettingsStore.setStreamModeSelected(context, true)
                            SettingsStore.setCastEnabled(context, true)
                            secondaryCastRequested = true
                            castEnabled = true
                            remoteDisplayModeSelection = RemoteDisplayModeSelection.Stream
                        },
                        onSelectDashboardMode = {
                            streamModeSelected = false
                            SettingsStore.setStreamModeSelected(context, false)
                            remoteDisplayModeSelection = RemoteDisplayModeSelection.Dashboard
                        },
                        onSelectSettingsMode = {
                            showInfoPrompt(
                                title = "请使用仪表按键",
                                message = "手机端不再控制仪表显示模式，请使用投屏仪表物理按键切换设置界面。"
                            )
                        },
                        onSelectOtaMode = {
                            if (!FormalDeviceModules.sendInstrumentDisplayMode(RemoteDisplayMode.Ota)) {
                                showInfoPrompt(
                                    title = "设备未连接",
                                    message = context.getString(R.string.cast_mode_requires_device)
                                )
                            } else {
                                streamModeSelected = false
                                SettingsStore.setStreamModeSelected(context, false)
                                remoteDisplayModeSelection = RemoteDisplayModeSelection.Ota
                            }
                        },
                        castEnabled = castEnabled,
                        sessionRunning = sessionRunning,
                        sessionStats = sessionStats,
                        castJpegQuality = castJpegQuality,
                        onCastJpegQualityChange = { quality ->
                            val normalized = SettingsStore.normalizeCastJpegQuality(quality)
                            castJpegQuality = normalized
                            SettingsStore.setCastJpegQuality(context, normalized)
                        },
                        castResolutionPercent = castResolutionPercent,
                        onCastResolutionPercentChange = { percent ->
                            val stepped = SettingsStore.normalizeCastResolutionPercent(percent)
                            castResolutionPercent = stepped
                            SettingsStore.setCastResolutionPercent(context, stepped)
                        },
                        castGrayscale = castGrayscale,
                        onCastGrayscaleChange = { enabled ->
                            castGrayscale = enabled
                            SettingsStore.setCastGrayscale(context, enabled)
                        },
                        castTransport = castTransport,
                        onCastTransportChange = { mode ->
                            castTransport = mode
                            SettingsStore.setCastTransport(context, mode)
                            val normalizedPort = SettingsStore.normalizeCastTargetPort(
                                parsePort(castTargetPort) ?: pairingState.discoveredPort,
                                mode
                            )
                            castTargetPort = normalizedPort.toString()
                            SettingsStore.setCastTargetPort(context, normalizedPort)
                        },
                        castRoiEnabled = castRoiEnabled,
                        onCastRoiEnabledChange = {
                            castRoiEnabled = false
                            SettingsStore.setCastRoiEnabled(context, false)
                        },
                        castRoiBlockW = castRoiBlockW,
                        castRoiBlockH = castRoiBlockH,
                        onCastRoiBlockChange = { _, _ ->
                            castRoiBlockW = 16
                            castRoiBlockH = 16
                            SettingsStore.setCastRoiBlockWidth(context, 16)
                            SettingsStore.setCastRoiBlockHeight(context, 16)
                        },
                        castPosterizeStep = castPosterizeStep,
                        onCastPosterizeStepChange = { value ->
                            castPosterizeStep = value
                            SettingsStore.setCastPosterizeStep(context, value)
                        },
                        castContrastPercent = castContrastPercent,
                        onCastContrastPercentChange = { value ->
                            castContrastPercent = value
                            SettingsStore.setCastContrastPercent(context, value)
                        },
                        castSaturationPercent = castSaturationPercent,
                        onCastSaturationPercentChange = { value ->
                            castSaturationPercent = value
                            SettingsStore.setCastSaturationPercent(context, value)
                        },
                        castSharpenPercent = castSharpenPercent,
                        onCastSharpenPercentChange = { value ->
                            castSharpenPercent = value
                            SettingsStore.setCastSharpenPercent(context, value)
                        },
                        appUpdateState = appUpdateState,
                        onInstallAppUpdate = {
                            AppUpdateCoordinator.downloadOrInstall(context)
                        },
                        onStartBikeLockScan = startBikeLockScan,
                        onStartVehicleBikeLockPairing = startVehicleBikeLockPairing,
                        onStartTboxScan = { launchUnifiedDeviceScanner { } },
                        onConnectSavedBikeLock = { device -> FormalDeviceModules.connectSavedBikeLock(device) },
                        appPromptState = promptState.value,
                        onDismissAppPrompt = { dismissPrompt() },
                        onShowPrompt = { prompt -> showPrompt(prompt) }
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        hasLocationPermissionState.value = hasLocationPermission()
        permissionRefreshTick.value += 1
    }

    override fun onDestroy() {
        if (bikeLockBondReceiverRegistered) {
            runCatching { unregisterReceiver(bikeLockBondReceiver) }
            bikeLockBondReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun registerBikeLockBondReceiver() {
        if (bikeLockBondReceiverRegistered) return
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.registerReceiver(
                    this,
                    bikeLockBondReceiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED
                )
            } else {
                registerReceiver(bikeLockBondReceiver, filter)
            }
            bikeLockBondReceiverRegistered = true
        }
    }

    private fun offerSystemBikeLockForAdding(lock: BikeLockDevice) {
        awaitingBikeLockSystemPairing = false
        val saved = FormalDeviceModules.importBondedBikeLock(lock)
        if (saved != null) {
            // 配对流程完成后直接连接并写入车库，不再用可取消弹窗拦截旧车。
            FormalDeviceModules.connectSavedBikeLock(saved)
        }
    }

    private fun showBikeLockPairingSettingsFallback(message: String) {
        awaitingBikeLockSystemPairing = false
        pendingBikeLockBondAddress = null
        showPrompt(
            AppPromptState(
                title = "系统配对不可用",
                message = message,
                tone = AppPromptTone.Warning,
                confirmLabel = "打开蓝牙设置",
                dismissLabel = "取消",
                onConfirm = {
                    awaitingBikeLockSystemPairing = true
                    openBluetoothSettings()
                }
            )
        )
    }

    private fun startBikeLockPairingSheet(onBonded: (BikeLockDevice) -> Unit = ::offerSystemBikeLockForAdding) {
        if (isFinishing || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed)) return
        bikeLockPairingSheet?.dismiss()
        val sheet = BikeLockPairingBottomSheet(this) { device ->
            onBonded(device)
        }
        bikeLockPairingSheet = sheet
        sheet.setOnDismissListener {
            if (bikeLockPairingSheet === sheet) bikeLockPairingSheet = null
        }
        sheet.show()
    }

    private fun startSystemBikeLockPairing() {
        if (missingBikeLockRuntimePermissions().isNotEmpty()) {
            showPrompt(
                AppPromptState(
                    title = "需要蓝牙权限",
                    message = "请允许附近设备权限后再配对蓝牙车锁。",
                    tone = AppPromptTone.Warning
                )
            )
            return
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter?.isEnabled != true) {
            showPrompt(
                AppPromptState(
                    title = "请先开启蓝牙",
                    message = "开启系统蓝牙后再开始配对。",
                    tone = AppPromptTone.Warning,
                    confirmLabel = "打开蓝牙设置",
                    dismissLabel = "取消",
                    onConfirm = { openBluetoothSettings() }
                )
            )
            return
        }

        awaitingBikeLockSystemPairing = true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            showBikeLockPairingSettingsFallback("当前系统不支持应用内设备选择，请在蓝牙设置中完成配对。")
            return
        }

        val manager = getSystemService(CompanionDeviceManager::class.java)
        if (manager == null) {
            showBikeLockPairingSettingsFallback("当前手机无法打开应用内蓝牙设备选择器。")
            return
        }

        val requestBuilder = AssociationRequest.Builder()
            .addDeviceFilter(
                BluetoothDeviceFilter.Builder()
                    .setNamePattern(Pattern.compile("^(DEV|CAR|YAKA).*", Pattern.CASE_INSENSITIVE))
                    .build()
            )
        runCatching { ParcelUuid.fromString(BikeLockProtocol.SERVICE_UUID) }
            .getOrNull()
            ?.let { serviceUuid ->
                requestBuilder.addDeviceFilter(
                    BluetoothDeviceFilter.Builder()
                        .addServiceUuid(serviceUuid, null)
                        .build()
                )
            }
        val request = requestBuilder
            .setSingleDevice(true)
            .build()

        runCatching {
            manager.associate(
                request,
                object : CompanionDeviceManager.Callback() {
                    override fun onDeviceFound(chooserLauncher: android.content.IntentSender) {
                        runCatching {
                            bikeLockAssociationLauncher.launch(
                                IntentSenderRequest.Builder(chooserLauncher).build()
                            )
                        }.onFailure {
                            showBikeLockPairingSettingsFallback("系统设备选择器无法启动，请在蓝牙设置中完成配对。")
                        }
                    }

                    override fun onFailure(error: CharSequence?) {
                        showBikeLockPairingSettingsFallback(
                            error?.takeIf { it.isNotBlank() }?.toString()
                                ?: "系统未能打开蓝牙设备选择器。"
                        )
                    }
                },
                Handler(Looper.getMainLooper())
            )
        }.onFailure {
            showBikeLockPairingSettingsFallback("系统设备选择器启动失败，请在蓝牙设置中完成配对。")
        }
    }

    private fun offerNewlyBondedBikeLockIfAvailable() {
        if (missingBikeLockRuntimePermissions().isNotEmpty()) return
        FormalDeviceModules.syncBondedLocks()
    }

    private fun Intent.bluetoothDeviceExtra(key: String): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(key, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(key)
        }
    }

    internal fun openBluetoothSettings() =
        SystemSettingsLauncher.openBluetoothSettings(this)
    internal fun openLocationSettings() =
        SystemSettingsLauncher.openLocationSettings(this)
    internal fun openWirelessSettings() =
        SystemSettingsLauncher.openWirelessSettings(this)
    private fun launchIntentSafely(
        intent: Intent,
        fallback: (() -> Unit)? = null,
        launcher: ((Intent) -> Unit)? = null
    ) = SystemSettingsLauncher.launchIntentSafely(this, intent, fallback, launcher)
    private fun performPoiSearch(
        keyword: String,
        onResult: (List<SearchResultItem>) -> Unit,
        onError: (String) -> Unit
    ) {
        val trimmedKeyword = keyword.trim()
        if (trimmedKeyword.isEmpty()) {
            onError(getString(R.string.error_search_empty))
            return
        }

        val query = PoiSearch.Query(trimmedKeyword, "", "")
        query.pageSize = 20
        query.pageNum = 0
        val search = PoiSearch(this, query)
        search.setOnPoiSearchListener(object : PoiSearch.OnPoiSearchListener {
            override fun onPoiSearched(result: PoiResult?, rCode: Int) {
                runOnUiThread {
                    if (rCode != AMapException.CODE_AMAP_SUCCESS || result == null) {
                        onError(getString(R.string.error_search_failed, rCode))
                        return@runOnUiThread
                    }
                    val items = result.pois.orEmpty()
                    onResult(items.mapNotNull { it.toSearchResult() })
                }
            }

            override fun onPoiItemSearched(item: PoiItem?, rCode: Int) {
            }
        })
        search.searchPOIAsyn()
    }

    private fun startRideNavigation(
        destination: SearchResultItem,
        preferSecondaryOnly: Boolean = false
    ): Boolean {
        if (!isInstrumentConnected()) {
            showInfoPrompt(
                title = "请先连接仪表",
                message = "请靠近仪表并确认仪表已开机后再开始导航。",
                tone = AppPromptTone.Warning,
            )
            return false
        }
        if (preferSecondaryOnly) {
            val started = RideNaviSession.requestNavigation(
                context = applicationContext,
                destination = NaviLatLng(destination.lat, destination.lng),
                hasLocationPermission = hasLocationPermission(),
                requiredViewId = RideNaviPresentation.VIEW_ID
            )
            if (!started) {
                showInfoPrompt(
                    title = "导航初始化失败",
                    message = getString(R.string.navi_init_failed)
                )
            }
            return started
        }
        val intent = Intent(this, RideNaviActivity::class.java).apply {
            putExtra(RideNaviActivity.EXTRA_END_LAT, destination.lat)
            putExtra(RideNaviActivity.EXTRA_END_LNG, destination.lng)
        }
        startActivity(intent)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        return true
    }
}
