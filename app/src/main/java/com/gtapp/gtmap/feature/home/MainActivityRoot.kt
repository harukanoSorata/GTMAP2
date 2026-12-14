/*
 * UI/state root note:
 * This file owns Compose state and screen orchestration only. Business/device logic
 * lives in AppContainer, services and feature models. It is intentionally kept as a
 * single state host: mechanically splitting the state across composables would break
 * Compose state ownership. Do not extract further without introducing a real state holder.
 */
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
import android.location.LocationListener
import android.location.LocationManager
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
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
import androidx.core.view.WindowCompat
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
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.text.DateFormat
import java.util.Date
import java.util.regex.Pattern
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import com.gtapp.gtmap.screencast.*

@Composable
internal fun MainActivity.MainActivityRoot() {
    val host = this
    val initialRemoteThemeMode = SettingsStore.getRemoteThemeMode(host)
    var darkModeEnabled by rememberSaveable {
        mutableStateOf(
            when (initialRemoteThemeMode) {
                RemoteThemeMode.Day -> false
                RemoteThemeMode.Night -> true
                RemoteThemeMode.Auto -> SettingsStore.isDarkModeEnabled(host)
            }
        )
    }
    var remoteThemeMode by rememberSaveable {
        mutableStateOf(initialRemoteThemeMode)
    }
    GTMAPTheme(darkTheme = darkModeEnabled, dynamicColor = false) {
        Surface(modifier = Modifier.fillMaxSize()) {
            val context = host
            val activity = host
            val hasLocationPermission = hasLocationPermissionState.value
            val mapView = rememberMapViewWithLifecycle()
            val rootView = LocalView.current
            SideEffect {
                val controller = WindowCompat.getInsetsController(activity.window, rootView)
                controller.isAppearanceLightStatusBars = !darkModeEnabled
                controller.isAppearanceLightNavigationBars = !darkModeEnabled
            }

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
            val sessionRunning by ScreencastSession.running.collectAsStateWithLifecycle()
            val sessionStats by ScreencastSession.stats.collectAsStateWithLifecycle()
            val rideNaviState by RideNaviSession.uiState.collectAsStateWithLifecycle()
            val rideDisplayState by RideNaviSession.displayState.collectAsStateWithLifecycle()
            val pairingState by FormalDeviceModules.instrumentState.collectAsStateWithLifecycle()
            val bikeLockState by FormalDeviceModules.bikeLockState.collectAsStateWithLifecycle()
            val otaUpdateState by OtaUpdateCoordinator.state.collectAsStateWithLifecycle()
            val remoteOtaState by RemoteOtaUpdateCoordinator.state.collectAsStateWithLifecycle()
            val appUpdateState by AppUpdateCoordinator.state.collectAsStateWithLifecycle()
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
                        val result = runCatching {
                            withTimeoutOrNull(20_000L) {
                                instrumentPairingAdapter.pair(payload)
                            }
                        }.getOrNull()
                        when (result) {
                            null -> activity.showPrompt(
                                AppPromptState(
                                    title = "仪表配网超时",
                                    message = "配网超过 20 秒，请确认仪表已上电后重试。",
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "知道了",
                                )
                            )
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
                            showInfoPrompt("无法添加此设备", "当前入口只能绑定 4G/GPS 模块。")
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
                                message = "绑定 4G/GPS 模块 前需要先注册或登录账号。"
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
                                            title = "正在绑定 4G/GPS 模块",
                                            message = "正在绑定 4G/GPS 模块，请稍候…",
                                            tone = AppPromptTone.Info,
                                        )
                                    )
                                    val pairingResult = runCatching {
                                        withTimeoutOrNull(20_000L) {
                                            tboxPairingAdapter.pair(
                                                TboxIdentifier(TboxIdentifierType.IMEI, code.identifier.value)
                                            )
                                        }
                                    }.getOrNull()
                                    if (pairingResult == null) {
                                        activity.dismissPrompt()
                                        showInfoPrompt(
                                            title = "4G/GPS 模块 绑定超时",
                                            message = "配对超过 20 秒，请确认设备已上电后重试。",
                                        )
                                        pendingTboxScanConsumer = null
                                        pendingInstrumentScanConsumer = null
                                        tboxOnlyScan = false
                                        instrumentOnlyScan = false
                                        return@launch
                                    }
                                    when (pairingResult) {
                                        is DevicePairingResult.Success,
                                        is DevicePairingResult.AlreadyPaired -> {
                                            activity.dismissPrompt()
                                            pendingTboxScanConsumer?.invoke(code.identifier.value)
                                        }
                                        is DevicePairingResult.Failed -> showInfoPrompt(
                                            title = "4G/GPS 模块 绑定失败",
                                            message = pairingResult.error.message,
                                        )
                                        DevicePairingResult.Cancelled -> activity.dismissPrompt()
                                    }
                                    pendingTboxScanConsumer = null
                                    pendingInstrumentScanConsumer = null
                                    tboxOnlyScan = false
                                    instrumentOnlyScan = false
                                }
                                TboxIdentifierType.SN -> showInfoPrompt("无法添加此设备", "当前版本仅支持使用 IMEI 绑定 4G/GPS 模块。")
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
            // ACTION_OPEN_DOCUMENT with a SINGLE */* MIME opens the native MIUI
            // file manager. ACTION_GET_CONTENT opened Google DocumentsUI on
            // this ROM, which repeatedly relaunches in a 0/90/0 rotation loop.
            val otaFileLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri == null) {
                    return@rememberLauncherForActivityResult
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
                            prompt = "扫描当前车辆要绑定的 4G/GPS 模块 设备码",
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
                            prompt = "扫描当前车辆要添加的 4G/GPS 模块 或投屏仪表二维码",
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

            // The vehicle page has no AMap MyLocation listener of its own.
            // Start a lightweight system location feed once permission is granted
            // so “定位我的位置” is enabled outside the home map as well.
            DisposableEffect(hasLocationPermission, context) {
                if (!hasLocationPermission) {
                    return@DisposableEffect onDispose { }
                }
                val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                    ?: return@DisposableEffect onDispose { }
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        val previous = lastLocation
                        if (previous == null || location.time >= previous.time) {
                            lastLocation = location
                        }
                    }
                }
                val providers = listOf(
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                ).filter { provider ->
                    runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
                }
                providers.forEach { provider ->
                    runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
                        ?.let { known ->
                            val previous = lastLocation
                            if (previous == null || known.time >= previous.time) {
                                lastLocation = known
                            }
                        }
                    runCatching {
                        manager.requestLocationUpdates(
                            provider,
                            2_000L,
                            1f,
                            listener,
                            Looper.getMainLooper(),
                        )
                    }
                }
                onDispose {
                    runCatching { manager.removeUpdates(listener) }
                }
            }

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

            // 失败提示交给全局 errorPromptGate：重复出现 + 等 10 秒才弹，避免刚开 App 就弹窗。
            LaunchedEffect(bikeLockState.status, bikeLockState.error) {
                if (bikeLockState.status != BikeLockStatus.Failed) return@LaunchedEffect
                activity.showPrompt(
                    AppPromptState(
                        title = "蓝牙车锁连接失败",
                        message = bikeLockState.error ?: "请确认车锁已配对并处于可连接状态。",
                        tone = AppPromptTone.Warning,
                        confirmLabel = "知道了"
                    )
                )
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
            GtHtmlReplicaApp(GtHtmlReplicaArgs(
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
                onStopCastNavigation = {
                    // The container's "停止" button ends both cast navigation
                    // and the screencast transport.
                    RideNaviSession.endNavigation(stopGps = false)
                    castEnabled = false
                    SettingsStore.setCastEnabled(context, false)
                    ScreenCaptureService.stop(context)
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
                    otaFileLauncher.launch(arrayOf("*/*"))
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
            ))
        }
    }
}

