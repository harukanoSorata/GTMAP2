package com.gtapp.gtmap

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.location.Location
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.MyLocationStyle
import com.amap.api.services.core.AMapException
import com.amap.api.services.core.PoiItem
import com.amap.api.services.poisearch.PoiResult
import com.amap.api.services.poisearch.PoiSearch
import com.gtapp.gtmap.screencast.Esp32Discovery
import com.gtapp.gtmap.screencast.ScreencastConfig
import com.gtapp.gtmap.screencast.ScreencastSender
import com.gtapp.gtmap.screencast.ScreencastStats
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.ScreenCaptureSource
import com.gtapp.gtmap.screencast.SpeedTestClient
import com.gtapp.gtmap.screencast.SpeedTestReport
import com.gtapp.gtmap.screencast.VideoCaptureSource
import com.gtapp.gtmap.ui.theme.GTMAPTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.coroutines.resume
import kotlin.math.max

private enum class MainTab {
    Navigation,
    Settings
}

private data class ScreenCaptureToken(
    val resultCode: Int,
    val data: Intent
)

class MainActivity : ComponentActivity() {
    private val hasLocationPermissionState = mutableStateOf(false)
    private var searchRequestId = 0
    private val screencastSender = ScreencastSender()
    private val speedTestClient = SpeedTestClient()

