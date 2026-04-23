package com.gtapp.gtmap

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.content.pm.PackageManager
import android.location.Location
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import com.gtapp.gtmap.pairing.DevicePairingCoordinator
import com.gtapp.gtmap.pairing.PairingQrPayload
import com.gtapp.gtmap.pairing.PairingStatus
import com.gtapp.gtmap.pairing.PairingUiState
import com.gtapp.gtmap.pairing.RememberedPairingDevice
import com.gtapp.gtmap.pairing.RemoteDisplayMode
import com.gtapp.gtmap.pairing.parsePairingQrPayload
import com.gtapp.gtmap.pairing.toPairingQrPayload
import com.gtapp.gtmap.pairing.toRememberedPairingDevice
import com.gtapp.gtmap.screencast.CaptureMode
import com.gtapp.gtmap.screencast.ScreencastConfig
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.ScreenCaptureService
import com.gtapp.gtmap.screencast.ScreenCaptureToken
import com.gtapp.gtmap.screencast.ScreencastSession
import com.gtapp.gtmap.screencast.TransportMode
import com.gtapp.gtmap.ui.theme.GTMAPTheme
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private enum class MainTab {
    Navigation,
    Settings
}

private const val PAIRING_CONNECT_PROMPT_TAG = "pairing_connect"
private const val MAX_PAIRING_ATTEMPTS = 3

private data class PairingConnectFlow(
    val requestId: Long,
    val payload: PairingQrPayload,
    val attempt: Int,
    val startedAtMs: Long,
)