@Composable
internal fun rememberMapViewWithLifecycle(): MapView {
    val context = androidx.compose.ui.platform.LocalContext.current
    val mapView = remember { MapView(context).apply { onCreate(null) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    return mapView
}

internal fun buildRideNaviStatusText(context: Context, state: RideNaviUiState): String {
    if (state.destination == null) {
        return context.getString(R.string.secondary_preview_waiting)
    }
    return when {
        !state.naviReady -> context.getString(R.string.route_preparing_engine)
        state.routeStatus == RideNaviRouteStatus.WaitingLocation ->
            context.getString(R.string.route_waiting_gps_fix)
        state.routeStatus == RideNaviRouteStatus.Planning ->
            context.getString(R.string.route_planning_multiple)
        state.routeStatus == RideNaviRouteStatus.Ready -> {
            val distanceKm = state.routeDistanceKm
            val timeMinutes = state.routeTimeMinutes
            if (distanceKm != null && timeMinutes != null) {
                if (state.requiredViewLoaded) {
                    context.getString(
                        R.string.route_ready,
                        String.format(Locale.US, "%.1f", distanceKm),
                        timeMinutes
                    )
                } else {
                    context.getString(
                        R.string.route_ready_wait_view,
                        String.format(Locale.US, "%.1f", distanceKm),
                        timeMinutes
                    )
                }
            } else {
                context.getString(R.string.route_preview_ready)
            }
        }
        state.routeStatus == RideNaviRouteStatus.Navigating -> {
            state.naviInfo?.currentRoadName
                ?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.route_navigating)
        }
        state.routeStatus == RideNaviRouteStatus.Failed -> context.getString(R.string.route_failed)
        else -> context.getString(R.string.secondary_preview_waiting)
    }
}

internal fun PoiItem.toSearchResult(): SearchResultItem? {
    val point = latLonPoint ?: return null
    return SearchResultItem(
        name = title.orEmpty(),
        address = snippet.orEmpty(),
        lat = point.latitude,
        lng = point.longitude
    )
}

data class SearchResultItem(
    val name: String,
    val address: String,
    val lat: Double,
    val lng: Double
)

internal fun List<SearchResultItem>.appendUniquePlace(item: SearchResultItem): List<SearchResultItem> {
    val existingIndex = indexOfFirst { it.matchesPlace(item) }
    return if (existingIndex >= 0) {
        toMutableList().apply { this[existingIndex] = item }
    } else {
        this + item
    }
}

internal fun List<SearchResultItem>.removePlace(item: SearchResultItem): List<SearchResultItem> {
    return filterNot { it.matchesPlace(item) }
}

internal fun SearchResultItem.matchesPlace(other: SearchResultItem): Boolean {
    return lat == other.lat &&
        lng == other.lng &&
        name == other.name &&
        address == other.address
}

internal fun parsePort(input: String): Int? {
    val port = input.toIntOrNull() ?: return null
    return if (port in 1..65535) port else null
}

internal fun isValidIpv4(input: String): Boolean {
    val parts = input.trim().split(".")
    if (parts.size != 4) return false
    for (part in parts) {
        val value = part.toIntOrNull() ?: return false
        if (value !in 0..255) return false
    }
    return true
}

internal fun buildScreencastConfig(
    ip: String,
    portText: String,
    quality: Int,
    resolutionPercent: Int,
    grayscale: Boolean,
    roiEnabled: Boolean,
    roiBlockW: Int,
    roiBlockH: Int,
    posterizeStep: Int,
    contrastPercent: Int,
    saturationPercent: Int,
    sharpenPercent: Int,
    transport: TransportMode
): ScreencastConfig? {
    val port = SettingsStore.normalizeCastTargetPort(parsePort(portText) ?: return null, transport)
    if (!isValidIpv4(ip)) return null
    val steppedQuality = SettingsStore.normalizeCastJpegQuality(quality)
    val steppedResolution = SettingsStore.normalizeCastResolutionPercent(resolutionPercent)
    // 低分辨率投屏暂时搁置：默认值是 100%，这里仍保留 50%~100% 的编码尺寸计算，
    // 方便以后继续测试；ESP32S3 会把非 800x480 的全屏 JPEG 拉伸回面板分辨率。
    val encodeWidth = scaledScreencastDimension(ScreencastProtocol.TARGET_WIDTH, steppedResolution)
    val encodeHeight = scaledScreencastDimension(ScreencastProtocol.TARGET_HEIGHT, steppedResolution)
    return ScreencastConfig(
        targetIp = ip,
        targetPort = port,
        width = encodeWidth,
        height = encodeHeight,
        displayWidth = ScreencastProtocol.TARGET_WIDTH,
        displayHeight = ScreencastProtocol.TARGET_HEIGHT,
        // 回退到稳定的 2 倍渲染路径：高德导航先按 1600x960 布局，
        // 再由投屏链路缩放编码到 ESP32S3 的 800x480，避免 800x480 原生布局把文字/箭头挤在一起。
        renderWidth = ScreencastProtocol.TARGET_WIDTH * 2,
        renderHeight = ScreencastProtocol.TARGET_HEIGHT * 2,
        fps = 30,
        jpegQuality = steppedQuality,
        transport = transport,
        captureMode = CaptureMode.SECONDARY_NAV_DISPLAY,
        grayscaleMode = grayscale,
        // ROI 功能已在 APP 端封印：旧配置和误触发都只能走完整帧 JPEG。
        roiEnabled = false,
        roiBlockWidth = 16,
        roiBlockHeight = 16,
        preprocessPosterizeStep = posterizeStep.coerceIn(0, 32),
        preprocessContrastPercent = contrastPercent.coerceIn(0, 220),
        preprocessSaturationPercent = saturationPercent.coerceIn(0, 180),
        preprocessSharpenPercent = sharpenPercent.coerceIn(0, 100)
    )
}

internal fun scaledScreencastDimension(base: Int, percent: Int): Int {
    val raw = (base * percent) / 100
    return ((raw + 7) / 8) * 8
}

internal fun readConfig(intent: Intent): ScreencastConfig? {
    val ip = intent.getStringExtra(EXTRA_TARGET_IP) ?: return null
    val transportName = intent.getStringExtra(EXTRA_TRANSPORT) ?: TransportMode.UDP.name
    val transport = runCatching { TransportMode.valueOf(transportName) }
        .getOrDefault(TransportMode.UDP)
    val defaultPort = when (transport) {
        TransportMode.TCP -> ScreencastProtocol.TCP_PORT
        TransportMode.UDP -> ScreencastProtocol.UDP_DATA_PORT
        TransportMode.KCP -> ScreencastProtocol.KCP_DATA_PORT
    }
    val port = intent.getIntExtra(EXTRA_TARGET_PORT, defaultPort)
    val fps = intent.getIntExtra(EXTRA_FPS, 30)
    val quality = intent.getIntExtra(EXTRA_QUALITY, MAX_APP_JPEG_QUALITY).coerceIn(0, MAX_APP_JPEG_QUALITY)
    val captureModeName = intent.getStringExtra(EXTRA_CAPTURE_MODE)
        ?: CaptureMode.SECONDARY_NAV_DISPLAY.name
    val renderWidth = intent.getIntExtra(EXTRA_RENDER_WIDTH, ScreencastProtocol.TARGET_WIDTH)
    val renderHeight = intent.getIntExtra(EXTRA_RENDER_HEIGHT, ScreencastProtocol.TARGET_HEIGHT)
    val encodeWidth = intent.getIntExtra(EXTRA_ENCODE_WIDTH, ScreencastProtocol.TARGET_WIDTH)
    val encodeHeight = intent.getIntExtra(EXTRA_ENCODE_HEIGHT, ScreencastProtocol.TARGET_HEIGHT)
    val grayscale = intent.getBooleanExtra(EXTRA_GRAYSCALE, false)
    // ROI 功能已在 APP 端封印；即使旧版本或外部 Intent 传入 true，也固定走完整帧。
    val roiEnabled = false
    val roiBlockW = intent.getIntExtra(EXTRA_ROI_BLOCK_W, 16)
    val roiBlockH = intent.getIntExtra(EXTRA_ROI_BLOCK_H, 16)
    val posterizeStep = intent.getIntExtra(EXTRA_PREPROCESS_POSTERIZE_STEP, 0)
    val contrastPercent = intent.getIntExtra(EXTRA_PREPROCESS_CONTRAST_PERCENT, 0)
    val saturationPercent = intent.getIntExtra(EXTRA_PREPROCESS_SATURATION_PERCENT, 0)
    val sharpenPercent = intent.getIntExtra(EXTRA_PREPROCESS_SHARPEN_PERCENT, 0)
    return ScreencastConfig(
        targetIp = ip,
        targetPort = port,
        width = encodeWidth.coerceIn(1, ScreencastProtocol.TARGET_WIDTH),
        height = encodeHeight.coerceIn(1, ScreencastProtocol.TARGET_HEIGHT),
        displayWidth = ScreencastProtocol.TARGET_WIDTH,
        displayHeight = ScreencastProtocol.TARGET_HEIGHT,
        renderWidth = renderWidth.coerceAtLeast(ScreencastProtocol.TARGET_WIDTH),
        renderHeight = renderHeight.coerceAtLeast(ScreencastProtocol.TARGET_HEIGHT),
        fps = fps,
        jpegQuality = quality,
        transport = transport,
        captureMode = runCatching { CaptureMode.valueOf(captureModeName) }
            .getOrDefault(CaptureMode.SECONDARY_NAV_DISPLAY),
        grayscaleMode = grayscale,
        roiEnabled = roiEnabled,
        roiBlockWidth = roiBlockW,
        roiBlockHeight = roiBlockH,
        preprocessPosterizeStep = posterizeStep,
        preprocessContrastPercent = contrastPercent,
        preprocessSaturationPercent = saturationPercent,
        preprocessSharpenPercent = sharpenPercent
    )
}