    private val locationPermissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = locationPermissions.any { result[it] == true }
            hasLocationPermissionState.value = granted
            if (!granted) {
                Toast.makeText(this, R.string.location_permission_required, Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ensureLocationPermission()
        setContent {
            GTMAPTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val context = this@MainActivity
                    val hasLocationPermission = hasLocationPermissionState.value
                    val mapView = rememberMapViewWithLifecycle()

                    var selectedTab by rememberSaveable { mutableStateOf(MainTab.Navigation) }
                    var showGpsInfo by rememberSaveable {
                        mutableStateOf(SettingsStore.isShowGpsInfo(context))
                    }
                    var castEnabled by rememberSaveable {
                        mutableStateOf(SettingsStore.isCastEnabled(context))
                    }
                    var castTargetIp by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastTargetIp(context))
                    }
                    var castTargetPort by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastTargetPort(context).toString())
                    }
                    var castTargetWidth by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastWidth(context).toString())
                    }
                    var castTargetHeight by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastHeight(context).toString())
                    }
                    var castKeyInterval by rememberSaveable {
                        mutableStateOf(SettingsStore.getCastKeyInterval(context).toString())
                    }
                    var castAlwaysKey by rememberSaveable {
                        mutableStateOf(SettingsStore.isCastAlwaysKey(context))
                    }
                    var castSlowMode by rememberSaveable {
                        mutableStateOf(SettingsStore.isCastSlowMode(context))
                    }
                    var castAggressive by rememberSaveable {
                        mutableStateOf(SettingsStore.isCastAggressiveCompression(context))
                    }
                    var castScreenCapture by rememberSaveable {
                        mutableStateOf(SettingsStore.isCastScreenCapture(context))
                    }
                    var castScreenCapturePrompted by rememberSaveable {
                        mutableStateOf(SettingsStore.isCastScreenCapturePrompted(context))
                    }
                    var screenCaptureToken by remember { mutableStateOf<ScreenCaptureToken?>(null) }
                    var screenCaptureRequested by remember { mutableStateOf(false) }
                    var pendingScreenCaptureEnable by remember { mutableStateOf(false) }
                    var castStats by remember { mutableStateOf<ScreencastStats?>(null) }
                    var castDiscoveryStatus by rememberSaveable { mutableStateOf("") }
                    var castDiscoveryBusy by remember { mutableStateOf(false) }
                    var speedTestRunning by remember { mutableStateOf(false) }
                    var speedTestReport by remember { mutableStateOf<SpeedTestReport?>(null) }
                    var speedTestStatus by rememberSaveable { mutableStateOf("") }
                    var captureTestRunning by remember { mutableStateOf(false) }
                    var captureTestReport by remember { mutableStateOf<CaptureTestReport?>(null) }
                    var captureTestStatus by rememberSaveable { mutableStateOf("") }
                    var videoTestRunning by remember { mutableStateOf(false) }
                    var videoTestStatus by rememberSaveable { mutableStateOf("") }
                    var videoTestUri by remember { mutableStateOf<Uri?>(null) }
                    val projectionManager = remember {
                        context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    }
                    val screenCaptureLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.StartActivityForResult()
                    ) { result ->
                        screenCaptureRequested = false
                        val data = result.data
                        if (result.resultCode == Activity.RESULT_OK && data != null) {
                            screenCaptureToken = ScreenCaptureToken(result.resultCode, data)
                            castScreenCapture = true
                            SettingsStore.setCastScreenCapture(context, true)
                            castScreenCapturePrompted = true
                            SettingsStore.setCastScreenCapturePrompted(context, true)
                        } else {
                            screenCaptureToken = null
                            castScreenCapture = false
                            SettingsStore.setCastScreenCapture(context, false)
                            castScreenCapturePrompted = true
                            SettingsStore.setCastScreenCapturePrompted(context, true)
                            Toast.makeText(
                                context,
                                R.string.cast_screen_capture_permission_denied,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    val notificationPermissionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestPermission()
                    ) { granted ->
                        if (granted && pendingScreenCaptureEnable) {
                            pendingScreenCaptureEnable = false
                            castScreenCapture = true
                            SettingsStore.setCastScreenCapture(context, true)
                            castScreenCapturePrompted = true
                            SettingsStore.setCastScreenCapturePrompted(context, true)
                            if (screenCaptureToken == null && !screenCaptureRequested) {
                                screenCaptureRequested = true
                                screenCaptureLauncher.launch(
                                    projectionManager.createScreenCaptureIntent()
                                )
                            }
                        } else if (!granted) {
                            pendingScreenCaptureEnable = false
                            castScreenCapture = false
                            SettingsStore.setCastScreenCapture(context, false)
                            Toast.makeText(
                                context,
                                R.string.cast_screen_capture_permission_denied,
                                Toast.LENGTH_SHORT
                            ).show()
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
                                pendingScreenCaptureEnable = true
                                notificationPermissionLauncher.launch(
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            }
                            granted
                        }
                    }
                    val videoPickerLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocument()
                    ) { uri ->
                        if (uri == null) {
                            return@rememberLauncherForActivityResult
                        }
                        try {
                            context.contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        } catch (_: Exception) {
                        }
                        videoTestUri = uri
                        videoTestStatus = context.getString(R.string.cast_video_test_ready)
                        if (videoTestRunning) {
                            screencastSender.stop()
                            videoTestRunning = false
                        }
                    }
                    val coroutineScope = rememberCoroutineScope()

                    var mapInitialized by remember { mutableStateOf(false) }
                    var locationListenerSet by remember { mutableStateOf(false) }
                    var lastLocation by remember { mutableStateOf<Location?>(null) }

                    var searchKeyword by rememberSaveable { mutableStateOf("") }
                    var searchResults by remember { mutableStateOf(emptyList<SearchResultItem>()) }
                    var searchError by remember { mutableStateOf<String?>(null) }
                    var searching by remember { mutableStateOf(false) }
                    var searchPerformed by remember { mutableStateOf(false) }
                    var selectedDestination by remember { mutableStateOf<SearchResultItem?>(null) }

                    val activity = this@MainActivity

                    val castStatsText = castStats?.let { stats ->
                        val frameTypeText = if (stats.keyFrame) {
                            stringResource(R.string.cast_frame_key)
                        } else {
                            stringResource(R.string.cast_frame_delta)
                        }
                        stringResource(
                            R.string.cast_stats_format,
                            stats.fps,
                            stats.kbps,
                            stats.lastFrameBytes,
                            stats.lastTiles,
                            frameTypeText
                        )
                    } ?: stringResource(R.string.cast_stats_idle)
                    val speedTestResultText = speedTestReport?.let { report ->
                        stringResource(
                            R.string.cast_speed_test_result,
                            report.upKbps,
                            report.upBytes,
                            report.downKbps,
                            report.downBytes
                        )
                    } ?: stringResource(R.string.cast_speed_test_idle)
                    val captureTestResultText = captureTestReport?.let { report ->
                        val elapsed = max(1L, report.elapsedMs)
                        val fps = report.frames * 1000f / elapsed
                        stringResource(
                            R.string.cast_capture_test_result,
                            fps,
                            report.frames,
                            elapsed
                        )
                    } ?: stringResource(R.string.cast_capture_test_idle)
                    val videoTestSelectionText = videoTestUri?.let { uri ->
                        getUriDisplayName(context, uri)
                    } ?: stringResource(R.string.cast_video_test_none)

                    DisposableEffect(Unit) {
                        screencastSender.setStatsListener { stats ->
                            activity.runOnUiThread {
                                castStats = stats
                            }
                        }
                        onDispose {
                            screencastSender.setStatsListener(null)
                        }
                    }

                    LaunchedEffect(lastLocation) {
                        screencastSender.updateFocusLocation(
                            lastLocation?.latitude,
                            lastLocation?.longitude
                        )
                    }

                    LaunchedEffect(
                        castEnabled,
                        castTargetIp,
                        castTargetPort,
                        castTargetWidth,
                        castTargetHeight,
                        castKeyInterval,
                        castAlwaysKey,
                        castSlowMode,
                        castAggressive,
                        castScreenCapture,
                        screenCaptureToken,
                        videoTestRunning,
                        mapView
                    ) {
                        if (videoTestRunning) {
                            return@LaunchedEffect
                        }
                        if (!castEnabled) {
                            screencastSender.stop()
                            return@LaunchedEffect
                        }
                        val port = parsePort(castTargetPort)
                        val width = parseIntRange(castTargetWidth, 160, 800)
                        val height = parseIntRange(castTargetHeight, 120, 800)
                        val keyInterval = parseIntRange(castKeyInterval, 1, 120)
                        if (!isValidIpv4(castTargetIp) || port == null || width == null || height == null || keyInterval == null) {
                            Toast.makeText(
                                context,
                                R.string.cast_config_invalid,
                                Toast.LENGTH_SHORT
                            ).show()
                            castEnabled = false
                            SettingsStore.setCastEnabled(context, false)
                            screencastSender.stop()
                            return@LaunchedEffect
                        }
                        val slowMode = castSlowMode
                        if (castScreenCapture && !ensureNotificationPermission()) {
                            castScreenCapture = false
                            SettingsStore.setCastScreenCapture(context, false)
                            screencastSender.stop()
                            return@LaunchedEffect
                        }
                        val aggressive = castAggressive && !slowMode
                        if (castScreenCapture && screenCaptureToken == null && !screenCaptureRequested) {
                            screenCaptureRequested = true
                            screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
                        }
                        val forceFullFrame = true
                        val effectiveKeyInterval = if (slowMode) keyInterval else max(keyInterval, 30)
                        val paletteSize = if (aggressive) 16 else 32
                        val paletteSampleStep = if (aggressive) 6 else 4
                        val packetPaceMs = if (slowMode) 40L else 0L
                        val packetBurstSize = if (slowMode) 1 else 4
                        val config = ScreencastConfig(
                            targetIp = castTargetIp,
                            targetPort = port,
                            width = width,
                            height = height,
                            fps = if (slowMode) 1 else 15,
                            tileSize = if (forceFullFrame) 16 else if (slowMode || aggressive) 16 else 8,
                            keyFrameIntervalFrames = effectiveKeyInterval,
                            alwaysKeyFrame = forceFullFrame || castAlwaysKey || slowMode,
                            forceRle = aggressive || slowMode,
                            deltaDiffDivisor = if (slowMode) 32 else if (aggressive) 8 else 32,
                            fullFrameMode = true,
                            fullFrameCodec = ScreencastProtocol.FRAME_CODEC_QOI_PAL,
                            paletteSize = paletteSize,
                            paletteSampleStep = paletteSampleStep,
                            ditherEnabled = false,
                            frameCacheSize = 20,
                            frameIntervalMsOverride = if (slowMode) 10_000L else null,
                            maxPayloadBytes = if (slowMode) 272 else 1200,
                            packetPaceMs = packetPaceMs,
                            packetBurstSize = packetBurstSize,
                            packetBurstDelayMs = if (slowMode) 0L else 0L
                        )
                        val captureSource = if (castScreenCapture && ensureNotificationPermission()) {
                            val token = screenCaptureToken
                            if (token == null) {
                                null
                            } else {
                                val projection = projectionManager.getMediaProjection(
                                    token.resultCode,
                                    token.data
                                )
                                if (projection == null) {
                                    castScreenCapture = false
                                    SettingsStore.setCastScreenCapture(context, false)
                                    Toast.makeText(
                                        context,
                                        R.string.cast_screen_capture_permission_denied,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    null
                                } else {
                                    val rectProvider = {
                                        val location = IntArray(2)
                                        mapView.getLocationOnScreen(location)
                                        if (mapView.width <= 0 || mapView.height <= 0) {
                                            null
                                        } else {
                                            Rect(
                                                location[0],
                                                location[1],
                                                location[0] + mapView.width,
                                                location[1] + mapView.height
                                            )
                                        }
                                    }
                                    ScreenCaptureSource(context, projection, rectProvider)
                                }
                            }
                        } else {
                            null
                        }
                        runCatching { screencastSender.start(mapView.map, config, captureSource) }
                            .onFailure {
                                Toast.makeText(
                                    context,
                                    R.string.cast_screen_capture_permission_denied,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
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

                    Scaffold(
                        bottomBar = {
                            BottomTabBar(
                                selectedTab = selectedTab,
                                onTabSelected = { selectedTab = it }
                            )
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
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
                                            if (location != null) {
                                                screencastSender.updateFocusLocation(
                                                    location.latitude,
                                                    location.longitude
                                                )
                                            }
                                        }
                                        locationListenerSet = true
                                    }
                                    map.isMyLocationEnabled = hasLocationPermission
                                }
                            )

                            if (selectedTab == MainTab.Navigation) {
                                NavigationOverlay(
                                    searchKeyword = searchKeyword,
                                    onSearchKeywordChange = {
                                        searchKeyword = it
                                        selectedDestination = null
                                    },
                                    searchResults = searchResults,
                                    searching = searching,
                                    searchError = searchError,
                                    searchPerformed = searchPerformed,
                                    selectedDestination = selectedDestination,
                                    onSelectResult = { result ->
                                        selectedDestination = result
                                        searchKeyword = result.name
                                        searchResults = emptyList()
                                        searchPerformed = false
                                        searchError = null
                                    },
                                    onStartNavigation = {
                                        if (!hasLocationPermission) {
                                            Toast.makeText(
                                                context,
                                                R.string.location_permission_required,
                                                Toast.LENGTH_LONG
                                            ).show()
                                            activity.ensureLocationPermission()
                                            return@NavigationOverlay
                                        }
                                        val destination = selectedDestination
                                        if (destination == null) {
                                            Toast.makeText(
                                                context,
                                                R.string.error_select_destination,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            return@NavigationOverlay
                                        }
                                        val currentLocation = lastLocation
                                        if (currentLocation == null) {
                                            Toast.makeText(
                                                context,
                                                R.string.error_location_unavailable,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            return@NavigationOverlay
                                        }
                                        activity.startRideNavigation(destination, currentLocation)
                                    }
                                )
                                if (showGpsInfo) {
                                    Text(
                                        text = formatLocationInfo(lastLocation),
                                        fontSize = 11.sp,
                                        lineHeight = 13.sp,
                                        modifier = Modifier
                                            .padding(16.dp)
                                            .background(Color(0xCCFFFFFF), RoundedCornerShape(8.dp))
                                            .padding(8.dp)
                                            .align(Alignment.BottomStart)
                                    )
                                }
                            } else {
                                SettingsScreen(
                                    showGpsInfo = showGpsInfo,
                                    onShowGpsInfoChange = { enabled ->
                                        showGpsInfo = enabled
                                        SettingsStore.setShowGpsInfo(context, enabled)
                                    },
                                    castEnabled = castEnabled,
                                    onCastEnabledChange = { enabled ->
                                        castEnabled = enabled
                                        SettingsStore.setCastEnabled(context, enabled)
                                    },
                                    castTargetIp = castTargetIp,
                                    onCastTargetIpChange = { value ->
                                        castTargetIp = value.trim()
                                        SettingsStore.setCastTargetIp(context, castTargetIp)
                                    },
                                    castTargetPort = castTargetPort,
                                    onCastTargetPortChange = { value ->
                                        val filtered = value.filter { it.isDigit() }
                                        castTargetPort = filtered
                                        val port = parsePort(filtered)
                                        if (port != null) {
                                            SettingsStore.setCastTargetPort(context, port)
                                        }
                                    },
                                    castTargetWidth = castTargetWidth,
                                    onCastTargetWidthChange = { value ->
                                        val filtered = value.filter { it.isDigit() }
                                        castTargetWidth = filtered
                                        val width = parseIntRange(filtered, 160, 800)
                                        if (width != null) {
                                            SettingsStore.setCastWidth(context, width)
                                        }
                                    },
                                    castTargetHeight = castTargetHeight,
                                    onCastTargetHeightChange = { value ->
                                        val filtered = value.filter { it.isDigit() }
                                        castTargetHeight = filtered
                                        val height = parseIntRange(filtered, 120, 800)
                                        if (height != null) {
                                            SettingsStore.setCastHeight(context, height)
                                        }
                                    },
                                    castKeyInterval = castKeyInterval,
                                    onCastKeyIntervalChange = { value ->
                                        val filtered = value.filter { it.isDigit() }
                                        castKeyInterval = filtered
                                        val interval = parseIntRange(filtered, 1, 120)
                                        if (interval != null) {
                                            SettingsStore.setCastKeyInterval(context, interval)
                                        }
                                    },
                                    castAlwaysKey = castAlwaysKey,
                                    onCastAlwaysKeyChange = { enabled ->
                                        castAlwaysKey = enabled
                                        SettingsStore.setCastAlwaysKey(context, enabled)
                                    },
                                    castSlowMode = castSlowMode,
                                    onCastSlowModeChange = { enabled ->
                                        castSlowMode = enabled
                                        SettingsStore.setCastSlowMode(context, enabled)
                                    },
                                    castAggressive = castAggressive,
                                    onCastAggressiveChange = { enabled ->
                                        castAggressive = enabled
                                        SettingsStore.setCastAggressiveCompression(context, enabled)
                                    },
                                    castScreenCapture = castScreenCapture,
                                    onCastScreenCaptureChange = { enabled ->
                                        if (!enabled || ensureNotificationPermission()) {
                                            castScreenCapture = enabled
                                            SettingsStore.setCastScreenCapture(context, enabled)
                                            castScreenCapturePrompted = true
                                            SettingsStore.setCastScreenCapturePrompted(context, true)
                                            if (enabled) {
                                                if (screenCaptureToken == null && !screenCaptureRequested) {
                                                    screenCaptureRequested = true
                                                    screenCaptureLauncher.launch(
                                                        projectionManager.createScreenCaptureIntent()
                                                    )
                                                }
                                            } else {
                                                screenCaptureToken = null
                                                screenCaptureRequested = false
                                            }
                                        }
                                    },
                                    castStatus = if (castEnabled) {
                                        stringResource(R.string.cast_status_running)
                                    } else {
                                        stringResource(R.string.cast_status_stopped)
                                    },
                                    castStats = castStatsText,
                                    speedTestRunning = speedTestRunning,
                                    speedTestStatus = speedTestStatus,
                                    speedTestResult = speedTestResultText,
                                    captureTestRunning = captureTestRunning,
                                    captureTestStatus = captureTestStatus,
                                    captureTestResult = captureTestResultText,
                                    videoTestRunning = videoTestRunning,
                                    videoTestStatus = videoTestStatus,
                                    videoTestSelection = videoTestSelectionText,
                                    castDiscoveryStatus = castDiscoveryStatus,
                                    castDiscoveryBusy = castDiscoveryBusy,
                                    onForceKeyFrame = {
                                        screencastSender.requestKeyFrame()
                                    },
                                    onSpeedTest = onSpeedTest@{
                                        if (speedTestRunning) return@onSpeedTest
                                        if (castEnabled) {
                                            speedTestStatus = context.getString(R.string.cast_speed_test_need_stop)
                                            return@onSpeedTest
                                        }
                                        if (!isValidIpv4(castTargetIp)) {
                                            speedTestStatus = context.getString(R.string.cast_speed_test_invalid)
                                            return@onSpeedTest
                                        }
                                        speedTestRunning = true
                                        speedTestReport = null
                                        speedTestStatus = context.getString(R.string.cast_speed_test_running)
                                        coroutineScope.launch {
                                            try {
                                                val report = speedTestClient.run(
                                                    targetIp = castTargetIp,
                                                    controlPort = ScreencastProtocol.CONTROL_PORT,
                                                    durationMs = 4000,
                                                    payloadSize = 1400
                                                )
                                                speedTestReport = report
                                                speedTestStatus = context.getString(R.string.cast_speed_test_done)
                                            } catch (_: Exception) {
                                                speedTestStatus = context.getString(R.string.cast_speed_test_failed)
                                            } finally {
                                                speedTestRunning = false
                                            }
                                        }
                                    },
                                    onCaptureTest = onCaptureTest@{
                                        if (captureTestRunning) return@onCaptureTest
                                        if (castEnabled) {
                                            captureTestStatus = context.getString(R.string.cast_capture_test_need_stop)
                                            return@onCaptureTest
                                        }
                                        captureTestRunning = true
                                        captureTestReport = null
                                        captureTestStatus = context.getString(R.string.cast_capture_test_running)
                                        coroutineScope.launch {
                                            try {
                                                val report = runMapCaptureTest(mapView.map, 2000L)
                                                captureTestReport = report
                                                captureTestStatus = context.getString(R.string.cast_capture_test_done)
                                            } catch (_: Exception) {
                                                captureTestStatus = context.getString(R.string.cast_capture_test_failed)
                                            } finally {
                                                captureTestRunning = false
                                            }
                                        }
                                    },
                                    onPickVideo = {
                                        videoPickerLauncher.launch(arrayOf("video/*"))
                                    },
                                    onToggleVideoTest = onVideoTest@{
                                        if (castEnabled) {
                                            videoTestStatus = context.getString(R.string.cast_video_test_need_stop)
                                            return@onVideoTest
                                        }
                                        val uri = videoTestUri
                                        if (!videoTestRunning) {
                                            if (uri == null) {
                                                videoTestStatus = context.getString(R.string.cast_video_test_select_first)
                                                return@onVideoTest
                                            }
                                            val port = parsePort(castTargetPort)
                                            val width = parseIntRange(castTargetWidth, 160, 800)
                                            val height = parseIntRange(castTargetHeight, 120, 800)
                                            if (!isValidIpv4(castTargetIp) || port == null || width == null || height == null) {
                                                videoTestStatus = context.getString(R.string.cast_config_invalid)
                                                return@onVideoTest
                                            }
                                            val slowMode = castSlowMode
                                            val aggressive = castAggressive && !slowMode
                                            val paletteSize = if (aggressive) 16 else 32
                                            val paletteSampleStep = if (aggressive) 6 else 4
                                            val config = ScreencastConfig(
                                                targetIp = castTargetIp,
                                                targetPort = port,
                                                width = width,
                                                height = height,
                                                fps = 10,
                                                tileSize = 16,
                                                keyFrameIntervalFrames = 30,
                                                alwaysKeyFrame = true,
                                                forceRle = aggressive,
                                                deltaDiffDivisor = 32,
                                                fullFrameMode = true,
                                                fullFrameCodec = ScreencastProtocol.FRAME_CODEC_QOI_PAL,
                                                paletteSize = paletteSize,
                                                paletteSampleStep = paletteSampleStep,
                                                ditherEnabled = false,
                                                frameCacheSize = 20,
                                                maxPayloadBytes = 1200,
                                                packetPaceMs = 0L,
                                                packetBurstSize = 4,
                                                packetBurstDelayMs = 0L
                                            )
                                            val captureSource = VideoCaptureSource(
                                                context = context,
                                                uri = uri,
                                                targetWidth = width,
                                                targetHeight = height,
                                                fps = 10,
                                                loop = true
                                            )
                                            videoTestStatus = context.getString(R.string.cast_video_test_running)
                                            videoTestRunning = true
                                            runCatching {
                                                screencastSender.start(mapView.map, config, captureSource)
                                            }.onFailure {
                                                videoTestRunning = false
                                                videoTestStatus = context.getString(R.string.cast_video_test_failed)
                                            }
                                        } else {
                                            screencastSender.stop()
                                            videoTestRunning = false
                                            videoTestStatus = context.getString(R.string.cast_video_test_stopped)
                                        }
                                    },
                                    onDiscoverDevice = {
                                        if (!castDiscoveryBusy) {
                                            castDiscoveryBusy = true
                                            castDiscoveryStatus = context.getString(R.string.cast_discovery_searching)
                                            coroutineScope.launch {
                                                try {
                                                    val results = Esp32Discovery(context).discover()
                                                    if (results.isNotEmpty()) {
                                                        val device = results.first()
                                                        castTargetIp = device.ip
                                                        castTargetPort = device.port.toString()
                                                        SettingsStore.setCastTargetIp(context, device.ip)
                                                        SettingsStore.setCastTargetPort(context, device.port)
                                                        val width = device.width
                                                        val height = device.height
                                                        if (width != null && height != null) {
                                                            castTargetWidth = width.toString()
                                                            castTargetHeight = height.toString()
                                                            SettingsStore.setCastWidth(context, width)
                                                            SettingsStore.setCastHeight(context, height)
                                                        }
                                                        castDiscoveryStatus = context.getString(
                                                            R.string.cast_discovery_found,
                                                            device.ip,
                                                            device.port
                                                        )
                                                    } else {
                                                        castDiscoveryStatus =
                                                            context.getString(R.string.cast_discovery_not_found)
                                                    }
                                                } catch (_: Exception) {
                                                    castDiscoveryStatus =
                                                        context.getString(R.string.cast_discovery_error)
                                                } finally {
                                                    castDiscoveryBusy = false
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        screencastSender.stop()
    }

    private fun ensureLocationPermission() {
        if (hasLocationPermission()) {
            hasLocationPermissionState.value = true
        } else {
            locationPermissionLauncher.launch(locationPermissions)
        }
    }

    private fun hasLocationPermission(): Boolean {
        return locationPermissions.any { permission ->
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun parsePort(input: String): Int? {
        val port = input.toIntOrNull() ?: return null
        return if (port in 1..65535) port else null
    }

    private fun parseIntRange(input: String, min: Int, max: Int): Int? {
        val value = input.toIntOrNull() ?: return null
        return if (value in min..max) value else null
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

    private fun startRideNavigation(destination: SearchResultItem, startLocation: Location) {
        val intent = Intent(this, RideNaviActivity::class.java).apply {
            putExtra(RideNaviActivity.EXTRA_START_LAT, startLocation.latitude)
            putExtra(RideNaviActivity.EXTRA_START_LNG, startLocation.longitude)
            putExtra(RideNaviActivity.EXTRA_END_LAT, destination.lat)
            putExtra(RideNaviActivity.EXTRA_END_LNG, destination.lng)
        }
        startActivity(intent)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
}

@Composable
private fun BottomTabBar(
    selectedTab: MainTab,
    onTabSelected: (MainTab) -> Unit
) {
    Surface(tonalElevation = 2.dp) {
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
            androidx.compose.material3.Button(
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
    castEnabled: Boolean,
    onCastEnabledChange: (Boolean) -> Unit,
    castTargetIp: String,
    onCastTargetIpChange: (String) -> Unit,
    castTargetPort: String,
    onCastTargetPortChange: (String) -> Unit,
    castTargetWidth: String,
    onCastTargetWidthChange: (String) -> Unit,
    castTargetHeight: String,
    onCastTargetHeightChange: (String) -> Unit,
    castKeyInterval: String,
    onCastKeyIntervalChange: (String) -> Unit,
    castAlwaysKey: Boolean,
    onCastAlwaysKeyChange: (Boolean) -> Unit,
    castSlowMode: Boolean,
    onCastSlowModeChange: (Boolean) -> Unit,
    castAggressive: Boolean,
    onCastAggressiveChange: (Boolean) -> Unit,
    castScreenCapture: Boolean,
    onCastScreenCaptureChange: (Boolean) -> Unit,
    castStatus: String,
    castStats: String,
    speedTestRunning: Boolean,
    speedTestStatus: String,
    speedTestResult: String,
    captureTestRunning: Boolean,
    captureTestStatus: String,
    captureTestResult: String,
    videoTestRunning: Boolean,
    videoTestStatus: String,
    videoTestSelection: String,
    castDiscoveryStatus: String,
    castDiscoveryBusy: Boolean,
    onForceKeyFrame: () -> Unit,
    onSpeedTest: () -> Unit,
    onCaptureTest: () -> Unit,
    onPickVideo: () -> Unit,
    onToggleVideoTest: () -> Unit,
    onDiscoverDevice: () -> Unit
) {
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
            text = stringResource(R.string.cast_title),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = castTargetIp,
            onValueChange = onCastTargetIpChange,
            label = { Text(stringResource(R.string.cast_ip_label)) },
            placeholder = { Text(stringResource(R.string.cast_ip_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = castTargetPort,
            onValueChange = onCastTargetPortChange,
            label = { Text(stringResource(R.string.cast_port_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        androidx.compose.material3.Button(
            onClick = onDiscoverDevice,
            enabled = !castDiscoveryBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            val text = if (castDiscoveryBusy) {
                stringResource(R.string.cast_discovery_searching)
            } else {
                stringResource(R.string.cast_discovery_button)
            }
            Text(text = text)
        }
        if (castDiscoveryStatus.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = castDiscoveryStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = castTargetWidth,
            onValueChange = onCastTargetWidthChange,
            label = { Text(stringResource(R.string.cast_width_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = castTargetHeight,
            onValueChange = onCastTargetHeightChange,
            label = { Text(stringResource(R.string.cast_height_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = castKeyInterval,
            onValueChange = onCastKeyIntervalChange,
            label = { Text(stringResource(R.string.cast_key_interval_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = stringResource(R.string.cast_always_key_label))
            Spacer(modifier = Modifier.weight(1f))
            Switch(checked = castAlwaysKey, onCheckedChange = onCastAlwaysKeyChange)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = stringResource(R.string.cast_slow_mode_label))
            Spacer(modifier = Modifier.weight(1f))
            Switch(checked = castSlowMode, onCheckedChange = onCastSlowModeChange)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = stringResource(R.string.cast_aggressive_label))
            Spacer(modifier = Modifier.weight(1f))
            Switch(checked = castAggressive, onCheckedChange = onCastAggressiveChange)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = stringResource(R.string.cast_screen_capture_label))
            Spacer(modifier = Modifier.weight(1f))
            Switch(checked = castScreenCapture, onCheckedChange = onCastScreenCaptureChange)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.cast_screen_capture_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        androidx.compose.material3.Button(
            onClick = onForceKeyFrame,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = stringResource(R.string.cast_force_key_button))
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = stringResource(R.string.cast_enable_label))
            Spacer(modifier = Modifier.weight(1f))
            Switch(checked = castEnabled, onCheckedChange = onCastEnabledChange)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = castStatus,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = castStats,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.cast_speed_test_title),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(modifier = Modifier.height(6.dp))
        androidx.compose.material3.Button(
            onClick = onSpeedTest,
            enabled = !speedTestRunning && !castEnabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            val text = if (speedTestRunning) {
                stringResource(R.string.cast_speed_test_running)
            } else {
                stringResource(R.string.cast_speed_test_button)
            }
            Text(text = text)
        }
        if (speedTestStatus.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = speedTestStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = speedTestResult,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (castEnabled) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.cast_speed_test_need_stop),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.cast_capture_test_title),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(modifier = Modifier.height(6.dp))
        androidx.compose.material3.Button(
            onClick = onCaptureTest,
            enabled = !captureTestRunning && !castEnabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            val text = if (captureTestRunning) {
                stringResource(R.string.cast_capture_test_running)
            } else {
                stringResource(R.string.cast_capture_test_button)
            }
            Text(text = text)
        }
        if (captureTestStatus.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = captureTestStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = captureTestResult,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (castEnabled) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.cast_capture_test_need_stop),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.cast_video_test_title),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.cast_video_test_selected, videoTestSelection),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.material3.Button(
                onClick = onPickVideo,
                enabled = !videoTestRunning,
                modifier = Modifier.weight(1f)
            ) {
                Text(text = stringResource(R.string.cast_video_test_select))
            }
            Spacer(modifier = Modifier.width(8.dp))
            androidx.compose.material3.Button(
                onClick = onToggleVideoTest,
                enabled = !castEnabled,
                modifier = Modifier.weight(1f)
            ) {
                val text = if (videoTestRunning) {
                    stringResource(R.string.cast_video_test_stop)
                } else {
                    stringResource(R.string.cast_video_test_start)
                }
                Text(text = text)
            }
        }
        if (videoTestStatus.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = videoTestStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (castEnabled) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.cast_video_test_need_stop),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.cast_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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

private fun getUriDisplayName(context: Context, uri: Uri): String {
    val resolver = context.contentResolver
    resolver.query(uri, null, null, null, null)?.use { cursor ->
        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (nameIndex >= 0 && cursor.moveToFirst()) {
            val name = cursor.getString(nameIndex)
            if (!name.isNullOrBlank()) {
                return name
            }
        }
    }
    return uri.lastPathSegment ?: uri.toString()
}

private data class CaptureTestReport(
    val frames: Int,
    val elapsedMs: Long
)

private suspend fun runMapCaptureTest(amap: com.amap.api.maps.AMap, durationMs: Long): CaptureTestReport {
    val start = SystemClock.elapsedRealtime()
    var frames = 0
    while (SystemClock.elapsedRealtime() - start < durationMs) {
        val bitmap = captureMapBitmap(amap)
        if (bitmap != null) {
            frames++
            bitmap.recycle()
        } else {
            delay(10)
        }
    }
    val elapsed = max(1L, SystemClock.elapsedRealtime() - start)
    return CaptureTestReport(frames, elapsed)
}

private suspend fun captureMapBitmap(amap: com.amap.api.maps.AMap): Bitmap? {
    return withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            var done = false
            amap.getMapScreenShot(object : com.amap.api.maps.AMap.OnMapScreenShotListener {
                override fun onMapScreenShot(bitmap: Bitmap?) {
                    if (done) return
                    done = true
                    cont.resume(bitmap)
                }

                override fun onMapScreenShot(bitmap: Bitmap?, status: Int) {
                    if (done) return
                    done = true
                    cont.resume(bitmap)
                }
            })
        }
    }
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