class MainActivity : ComponentActivity() {
    private val hasLocationPermissionState = mutableStateOf(false)
    private val promptState = mutableStateOf<AppPromptState?>(null)
    private val permissionRefreshTick = mutableStateOf(0)
    private var searchRequestId = 0
    private val locationPermissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    private val locationPermissionLauncher =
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RideNaviSession.ensureInitialized(applicationContext)
        ensureLocationPermission()
        setContent {
            var darkModeEnabled by rememberSaveable { mutableStateOf(false) }
            GTMAPTheme(darkTheme = darkModeEnabled, dynamicColor = false) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val context = this@MainActivity
                    val hasLocationPermission = hasLocationPermissionState.value
                    val mapView = rememberMapViewWithLifecycle()

                    var showGpsInfo by rememberSaveable {
                        mutableStateOf(SettingsStore.isShowGpsInfo(context))
                    }
                    var streamModeSelected by rememberSaveable {
                        mutableStateOf(SettingsStore.isStreamModeSelected(context))
                    }
                    var castEnabled by remember { mutableStateOf(false) }
                    var castTargetIp by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastTargetIp(context))
                    }
                    var castTargetPort by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastTargetPort(context).toString())
                    }
                    var castJpegQuality by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastJpegQuality(context).coerceIn(0, 100))
                    }
                    var castGrayscale by rememberSaveable {
                        mutableStateOf(SettingsStore.isCastGrayscale(context))
                    }
                    var castRoiEnabled by rememberSaveable {
                        mutableStateOf(SettingsStore.isCastRoiEnabled(context))
                    }
                    var castRoiBlockW by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastRoiBlockWidth(context))
                    }
                    var castRoiBlockH by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastRoiBlockHeight(context))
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
                    val sessionRunning by ScreencastSession.running.collectAsState()
                    val sessionStats by ScreencastSession.stats.collectAsState()
                    val rideNaviState by RideNaviSession.uiState.collectAsState()
                    val rideDisplayState by RideNaviSession.displayState.collectAsState()
                    val pairingState by DevicePairingCoordinator.state.collectAsState()
                    var pendingPairingPayload by remember { mutableStateOf<PairingQrPayload?>(null) }
                    var rememberedPairingDevices by remember {
                        mutableStateOf(SettingsStore.getRememberedPairingDevices(context))
                    }
                    var activePairingFlow by remember { mutableStateOf<PairingConnectFlow?>(null) }
                    var pairingFlowCounter by remember { mutableLongStateOf(0L) }
                    var pairingUiNowMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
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

                    fun dismissPairingConnectPromptIfNeeded() {
                        if (promptState.value?.tag == PAIRING_CONNECT_PROMPT_TAG) {
                            dismissPrompt()
                        }
                    }

                    fun cancelActivePairingFlow(clearPrompt: Boolean = true) {
                        activePairingFlow = null
                        pendingPairingPayload = null
                        DevicePairingCoordinator.stop()
                        if (clearPrompt) {
                            dismissPairingConnectPromptIfNeeded()
                        }
                    }

                    fun startPairingFlow(payload: PairingQrPayload) {
                        pairingFlowCounter += 1
                        activePairingFlow = PairingConnectFlow(
                            requestId = pairingFlowCounter,
                            payload = payload,
                            attempt = 1,
                            startedAtMs = SystemClock.elapsedRealtime()
                        )
                        pendingPairingPayload = null
                        DevicePairingCoordinator.start(context, payload)
                    }

                    fun continuePairingFlow(payload: PairingQrPayload) {
                        val missingPermissions = buildList {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.NEARBY_WIFI_DEVICES
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.BLUETOOTH_CONNECT
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                add(Manifest.permission.BLUETOOTH_CONNECT)
                            }
                        }
                        when {
                            missingPermissions.isNotEmpty() -> {
                                pendingPairingPayload = payload
                                showPairingPermissionsPrompt(
                                    missingPermissions = missingPermissions,
                                    onRequest = {
                                        requestPairingPermissions?.invoke(missingPermissions)
                                    }
                                )
                            }

                            !isBluetoothEnabled() -> {
                                pendingPairingPayload = payload
                                showBluetoothEnablePrompt(
                                    onRequest = { requestBluetoothEnable?.invoke() },
                                    onCancel = { pendingPairingPayload = null }
                                )
                            }

                            else -> {
                                startPairingFlow(payload)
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
                                    castGrayscale,
                                    castRoiEnabled,
                                    castRoiBlockW,
                                    castRoiBlockH,
                                    castPosterizeStep,
                                    castContrastPercent,
                                    castSaturationPercent,
                                    castSharpenPercent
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
                                castGrayscale,
                                castRoiEnabled,
                                castRoiBlockW,
                                castRoiBlockH,
                                castPosterizeStep,
                                castContrastPercent,
                                castSaturationPercent,
                                castSharpenPercent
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
                            castEnabled = false
                            ScreenCaptureService.stop(context)
                            showNotificationPermissionPrompt(
                                onRequest = requestNotificationPermission,
                                onCancel = {
                                    castEnabled = false
                                }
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
                                        castEnabled = false
                                    }
                                )
                            }
                            granted
                        }
                    }
                    val pairingPermissionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestMultiplePermissions()
                    ) { result ->
                        permissionRefreshTick.value += 1
                        val payload = pendingPairingPayload
                        val denied = result.any { !it.value }
                        if (!denied && payload != null) {
                            continuePairingFlow(payload)
                        } else if (denied) {
                            showPairingPermissionsPrompt(
                                missingPermissions = result.filterValues { !it }.keys.toList(),
                                onRequest = {
                                    requestPairingPermissions?.invoke(
                                        result.filterValues { !it }.keys.toList()
                                    )
                                }
                            )
                        }
                    }
                    val bluetoothEnableLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.StartActivityForResult()
                    ) {
                        val payload = pendingPairingPayload
                        if (payload != null && isBluetoothEnabled()) {
                            continuePairingFlow(payload)
                        } else if (payload != null) {
                            pendingPairingPayload = null
                            showInfoPrompt(
                                title = "蓝牙未开启",
                                message = "蓝牙仍未打开，暂时无法继续连接副屏设备。"
                            )
                        }
                    }
                    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
                        val raw = result.contents
                        if (raw.isNullOrBlank()) {
                            return@rememberLauncherForActivityResult
                        }
                        val payload = parsePairingQrPayload(raw)
                        if (payload == null) {
                            showInfoPrompt(
                                title = "二维码无效",
                                message = context.getString(R.string.pairing_invalid_qr)
                            )
                            return@rememberLauncherForActivityResult
                        }
                        continuePairingFlow(payload)
                    }
                    val cameraPermissionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestPermission()
                    ) { granted ->
                        permissionRefreshTick.value += 1
                        if (granted) {
                            scanLauncher.launch(
                                buildPairingScanOptions(
                                    context.getString(R.string.pairing_scan_prompt)
                                )
                            )
                        } else {
                            showCameraPermissionPrompt(onRequest = requestCameraPermission)
                        }
                    }
                    val launchPairingScanner = {
                        if (activePairingFlow != null) {
                            showInfoPrompt(
                                title = "设备连接中",
                                message = "当前正在连接副屏设备，请等待完成，或在连接弹窗中取消后再试。"
                            )
                        } else {
                            val hasCameraPermission = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasCameraPermission) {
                                scanLauncher.launch(
                                    buildPairingScanOptions(
                                        context.getString(R.string.pairing_scan_prompt)
                                    )
                                )
                            } else {
                                showCameraPermissionPrompt(onRequest = requestCameraPermission)
                            }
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
                    requestBluetoothEnable = {
                        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
                        if (intent.resolveActivity(packageManager) != null) {
                            bluetoothEnableLauncher.launch(intent)
                        } else {
                            openBluetoothSettings()
                        }
                    }
                    requestCameraPermission = {
                        markPermissionsRequested(arrayOf(Manifest.permission.CAMERA))
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                    var mapInitialized by remember { mutableStateOf(false) }
                    var locationListenerSet by remember { mutableStateOf(false) }
                    var lastLocation by remember { mutableStateOf<Location?>(null) }

                    var searchKeyword by rememberSaveable { mutableStateOf("") }
                    var searchResults by remember { mutableStateOf(emptyList<SearchResultItem>()) }
                    var searchError by remember { mutableStateOf<String?>(null) }
                    var searching by remember { mutableStateOf(false) }
                    var searchPerformed by remember { mutableStateOf(false) }
                    var selectedDestination by remember { mutableStateOf<SearchResultItem?>(null) }
                    var suppressNextSearch by remember { mutableStateOf(false) }
                    var phoneNavigationVisible by rememberSaveable { mutableStateOf(false) }
                    val activity = this@MainActivity
                    val permissionVersion = permissionRefreshTick.value
                    val hasPhoneNavigationSession = sessionRunning && rideNaviState.destination != null
                    val showPhoneNavigationControl = hasPhoneNavigationSession && phoneNavigationVisible
                    val permissionItems = remember(permissionVersion, hasLocationPermission) {
                        activity.buildManagedPermissionItems()
                    }
                    val previewJpegState =
                        if (showPhoneNavigationControl) {
                            ScreencastSession.previewJpeg.collectAsState()
                        } else {
                            remember { mutableStateOf<ByteArray?>(null) }
                        }
                    val previewJpeg = previewJpegState.value
                    val previewImage by produceState<ImageBitmap?>(
                        initialValue = null,
                        key1 = showPhoneNavigationControl,
                        key2 = previewJpeg
                    ) {
                        if (!showPhoneNavigationControl || previewJpeg == null) {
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

                    LaunchedEffect(activePairingFlow?.requestId) {
                        if (activePairingFlow == null) {
                            pairingUiNowMs = SystemClock.elapsedRealtime()
                            return@LaunchedEffect
                        }
                        while (activePairingFlow != null) {
                            pairingUiNowMs = SystemClock.elapsedRealtime()
                            delay(250L)
                        }
                    }

                    LaunchedEffect(
                        activePairingFlow?.requestId,
                        activePairingFlow?.attempt,
                        pairingState.status,
                        pairingState.errorDetail,
                        pairingUiNowMs
                    ) {
                        val flow = activePairingFlow
                        if (flow == null) {
                            dismissPairingConnectPromptIfNeeded()
                            return@LaunchedEffect
                        }
                        val cancelRemainMs =
                            (2000L - (pairingUiNowMs - flow.startedAtMs)).coerceAtLeast(0L)
                        val cancelEnabled = cancelRemainMs <= 0L
                        val cancelLabel = if (cancelEnabled) {
                            "取消"
                        } else {
                            "取消 (${((cancelRemainMs + 999L) / 1000L).toInt()}s)"
                        }
                        val message = buildString {
                            append(pairingConnectStatusMessage(pairingState.status, pairingState.errorDetail))
                            append("\n\n当前尝试 ")
                            append(flow.attempt)
                            append("/")
                            append(MAX_PAIRING_ATTEMPTS)
                            append(" 次")
                        }
                        showPrompt(
                            AppPromptState(
                                tag = PAIRING_CONNECT_PROMPT_TAG,
                                title = "连接中",
                                message = message,
                                tone = if (pairingState.status == PairingStatus.Error) {
                                    AppPromptTone.Warning
                                } else {
                                    AppPromptTone.Info
                                },
                                confirmLabel = "",
                                dismissLabel = cancelLabel,
                                dismissEnabled = cancelEnabled,
                                barrierDismissible = false,
                                onDismiss = { cancelActivePairingFlow(clearPrompt = false) }
                            )
                        )
                    }

                    LaunchedEffect(
                        pairingState.status,
                        pairingState.errorDetail,
                        activePairingFlow?.requestId,
                        activePairingFlow?.attempt
                    ) {
                        val flow = activePairingFlow ?: return@LaunchedEffect
                        if (pairingState.status != PairingStatus.Error) {
                            return@LaunchedEffect
                        }
                        if (flow.attempt >= MAX_PAIRING_ATTEMPTS) {
                            activePairingFlow = null
                            pendingPairingPayload = null
                            showInfoPrompt(
                                title = "连接失败",
                                message = pairingState.errorDetail
                                    ?: "设备在多次尝试后仍未连接成功，请稍后重试。"
                            )
                            return@LaunchedEffect
                        }
                        delay(900L)
                        val latest = activePairingFlow
                        if (latest == null ||
                            latest.requestId != flow.requestId ||
                            latest.attempt != flow.attempt
                        ) {
                            return@LaunchedEffect
                        }
                        activePairingFlow = flow.copy(attempt = flow.attempt + 1)
                        DevicePairingCoordinator.start(context, flow.payload)
                    }

                    LaunchedEffect(pairingState.discoveryGeneration) {
                        if (pairingState.discoveryGeneration <= 0L) {
                            return@LaunchedEffect
                        }
                        val discoveredIp = pairingState.discoveredIp ?: return@LaunchedEffect
                        val discoveredPort = pairingState.discoveredPort
                        castTargetIp = discoveredIp
                        castTargetPort = discoveredPort.toString()
                        SettingsStore.setCastTargetIp(context, discoveredIp)
                        SettingsStore.setCastTargetPort(context, discoveredPort)
                        activePairingFlow?.payload?.let { payload ->
                            SettingsStore.upsertRememberedPairingDevice(
                                context,
                                payload.toRememberedPairingDevice()
                            )
                            rememberedPairingDevices =
                                SettingsStore.getRememberedPairingDevices(context)
                            activePairingFlow = null
                            pendingPairingPayload = null
                        }
                        if (streamModeSelected) {
                            DevicePairingCoordinator.sendDisplayMode(RemoteDisplayMode.Stream)
                            castEnabled = true
                        }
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

                    LaunchedEffect(
                        castEnabled,
                        castTargetIp,
                        castTargetPort,
                        castJpegQuality,
                        castGrayscale,
                        castRoiEnabled,
                        castRoiBlockW,
                        castRoiBlockH,
                        castPosterizeStep,
                        castContrastPercent,
                        castSaturationPercent,
                        castSharpenPercent,
                        permissionVersion,
                        screenCaptureToken,
                        sessionRunning
                    ) {
                        if (!castEnabled) {
                            ScreenCaptureService.stop(context)
                            return@LaunchedEffect
                        }
                        if (!ensureNotificationPermission()) {
                            return@LaunchedEffect
                        }
                        val config = buildScreencastConfig(
                            castTargetIp,
                            castTargetPort,
                            castJpegQuality,
                            castGrayscale,
                            castRoiEnabled,
                            castRoiBlockW,
                            castRoiBlockH,
                            castPosterizeStep,
                            castContrastPercent,
                            castSaturationPercent,
                            castSharpenPercent
                        )
                        if (config == null) {
                            showInfoPrompt(
                                title = "投屏配置不可用",
                                message = context.getString(R.string.cast_config_invalid)
                            )
                            castEnabled = false
                            ScreenCaptureService.stop(context)
                            return@LaunchedEffect
                        }
                        if (sessionRunning) {
                            ScreenCaptureService.updateConfig(context, config)
                            return@LaunchedEffect
                        }
                        if (config.captureMode == CaptureMode.SECONDARY_NAV_DISPLAY) {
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
                        onRequestNavigation = {
                            if (!hasLocationPermission) {
                                showLocationPermissionPrompt(
                                    onRequest = { activity.ensureLocationPermission() }
                                )
                                return@GtHtmlReplicaApp
                            }
                            val destination = selectedDestination
                            if (destination == null) {
                                showInfoPrompt(
                                    title = "请选择目的地",
                                    message = context.getString(R.string.error_select_destination)
                                )
                                return@GtHtmlReplicaApp
                            }
                            activity.startRideNavigation(
                                destination = destination,
                                preferSecondaryOnly = sessionRunning
                            )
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
                            } else {
                                activity.startRideNavigation(
                                    destination = destination,
                                    preferSecondaryOnly = sessionRunning
                                )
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
                            val started = RideNaviSession.startGpsNavigation()
                            if (!started) {
                                showInfoPrompt(
                                    title = "暂时不能开始导航",
                                    message = context.getString(R.string.begin_navi_unavailable)
                                )
                            }
                        },
                        onSimulateClick = {
                            val started = RideNaviSession.startSimulationNavigation()
                            if (!started) {
                                showInfoPrompt(
                                    title = "暂时不能开始模拟",
                                    message = context.getString(R.string.simulate_route_unavailable)
                                )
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
                        zoomLevel = rideDisplayState.zoom ?: 16,
                        onSetThreeDimensionalView = { enabled ->
                            RideNaviSession.setPerspectiveMode(enabled)
                        },
                        onAdjustZoom = { delta ->
                            RideNaviSession.adjustZoom(delta)
                        },
                        lastLocation = lastLocation,
                        showGpsInfo = showGpsInfo,
                        onShowGpsInfoChange = { enabled ->
                            showGpsInfo = enabled
                            SettingsStore.setShowGpsInfo(context, enabled)
                        },
                        pairingState = pairingState,
                        onStartPairingClick = launchPairingScanner,
                        rememberedPairingDevices = rememberedPairingDevices,
                        connectingPairingDeviceBleMac = activePairingFlow?.payload?.bleMac,
                        onConnectRememberedPairingDevice = { device ->
                            if (activePairingFlow != null) {
                                showInfoPrompt(
                                    title = "设备连接中",
                                    message = "当前正在连接副屏设备，请等待完成，或在连接弹窗中取消后再试。"
                                )
                            } else {
                                continuePairingFlow(device.toPairingQrPayload())
                            }
                        },
                        onDisconnectRememberedPairingDevice = {
                            cancelActivePairingFlow()
                            castEnabled = false
                            ScreenCaptureService.stop(context)
                        },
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
                        advancedOptionsUnlocked = advancedOptionsUnlocked,
                        onUnlockAdvancedOptions = {
                            advancedOptionsUnlocked = true
                            SettingsStore.setAdvancedOptionsUnlocked(context, true)
                        },
                        streamModeSelected = streamModeSelected,
                        onSelectStreamMode = {
                            if (!DevicePairingCoordinator.sendDisplayMode(RemoteDisplayMode.Stream)) {
                                showInfoPrompt(
                                    title = "设备未连接",
                                    message = context.getString(R.string.cast_mode_requires_device)
                                )
                            } else {
                                streamModeSelected = true
                                SettingsStore.setStreamModeSelected(context, true)
                                castEnabled = true
                            }
                        },
                        onSelectDashboardMode = {
                            streamModeSelected = false
                            SettingsStore.setStreamModeSelected(context, false)
                            castEnabled = false
                            ScreenCaptureService.stop(context)
                            if (!DevicePairingCoordinator.sendDisplayMode(RemoteDisplayMode.Dashboard)) {
                                showInfoPrompt(
                                    title = "设备未连接",
                                    message = context.getString(R.string.cast_mode_requires_device)
                                )
                            }
                        },
                        castEnabled = castEnabled,
                        sessionRunning = sessionRunning,
                        sessionStats = sessionStats,
                        castJpegQuality = castJpegQuality,
                        onCastJpegQualityChange = { quality ->
                            castJpegQuality = quality
                            SettingsStore.setCastJpegQuality(context, quality)
                        },
                        castGrayscale = castGrayscale,
                        onCastGrayscaleChange = { enabled ->
                            castGrayscale = enabled
                            SettingsStore.setCastGrayscale(context, enabled)
                        },
                        castRoiEnabled = castRoiEnabled,
                        onCastRoiEnabledChange = { enabled ->
                            castRoiEnabled = enabled
                            SettingsStore.setCastRoiEnabled(context, enabled)
                        },
                        castRoiBlockW = castRoiBlockW,
                        castRoiBlockH = castRoiBlockH,
                        onCastRoiBlockChange = { w, h ->
                            castRoiBlockW = w
                            castRoiBlockH = h
                            SettingsStore.setCastRoiBlockWidth(context, w)
                            SettingsStore.setCastRoiBlockHeight(context, h)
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

    private fun ensureLocationPermission() {
        if (hasLocationPermission()) {
            hasLocationPermissionState.value = true
            RideNaviSession.onLocationPermissionAvailable(applicationContext)
        } else {
            markPermissionsRequested(locationPermissions)
            locationPermissionLauncher.launch(locationPermissions)
        }
    }

    private fun hasLocationPermission(): Boolean {
        return locationPermissions.any { permission ->
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun dismissPrompt() {
        promptState.value = null
    }

    private fun showPrompt(state: AppPromptState) {
        promptState.value = state
    }

    private fun showInfoPrompt(
        title: String,
        message: String,
        tone: AppPromptTone = AppPromptTone.Info
    ) {
        showPrompt(
            AppPromptState(
                title = title,
                message = message,
                tone = tone
            )
        )
    }

    private fun bluetoothAdapterOrNull(): BluetoothAdapter? {
        return getSystemService(BluetoothManager::class.java)?.adapter
    }

    private fun isBluetoothEnabled(): Boolean {
        return bluetoothAdapterOrNull()?.isEnabled == true
    }

    private fun openBluetoothSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
    }

    private fun buildManagedPermissionItems(): List<ManagedPermissionUiItem> {
        val items = mutableListOf<ManagedPermissionUiItem>()
        items += ManagedPermissionUiItem(
            type = ManagedPermissionType.Location,
            title = "定位权限",
            summary = "用于定位当前位置、规划路线和开启骑行导航。",
            status = if (hasLocationPermission()) "已开启" else "未开启",
            granted = hasLocationPermission()
        )
        items += ManagedPermissionUiItem(
            type = ManagedPermissionType.Camera,
            title = "相机权限",
            summary = "用于扫描设备二维码，建立副屏设备连接。",
            status = if (hasPermission(Manifest.permission.CAMERA)) "已开启" else "未开启",
            granted = hasPermission(Manifest.permission.CAMERA)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            items += ManagedPermissionUiItem(
                type = ManagedPermissionType.BluetoothConnect,
                title = "蓝牙连接",
                summary = "用于向设备发送配网信息并维持蓝牙配对链路。",
                status = if (hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) "已开启" else "未开启",
                granted = hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            items += ManagedPermissionUiItem(
                type = ManagedPermissionType.NearbyDevices,
                title = "附近设备",
                summary = "用于发现附近设备并完成扫码后的连接流程。",
                status = if (hasPermission(Manifest.permission.NEARBY_WIFI_DEVICES)) "已开启" else "未开启",
                granted = hasPermission(Manifest.permission.NEARBY_WIFI_DEVICES)
            )
            items += ManagedPermissionUiItem(
                type = ManagedPermissionType.Notifications,
                title = "通知权限",
                summary = "用于后台投屏、前台服务和关键运行提醒。",
                status = if (hasPermission(Manifest.permission.POST_NOTIFICATIONS)) "已开启" else "未开启",
                granted = hasPermission(Manifest.permission.POST_NOTIFICATIONS)
            )
        }
        return items
    }

    private fun requestManagedPermission(
        type: ManagedPermissionType,
        locationPermissionLauncher: () -> Unit,
        cameraPermissionLauncher: () -> Unit,
        pairingPermissionLauncher: (Array<String>) -> Unit,
        notificationPermissionLauncher: () -> Unit
    ) {
        when (type) {
            ManagedPermissionType.Location -> {
                if (!hasLocationPermission()) {
                    if (shouldOpenPermissionSettings(locationPermissions.toList())) {
                        openPermissionSettings(type)
                    } else {
                        locationPermissionLauncher()
                    }
                }
            }
            ManagedPermissionType.Camera -> {
                if (!hasPermission(Manifest.permission.CAMERA)) {
                    if (shouldOpenPermissionSettings(listOf(Manifest.permission.CAMERA))) {
                        openPermissionSettings(type)
                    } else {
                        cameraPermissionLauncher()
                    }
                }
            }
            ManagedPermissionType.BluetoothConnect -> {
                val permissions = permissionsFor(type).filterNot(::hasPermission)
                if (permissions.isNotEmpty()) {
                    if (shouldOpenPermissionSettings(permissions)) {
                        openPermissionSettings(type)
                    } else {
                        pairingPermissionLauncher(permissions.toTypedArray())
                    }
                }
            }
            ManagedPermissionType.NearbyDevices -> {
                val permissions = permissionsFor(type).filterNot(::hasPermission)
                if (permissions.isNotEmpty()) {
                    if (shouldOpenPermissionSettings(permissions)) {
                        openPermissionSettings(type)
                    } else {
                        pairingPermissionLauncher(permissions.toTypedArray())
                    }
                }
            }
            ManagedPermissionType.Notifications -> {
                val permissions = permissionsFor(type).filterNot(::hasPermission)
                if (permissions.isNotEmpty()) {
                    if (shouldOpenPermissionSettings(permissions)) {
                        openPermissionSettings(type)
                    } else {
                        notificationPermissionLauncher()
                    }
                }
            }
        }
    }

    private fun confirmDisableManagedPermission(type: ManagedPermissionType) {
        showPrompt(
            AppPromptState(
                title = "关闭${permissionTitle(type)}？",
                message = "${permissionDisableWarning(type)}\n\n受 Android 系统限制，继续后会跳转到系统设置完成关闭。",
                tone = AppPromptTone.Warning,
                confirmLabel = "继续关闭",
                dismissLabel = "取消",
                onConfirm = { disableManagedPermission(type) }
            )
        )
    }

    private fun disableManagedPermission(type: ManagedPermissionType) {
        val permissions = permissionsFor(type)
            .filter(::hasPermission)
        if (permissions.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            revokeSelfPermissionsOnKill(permissions)
        }
        openPermissionSettings(type)
    }

    private fun showLocationPermissionPrompt(onRequest: (() -> Unit)? = null) {
        val missing = locationPermissions.filterNot(::hasPermission)
        val openSettings = shouldOpenPermissionSettings(missing)
        showPrompt(
            AppPromptState(
                title = "需要定位权限",
                message = "没有定位权限时，地图无法定位当前位置，也不能正常规划和开始骑行导航。",
                tone = AppPromptTone.Warning,
                confirmLabel = if (openSettings) "去设置" else "开启权限",
                dismissLabel = "稍后",
                onConfirm = {
                    if (openSettings) {
                        openPermissionSettings(ManagedPermissionType.Location)
                    } else {
                        onRequest?.invoke() ?: ensureLocationPermission()
                    }
                }
            )
        )
    }

    private fun showCameraPermissionPrompt(onRequest: (() -> Unit)? = null) {
        val openSettings = shouldOpenPermissionSettings(listOf(Manifest.permission.CAMERA))
        showPrompt(
            AppPromptState(
                title = "需要相机权限",
                message = "没有相机权限时，无法扫描设备二维码，也就不能继续连接副屏设备。",
                tone = AppPromptTone.Warning,
                confirmLabel = if (openSettings) "去设置" else "开启权限",
                dismissLabel = "稍后",
                onConfirm = {
                    if (openSettings) {
                        openPermissionSettings(ManagedPermissionType.Camera)
                    } else {
                        onRequest?.invoke()
                    }
                }
            )
        )
    }

    private fun showNotificationPermissionPrompt(
        onRequest: (() -> Unit)? = null,
        onCancel: (() -> Unit)? = null
    ) {
        val permissions = permissionsFor(ManagedPermissionType.Notifications).filterNot(::hasPermission)
        val openSettings = shouldOpenPermissionSettings(permissions)
        showPrompt(
            AppPromptState(
                title = "需要通知权限",
                message = "后台投屏和前台服务需要通知权限才能稳定运行；关闭后系统可能直接中断相关功能。",
                tone = AppPromptTone.Warning,
                confirmLabel = if (openSettings) "去设置" else "开启权限",
                dismissLabel = "稍后",
                onConfirm = {
                    if (openSettings) {
                        openPermissionSettings(ManagedPermissionType.Notifications)
                    } else {
                        onRequest?.invoke()
                    }
                },
                onDismiss = onCancel
            )
        )
    }

    private fun showBluetoothEnablePrompt(
        onRequest: (() -> Unit)? = null,
        onCancel: (() -> Unit)? = null
    ) {
        showPrompt(
            AppPromptState(
                title = "需要打开蓝牙",
                message = "蓝牙关闭时，无法把本次热点信息发送到设备，也无法继续连接已记住的副屏设备。",
                tone = AppPromptTone.Warning,
                confirmLabel = "去打开",
                dismissLabel = "稍后",
                onConfirm = {
                    onRequest?.invoke() ?: openBluetoothSettings()
                },
                onDismiss = onCancel
            )
        )
    }

    private fun showPairingPermissionsPrompt(
        missingPermissions: List<String>,
        onRequest: (() -> Unit)? = null
    ) {
        val openSettings = shouldOpenPermissionSettings(missingPermissions)
        showPrompt(
            AppPromptState(
                title = "需要设备连接权限",
                message = "没有蓝牙连接或附近设备权限时，无法把热点信息发送到设备，也无法继续连接副屏设备。",
                tone = AppPromptTone.Warning,
                confirmLabel = if (openSettings) "去设置" else "开启权限",
                dismissLabel = "稍后",
                onConfirm = {
                    if (openSettings) {
                        openPermissionSettings(
                            if (missingPermissions.contains(Manifest.permission.NEARBY_WIFI_DEVICES)) {
                                ManagedPermissionType.NearbyDevices
                            } else {
                                ManagedPermissionType.BluetoothConnect
                            }
                        )
                    } else {
                        onRequest?.invoke()
                    }
                }
            )
        )
    }

    private fun permissionTitle(type: ManagedPermissionType): String {
        return when (type) {
            ManagedPermissionType.Location -> "定位权限"
            ManagedPermissionType.Camera -> "相机权限"
            ManagedPermissionType.BluetoothConnect -> "蓝牙连接"
            ManagedPermissionType.NearbyDevices -> "附近设备"
            ManagedPermissionType.Notifications -> "通知权限"
        }
    }

    private fun permissionDisableWarning(type: ManagedPermissionType): String {
        return when (type) {
            ManagedPermissionType.Location -> "关闭后将无法定位当前位置，也无法正常算路和导航。"
            ManagedPermissionType.Camera -> "关闭后将无法扫描设备二维码。"
            ManagedPermissionType.BluetoothConnect -> "关闭后将无法通过蓝牙继续完成设备配对。"
            ManagedPermissionType.NearbyDevices -> "关闭后将无法发现附近设备并完成连接。"
            ManagedPermissionType.Notifications -> "关闭后后台投屏和前台服务提醒可能被系统终止。"
        }
    }

    private fun permissionsFor(type: ManagedPermissionType): List<String> {
        return when (type) {
            ManagedPermissionType.Location -> locationPermissions.toList()
            ManagedPermissionType.Camera -> listOf(Manifest.permission.CAMERA)
            ManagedPermissionType.BluetoothConnect -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    listOf(Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    emptyList()
                }
            }
            ManagedPermissionType.NearbyDevices -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
                } else {
                    emptyList()
                }
            }
            ManagedPermissionType.Notifications -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    listOf(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    emptyList()
                }
            }
        }
    }

    private fun shouldOpenPermissionSettings(missingPermissions: List<String>): Boolean {
        if (missingPermissions.isEmpty()) {
            return false
        }
        return missingPermissions.all { permission ->
            SettingsStore.hasRequestedPermission(this, permission) &&
                !ActivityCompat.shouldShowRequestPermissionRationale(this, permission)
        }
    }

    private fun markPermissionsRequested(permissions: Array<String>) {
        permissions.forEach { permission ->
            SettingsStore.markPermissionRequested(this, permission)
        }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun openPermissionSettings(type: ManagedPermissionType) {
        val intent = if (type == ManagedPermissionType.Notifications &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        ) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
        }
        startActivity(intent)
    }

    private fun parsePort(input: String): Int? {
        val port = input.toIntOrNull() ?: return null
        return if (port in 1..65535) port else null
    }

    private fun isValidIpv4(input: String): Boolean {
        val parts = input.trim().split(".")
        if (parts.size != 4) return false
        for (part in parts) {
            val value = part.toIntOrNull() ?: return false
            if (value !in 0..255) return false
        }
        return true
    }

    private fun buildScreencastConfig(
        ip: String,
        portText: String,
        quality: Int,
        grayscale: Boolean,
        roiEnabled: Boolean,
        roiBlockW: Int,
        roiBlockH: Int,
        posterizeStep: Int,
        contrastPercent: Int,
        saturationPercent: Int,
        sharpenPercent: Int
    ): ScreencastConfig? {
        val port = parsePort(portText) ?: return null
        if (!isValidIpv4(ip)) return null
        val steppedQuality = quality.coerceIn(0, 100)
        return ScreencastConfig(
            targetIp = ip,
            targetPort = port,
            width = ScreencastProtocol.TARGET_WIDTH,
            height = ScreencastProtocol.TARGET_HEIGHT,
            renderWidth = ScreencastProtocol.TARGET_WIDTH * 2,
            renderHeight = ScreencastProtocol.TARGET_HEIGHT * 2,
            fps = 30,
            jpegQuality = steppedQuality,
            transport = TransportMode.KCP,
            captureMode = CaptureMode.SECONDARY_NAV_DISPLAY,
            grayscaleMode = grayscale,
            roiEnabled = roiEnabled,
            roiBlockWidth = roiBlockW,
            roiBlockHeight = roiBlockH,
            preprocessPosterizeStep = posterizeStep.coerceIn(1, 32),
            preprocessContrastPercent = contrastPercent.coerceIn(100, 220),
            preprocessSaturationPercent = saturationPercent.coerceIn(100, 180),
            preprocessSharpenPercent = sharpenPercent.coerceIn(0, 100)
        )
    }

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
    ) {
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
            return
        }
        val intent = Intent(this, RideNaviActivity::class.java).apply {
            putExtra(RideNaviActivity.EXTRA_END_LAT, destination.lat)
            putExtra(RideNaviActivity.EXTRA_END_LNG, destination.lng)
        }
        startActivity(intent)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
}

@Composable
private fun PhoneNavigationControlPane(
    modifier: Modifier = Modifier,
    previewImage: androidx.compose.ui.graphics.ImageBitmap?,
    statusText: String,
    routeOptions: List<RideRouteOption>,
    selectedRouteId: Int?,
    overviewEnabled: Boolean,
    startEnabled: Boolean,
    startRunning: Boolean,
    simulateEnabled: Boolean,
    simulateRunning: Boolean,
    onSelectRoute: (Int) -> Unit,
    onToggleOverview: () -> Unit,
    onStartNavigation: () -> Unit,
    onSimulateClick: () -> Unit,
    onEndNavigation: () -> Unit,
    trafficEnabled: Boolean,
    onTrafficEnabledChange: (Boolean) -> Unit,
    gpsInfoEnabled: Boolean,
    onGpsInfoChange: (Boolean) -> Unit
) {
    Column(
        modifier = modifier
            .background(Color(0xFF0F141B))
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.secondary_control_title),
            color = Color(0xFFF7FAFC),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = statusText,
            color = Color(0xFFB7C5D3),
            fontSize = 14.sp
        )

        OutlinedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF121A22))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.secondary_preview_title),
                    color = Color(0xFFF7FAFC),
                    fontWeight = FontWeight.SemiBold
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(196.dp)
                        .background(Color(0xFF091017), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (previewImage != null) {
                        Image(
                            bitmap = previewImage,
                            contentDescription = stringResource(R.string.secondary_preview_image_desc),
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.secondary_preview_waiting),
                            color = Color(0xFFDCE7F2)
                        )
                    }
                }
            }
        }

        OutlinedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF121A22))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.route_option_section_title),
                    color = Color(0xFFF7FAFC),
                    fontWeight = FontWeight.SemiBold
                )
                listOf(
                    RideRouteOptionKind.GoodRide,
                    RideRouteOptionKind.SmallRoad,
                    RideRouteOptionKind.AvoidSmallRoad
                ).forEach { kind ->
                    val option = routeOptions.firstOrNull { it.kind == kind }
                    RouteOptionCard(
                        kind = kind,
                        option = option,
                        selected = option?.routeId == selectedRouteId,
                        onClick = { routeId ->
                            onSelectRoute(routeId)
                        }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onToggleOverview,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    if (overviewEnabled) {
                        stringResource(R.string.navi_follow_button)
                    } else {
                        stringResource(R.string.navi_overview_button)
                    }
                )
            }
            Button(
                onClick = onStartNavigation,
                enabled = startEnabled,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    if (startRunning) {
                        stringResource(R.string.begin_navi_running)
                    } else {
                        stringResource(R.string.begin_navi_button)
                    }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onSimulateClick,
                enabled = simulateEnabled,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    if (simulateRunning) {
                        stringResource(R.string.simulate_route_running)
                    } else {
                        stringResource(R.string.simulate_route_button)
                    }
                )
            }
            Button(
                onClick = onEndNavigation,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.end_navigation_button))
            }
        }

        OutlinedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF121A22))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.secondary_control_settings_title),
                    color = Color(0xFFF7FAFC),
                    fontWeight = FontWeight.SemiBold
                )
                NavigationSettingSwitchRow(
                    title = stringResource(R.string.setting_navi_traffic_line),
                    checked = trafficEnabled,
                    onCheckedChange = onTrafficEnabledChange
                )
                NavigationSettingSwitchRow(
                    title = stringResource(R.string.setting_show_gps),
                    checked = gpsInfoEnabled,
                    onCheckedChange = onGpsInfoChange
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun RouteOptionCard(
    kind: RideRouteOptionKind,
    option: RideRouteOption?,
    selected: Boolean,
    onClick: (Int) -> Unit
) {
    val backgroundColor = when {
        selected -> Color(0xFF1C3A2A)
        option != null -> Color(0xFFF2F5F7)
        else -> Color(0xFF27313B)
    }
    val titleColor = when {
        selected -> Color(0xFFF6FFF8)
        option != null -> Color(0xFF0E1720)
        else -> Color(0xFFB7C5D3)
    }
    val subtitleColor = when {
        selected -> Color(0xFFCDE7D8)
        option != null -> Color(0xFF5A6A79)
        else -> Color(0xFF8A98A6)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor, RoundedCornerShape(16.dp))
            .clickable(enabled = option != null) {
                option?.let { onClick(it.routeId) }
            }
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(routeOptionBadgeRes(kind)),
                color = subtitleColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(routeOptionTitleRes(kind)),
                color = titleColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (option != null) {
                    stringResource(
                        R.string.route_option_metric,
                        String.format("%.1f", option.distanceKm),
                        option.timeMinutes
                    )
                } else {
                    stringResource(R.string.route_option_unavailable)
                },
                color = subtitleColor,
                fontSize = 13.sp
            )
        }
    }
}

private fun routeOptionBadgeRes(kind: RideRouteOptionKind): Int {
    return when (kind) {
        RideRouteOptionKind.GoodRide -> R.string.route_option_1_badge
        RideRouteOptionKind.SmallRoad -> R.string.route_option_2_badge
        RideRouteOptionKind.AvoidSmallRoad -> R.string.route_option_3_badge
    }
}

private fun routeOptionTitleRes(kind: RideRouteOptionKind): Int {
    return when (kind) {
        RideRouteOptionKind.GoodRide -> R.string.route_option_good_ride
        RideRouteOptionKind.SmallRoad -> R.string.route_option_small_road
        RideRouteOptionKind.AvoidSmallRoad -> R.string.route_option_avoid_small_road
    }
}

@Composable
private fun NavigationSettingSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = Color(0xFFDCE7F2),
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

private fun buildRideNaviStatusText(context: Context, state: RideNaviUiState): String {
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
                        String.format("%.1f", distanceKm),
                        timeMinutes
                    )
                } else {
                    context.getString(
                        R.string.route_ready_wait_view,
                        String.format("%.1f", distanceKm),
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

@Composable
private fun BottomTabBar(
    selectedTab: MainTab,
    onTabSelected: (MainTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TabItem(
            text = stringResource(R.string.tab_navigation),
            selected = selectedTab == MainTab.Navigation,
            onClick = { onTabSelected(MainTab.Navigation) }
        )
        TabItem(
            text = stringResource(R.string.tab_settings),
            selected = selectedTab == MainTab.Settings,
            onClick = { onTabSelected(MainTab.Settings) }
        )
    }
}

@Composable
private fun RowScope.TabItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val background = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    } else {
        Color.Transparent
    }
    val textColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val textWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal

    Box(
        modifier = Modifier
            .weight(1f)
            .background(background, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = textColor, fontWeight = textWeight)
    }
}

@Composable
private fun NavigationOverlay(
    searchKeyword: String,
    onSearchKeywordChange: (String) -> Unit,
    searchResults: List<SearchResultItem>,
    searching: Boolean,
    searchError: String?,
    searchPerformed: Boolean,
    selectedDestination: SearchResultItem?,
    onSelectResult: (SearchResultItem) -> Unit,
    onStartNavigation: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.Top
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchKeyword,
                onValueChange = onSearchKeywordChange,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onStartNavigation,
                enabled = selectedDestination != null
            ) {
                Text(text = stringResource(R.string.start_navigation_button))
            }
        }

        if (searchKeyword.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.search_results_title),
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(modifier = Modifier.height(8.dp))
            when {
                searching -> Text(text = stringResource(R.string.searching))
                searchError != null -> {
                    val errorText = searchError ?: ""
                    Text(text = errorText, color = MaterialTheme.colorScheme.error)
                }
                searchPerformed && searchResults.isEmpty() -> Text(
                    text = stringResource(R.string.search_no_results)
                )
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                    ) {
                        items(searchResults) { result ->
                            OutlinedCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                                    .clickable { onSelectResult(result) }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(text = result.name, style = MaterialTheme.typography.bodyLarge)
                                    if (result.address.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = result.address,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

}

@Composable
private fun SettingsScreen(
    showGpsInfo: Boolean,
    onShowGpsInfoChange: (Boolean) -> Unit,
    pairingState: PairingUiState,
    onStartPairingClick: () -> Unit,
    streamModeSelected: Boolean,
    onSelectStreamMode: () -> Unit,
    onSelectDashboardMode: () -> Unit,
    castJpegQuality: Int,
    onCastJpegQualityChange: (Int) -> Unit,
    castGrayscale: Boolean,
    onCastGrayscaleChange: (Boolean) -> Unit,
    castRoiEnabled: Boolean,
    onCastRoiEnabledChange: (Boolean) -> Unit,
    castRoiBlockW: Int,
    castRoiBlockH: Int,
    onCastRoiBlockChange: (Int, Int) -> Unit,
    castPosterizeStep: Int,
    onCastPosterizeStepChange: (Int) -> Unit,
    castContrastPercent: Int,
    onCastContrastPercentChange: (Int) -> Unit,
    castSaturationPercent: Int,
    onCastSaturationPercentChange: (Int) -> Unit,
    castSharpenPercent: Int,
    onCastSharpenPercentChange: (Int) -> Unit,
    castStatus: String,
    castStats: String
) {
    var showPreprocessSettings by rememberSaveable { mutableStateOf(false) }

    if (showPreprocessSettings) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Top
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.settings_back),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { showPreprocessSettings = false }
            )
            Spacer(modifier = Modifier.height(20.dp))
            ImageEnhancementSettingsScreen(
                castPosterizeStep = castPosterizeStep,
                onCastPosterizeStepChange = onCastPosterizeStepChange,
                castContrastPercent = castContrastPercent,
                onCastContrastPercentChange = onCastContrastPercentChange,
                castSaturationPercent = castSaturationPercent,
                onCastSaturationPercentChange = onCastSaturationPercentChange,
                castSharpenPercent = castSharpenPercent,
                onCastSharpenPercentChange = onCastSharpenPercentChange
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Top
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = stringResource(R.string.setting_show_gps))
            Spacer(modifier = Modifier.weight(1f))
            Switch(checked = showGpsInfo, onCheckedChange = onShowGpsInfoChange)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.setting_show_gps_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.pairing_title),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = onStartPairingClick,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(
                    if (pairingState.status == PairingStatus.Idle ||
                        pairingState.status == PairingStatus.Error
                    ) {
                        R.string.pairing_scan_button
                    } else {
                        R.string.pairing_rescan_button
                    }
                )
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.pairing_status_label),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = when (pairingState.status) {
                PairingStatus.Idle -> stringResource(R.string.pairing_status_idle)
                PairingStatus.StartingHotspot -> stringResource(R.string.pairing_status_starting_hotspot)
                PairingStatus.ConnectingBluetooth -> stringResource(R.string.pairing_status_connecting_bluetooth)
                PairingStatus.ProvisioningDevice -> stringResource(R.string.pairing_status_provisioning_device)
                PairingStatus.WaitingForDevice -> stringResource(R.string.pairing_status_waiting_for_device)
                PairingStatus.DeviceReady -> stringResource(
                    R.string.pairing_status_device_ready,
                    pairingState.discoveredIp ?: "--"
                )
                PairingStatus.Error -> stringResource(
                    R.string.pairing_status_error,
                    pairingState.errorDetail ?: stringResource(R.string.pairing_error_unknown)
                )
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (pairingState.hotspotSsid.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.pairing_hotspot_value, pairingState.hotspotSsid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (pairingState.hotspotPassword.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.pairing_password_value, pairingState.hotspotPassword),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (pairingState.deviceId.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.pairing_device_id_value, pairingState.deviceId),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (pairingState.bleMac.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.pairing_ble_mac_value, pairingState.bleMac),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (pairingState.wifiMac.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.pairing_wifi_mac_value, pairingState.wifiMac),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (pairingState.discoveredIp != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.pairing_device_value,
                    pairingState.discoveredIp,
                    pairingState.discoveredPort
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.cast_title),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ModeButton(
                label = stringResource(R.string.cast_mode_stream),
                selected = streamModeSelected,
                onClick = onSelectStreamMode,
                modifier = Modifier.weight(1f)
            )
            ModeButton(
                label = stringResource(R.string.cast_mode_dashboard),
                selected = !streamModeSelected,
                onClick = onSelectDashboardMode,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(
                if (streamModeSelected) R.string.cast_mode_stream_desc
                else R.string.cast_mode_dashboard_desc
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.cast_quality_label, castJpegQuality),
            style = MaterialTheme.typography.bodyMedium
        )
        Slider(
            value = castJpegQuality.toFloat(),
            onValueChange = { value ->
                val stepped = value.roundToInt().coerceIn(0, 100)
                onCastJpegQualityChange(stepped)
            },
            valueRange = 0f..100f,
            steps = 99,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        SettingsMenuEntry(
            title = stringResource(R.string.cast_preprocess_menu_title),
            summary = stringResource(
                R.string.cast_preprocess_menu_summary,
                castPosterizeStep,
                castContrastPercent,
                castSaturationPercent,
                castSharpenPercent
            ),
            onClick = { showPreprocessSettings = true }
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = stringResource(R.string.cast_grayscale_label))
            Spacer(modifier = Modifier.weight(1f))
            Switch(checked = castGrayscale, onCheckedChange = onCastGrayscaleChange)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.cast_grayscale_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = stringResource(R.string.cast_roi_label))
            Spacer(modifier = Modifier.weight(1f))
            Switch(checked = castRoiEnabled, onCheckedChange = onCastRoiEnabledChange)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.cast_roi_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.cast_roi_block_label, castRoiBlockW, castRoiBlockH),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ModeButton(
                label = "16x16",
                selected = castRoiBlockW == 16 && castRoiBlockH == 16,
                onClick = { onCastRoiBlockChange(16, 16) },
                modifier = Modifier.weight(1f)
            )
            ModeButton(
                label = "32x16",
                selected = castRoiBlockW == 32 && castRoiBlockH == 16,
                onClick = { onCastRoiBlockChange(32, 16) },
                modifier = Modifier.weight(1f)
            )
            ModeButton(
                label = "48x32",
                selected = castRoiBlockW == 48 && castRoiBlockH == 32,
                onClick = { onCastRoiBlockChange(48, 32) },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ModeButton(
                label = "64x32",
                selected = castRoiBlockW == 64 && castRoiBlockH == 32,
                onClick = { onCastRoiBlockChange(64, 32) },
                modifier = Modifier.weight(1f)
            )
            ModeButton(
                label = "64x64",
                selected = castRoiBlockW == 64 && castRoiBlockH == 64,
                onClick = { onCastRoiBlockChange(64, 64) },
                modifier = Modifier.weight(1f)
            )
            ModeButton(
                label = "96x64",
                selected = castRoiBlockW == 96 && castRoiBlockH == 64,
                onClick = { onCastRoiBlockChange(96, 64) },
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = castStatus,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (castStats.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = castStats,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.cast_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ImageEnhancementSettingsScreen(
    castPosterizeStep: Int,
    onCastPosterizeStepChange: (Int) -> Unit,
    castContrastPercent: Int,
    onCastContrastPercentChange: (Int) -> Unit,
    castSaturationPercent: Int,
    onCastSaturationPercentChange: (Int) -> Unit,
    castSharpenPercent: Int,
    onCastSharpenPercentChange: (Int) -> Unit
) {
    Text(
        text = stringResource(R.string.cast_preprocess_menu_title),
        style = MaterialTheme.typography.titleMedium
    )
    Spacer(modifier = Modifier.height(12.dp))
    Text(
        text = stringResource(R.string.cast_posterize_label, castPosterizeStep),
        style = MaterialTheme.typography.bodyMedium
    )
    Slider(
        value = castPosterizeStep.toFloat(),
        onValueChange = { value ->
            onCastPosterizeStepChange(value.roundToInt().coerceIn(1, 32))
        },
        valueRange = 1f..32f,
        steps = 30,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(6.dp))
    Text(
        text = stringResource(R.string.cast_posterize_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(10.dp))
    Text(
        text = stringResource(R.string.cast_contrast_label, castContrastPercent),
        style = MaterialTheme.typography.bodyMedium
    )
    Slider(
        value = castContrastPercent.toFloat(),
        onValueChange = { value ->
            onCastContrastPercentChange(value.roundToInt().coerceIn(100, 220))
        },
        valueRange = 100f..220f,
        steps = 23,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(10.dp))
    Text(
        text = stringResource(R.string.cast_saturation_label, castSaturationPercent),
        style = MaterialTheme.typography.bodyMedium
    )
    Slider(
        value = castSaturationPercent.toFloat(),
        onValueChange = { value ->
            onCastSaturationPercentChange(value.roundToInt().coerceIn(100, 180))
        },
        valueRange = 100f..180f,
        steps = 15,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(10.dp))
    Text(
        text = stringResource(R.string.cast_sharpen_label, castSharpenPercent),
        style = MaterialTheme.typography.bodyMedium
    )
    Slider(
        value = castSharpenPercent.toFloat(),
        onValueChange = { value ->
            onCastSharpenPercentChange(value.roundToInt().coerceIn(0, 100))
        },
        valueRange = 0f..100f,
        steps = 19,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SettingsMenuEntry(
    title: String,
    summary: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedCard(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ModeButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedCard(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surface
                )
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun buildPairingScanOptions(prompt: String): ScanOptions {
    return ScanOptions().apply {
        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        setPrompt(prompt)
        setBeepEnabled(false)
        setCaptureActivity(QrScanActivity::class.java)
        setOrientationLocked(true)
    }
}

private fun pairingConnectStatusMessage(
    status: PairingStatus,
    errorDetail: String?
): String {
    return when (status) {
        PairingStatus.Idle -> "正在准备新的连接流程。"
        PairingStatus.StartingHotspot -> "正在创建手机热点，并准备下发给设备。"
        PairingStatus.ConnectingBluetooth -> "正在通过蓝牙连接设备。"
        PairingStatus.ProvisioningDevice -> "正在向设备发送本次连接信息。"
        PairingStatus.WaitingForDevice -> "设备已收到信息，正在等待它主动回连。"
        PairingStatus.DeviceReady -> "设备已回连成功，正在切换到副屏链路。"
        PairingStatus.Error -> errorDetail ?: "本次连接失败，正在准备自动重试。"
    }
}

@Composable
private fun rememberMapViewWithLifecycle(): MapView {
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

private fun formatLocationInfo(location: Location?): String {
    if (location == null) {
        return "GPS: -"
    }
    val timeText = if (location.time > 0) {
        DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(location.time))
    } else {
        "-"
    }
    val speedKmh = location.speed * 3.6f
    val builder = StringBuilder()
    builder.append("GPS")
        .append("\nprovider=").append(location.provider ?: "-")
        .append("\nlat=").append(String.format("%.6f", location.latitude))
        .append("\nlng=").append(String.format("%.6f", location.longitude))
        .append("\naccuracy=").append(String.format("%.1f", location.accuracy)).append("m")
        .append("\naltitude=").append(String.format("%.1f", location.altitude)).append("m")
        .append("\nspeed=").append(String.format("%.2f", location.speed))
        .append("m/s (").append(String.format("%.1f", speedKmh)).append("km/h)")
        .append("\nbearing=").append(String.format("%.1f", location.bearing)).append("°")
        .append("\ntime=").append(timeText)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        if (location.hasSpeedAccuracy()) {
            builder.append("\nspeedAcc=")
                .append(String.format("%.2f", location.speedAccuracyMetersPerSecond))
                .append("m/s")
        }
        if (location.hasBearingAccuracy()) {
            builder.append("\nbearingAcc=")
                .append(String.format("%.1f", location.bearingAccuracyDegrees))
                .append("°")
        }
        if (location.hasVerticalAccuracy()) {
            builder.append("\nverticalAcc=")
                .append(String.format("%.1f", location.verticalAccuracyMeters))
                .append("m")
        }
    }

    return builder.toString()
}

private fun PoiItem.toSearchResult(): SearchResultItem? {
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

private fun List<SearchResultItem>.appendUniquePlace(item: SearchResultItem): List<SearchResultItem> {
    val existingIndex = indexOfFirst { it.matchesPlace(item) }
    return if (existingIndex >= 0) {
        toMutableList().apply { this[existingIndex] = item }
    } else {
        this + item
    }
}

private fun List<SearchResultItem>.removePlace(item: SearchResultItem): List<SearchResultItem> {
    return filterNot { it.matchesPlace(item) }
}

private fun SearchResultItem.matchesPlace(other: SearchResultItem): Boolean {
    return lat == other.lat &&
        lng == other.lng &&
        name == other.name &&
        address == other.address
}
