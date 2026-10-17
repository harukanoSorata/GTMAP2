package com.gtapp.gtmap

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.gtapp.gtmap.core.GtLog
import com.amap.api.maps.AMapException
import com.amap.api.maps.model.LatLng
import com.amap.api.navi.AMapNavi
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.SimpleNaviListener
import com.amap.api.navi.enums.AMapNaviViewShowMode
import com.amap.api.navi.enums.NaviType
import com.amap.api.navi.enums.TransportType
import com.amap.api.navi.enums.TravelStrategy
import com.amap.api.navi.model.AMapCalcRouteResult
import com.amap.api.navi.model.AMapNaviLocation
import com.amap.api.navi.model.AMapNaviPath
import com.amap.api.navi.model.AMapTravelInfo
import com.amap.api.navi.model.NaviInfo
import com.amap.api.navi.model.NaviLatLng
import com.amap.api.navi.model.NaviPoi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

enum class RideNaviRouteStatus {
    Idle,
    WaitingLocation,
    Planning,
    Ready,
    Navigating,
    Failed
}

enum class RideRouteOptionKind {
    GoodRide,
    SmallRoad,
    AvoidSmallRoad
}

data class RideRouteOption(
    val routeId: Int,
    val kind: RideRouteOptionKind,
    val path: AMapNaviPath,
    val distanceKm: Double,
    val timeMinutes: Int,
    val turnDensity: Double
)

data class RideNaviUiState(
    val destination: NaviLatLng? = null,
    val routeStatus: RideNaviRouteStatus = RideNaviRouteStatus.Idle,
    val naviReady: Boolean = false,
    val pendingRoute: Boolean = false,
    val routeReady: Boolean = false,
    val naviStarted: Boolean = false,
    val isSimulating: Boolean = false,
    val gpsStarted: Boolean = false,
    val requiredViewLoaded: Boolean = false,
    val lastNaviLocation: AMapNaviLocation? = null,
    val naviPath: AMapNaviPath? = null,
    val routeOptions: List<RideRouteOption> = emptyList(),
    val selectedRouteId: Int? = null,
    val naviInfo: NaviInfo? = null,
    val routeDistanceKm: Double? = null,
    val routeTimeMinutes: Int? = null,
    val initFailed: Boolean = false
)

data class RideNaviDisplayState(
    val naviMode: Int? = null,
    val showMode: Int? = null,
    val mapType: Int? = null,
    val trafficLine: Boolean? = null,
    val tilt: Int? = null,
    val zoom: Float? = null
) {
    fun mergeFrom(other: RideNaviDisplayState): RideNaviDisplayState {
        return RideNaviDisplayState(
            naviMode = other.naviMode ?: naviMode,
            showMode = other.showMode ?: showMode,
            mapType = other.mapType ?: mapType,
            trafficLine = other.trafficLine ?: trafficLine,
            tilt = other.tilt ?: tilt,
            zoom = other.zoom ?: zoom
        )
    }

    val isNightMode: Boolean?
        get() = mapType?.let { it == MAP_TYPE_NIGHT }

    companion object {
        const val MAP_TYPE_NIGHT = 3
        const val MAP_TYPE_DAY = 4
    }
}

object RideNaviSession {
    private val viewLock = Any()
    private val attachedViewIds = linkedSetOf<String>()
    private val loadedViewIds = linkedSetOf<String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _uiState = MutableStateFlow(RideNaviUiState())
    private val _displayState = MutableStateFlow(
        RideNaviDisplayState(
            naviMode = AMapNaviView.CAR_UP_MODE,
            showMode = AMapNaviViewShowMode.SHOW_MODE_LOCK_CAR,
            trafficLine = true,
            tilt = DEFAULT_NAVI_TILT,
            zoom = DEFAULT_NAVI_ZOOM
        )
    )

    private var aMapNavi: AMapNavi? = null
    private var endPoint: NaviLatLng? = null
    private var locationPermissionGranted = false
    private var requiredLoadedViewId: String? = null
    private var routeAttemptSeq = 0L
    private var activeRouteAttemptId: Long? = null
    private var lastLocationDiagAtMs = 0L

    val uiState: StateFlow<RideNaviUiState> = _uiState.asStateFlow()
    val displayState: StateFlow<RideNaviDisplayState> = _displayState.asStateFlow()

    fun ensureInitialized(context: Context): Boolean {
        if (aMapNavi != null) {
            diag("ensureInitialized reuse existing navi")
            return true
        }
        return try {
            diag("ensureInitialized create AMapNavi")
            AMapNavi.getInstance(context.applicationContext).also { navi ->
                navi.setIsNaviTravelView(true)
                navi.addAMapNaviListener(naviListener)
                navi.setUseInnerVoice(true, true)
                navi.setTravelInfo(AMapTravelInfo(TransportType.Ride))
                aMapNavi = navi
            }
            _uiState.value = _uiState.value.copy(initFailed = false)
            diag("ensureInitialized success")
            true
        } catch (error: AMapException) {
            diag("ensureInitialized failed error=${error.errorMessage} message=${error.message}")
            _uiState.value = _uiState.value.copy(
                initFailed = true,
                routeStatus = RideNaviRouteStatus.Failed,
                naviReady = false
            )
            false
        }
    }

    fun requestNavigation(
        context: Context,
        destination: NaviLatLng,
        hasLocationPermission: Boolean,
        requiredViewId: String? = null
    ): Boolean {
        if (!ensureInitialized(context)) {
            diag("requestNavigation abort init failed dest=${formatLatLng(destination)}")
            return false
        }
        if (hasLocationPermission) {
            locationPermissionGranted = true
        }

        val state = _uiState.value
        val destinationChanged = !sameDestination(endPoint, destination)
        val needsRetry = !state.routeReady || state.routeStatus == RideNaviRouteStatus.Failed
        diag(
            "requestNavigation dest=${formatLatLng(destination)} requiredView=$requiredViewId " +
                "permission=$hasLocationPermission destinationChanged=$destinationChanged needsRetry=$needsRetry " +
                "state=${state.summary()}"
        )

        if (destinationChanged || needsRetry) {
            val cleanedForReplan = cleanupBeforeRouteReplacement(
                state = state,
                destinationChanged = destinationChanged,
                needsRetry = needsRetry
            )
            endPoint = destination
            requiredLoadedViewId = requiredViewId
            val current = _uiState.value
            _uiState.value = current.copy(
                destination = destination,
                routeStatus = RideNaviRouteStatus.WaitingLocation,
                pendingRoute = false,
                routeReady = false,
                naviStarted = false,
                isSimulating = false,
                gpsStarted = if (cleanedForReplan) false else current.gpsStarted,
                lastNaviLocation = if (cleanedForReplan) null else current.lastNaviLocation,
                naviPath = null,
                routeOptions = emptyList(),
                selectedRouteId = null,
                naviInfo = null,
                routeDistanceKm = null,
                routeTimeMinutes = null,
                requiredViewLoaded = isRequiredViewLoaded(),
                initFailed = false
            )
        } else if (state.destination == null || state.requiredViewLoaded != isRequiredViewLoaded()) {
            endPoint = destination
            requiredLoadedViewId = requiredViewId
            _uiState.value = state.copy(
                destination = destination,
                requiredViewLoaded = isRequiredViewLoaded()
            )
        } else {
            endPoint = destination
            requiredLoadedViewId = requiredViewId
        }

        startGpsIfNeeded()
        requestRouteIfPossible()
        diag("requestNavigation done state=${_uiState.value.summary()}")
        return true
    }

    private fun cleanupBeforeRouteReplacement(
        state: RideNaviUiState,
        destinationChanged: Boolean,
        needsRetry: Boolean
    ): Boolean {
        val hasPreviousRouteSession =
            state.destination != null ||
                state.pendingRoute ||
                state.routeReady ||
                state.naviStarted ||
                state.isSimulating
        if (!hasPreviousRouteSession) {
            return false
        }

        activeRouteAttemptId = null
        val navi = aMapNavi
        // 重规划前切断旧导航和旧 GPS 流，避免高德内部保留旧路线/模拟定位后污染下一次算路。
        val stopNaviOk = runCatching {
            navi?.stopNavi()
            true
        }.getOrDefault(false)
        val stopGpsOk = runCatching { navi?.stopGPS() == true }.getOrDefault(false)
        val stopSpeakOk = runCatching {
            navi?.stopSpeak()
            true
        }.getOrDefault(false)
        diag(
            "requestNavigation cleanupBeforeReplan destinationChanged=$destinationChanged " +
                "needsRetry=$needsRetry stopNavi=$stopNaviOk stopGPS=$stopGpsOk " +
                "stopSpeak=$stopSpeakOk previous=${state.summary()}"
        )
        return true
    }

    fun onLocationPermissionAvailable(context: Context) {
        if (!ensureInitialized(context)) {
            diag("onLocationPermissionAvailable abort init failed")
            return
        }
        locationPermissionGranted = true
        diag("onLocationPermissionAvailable")
        startGpsIfNeeded()
        requestRouteIfPossible()
    }

    fun attachView(viewId: String) {
        synchronized(viewLock) {
            attachedViewIds += viewId
        }
        diag("attachView view=$viewId views=${viewSetSummary()}")
        refreshRequiredViewLoaded()
    }

    fun detachView(viewId: String) {
        synchronized(viewLock) {
            attachedViewIds -= viewId
            loadedViewIds -= viewId
        }
        diag("detachView view=$viewId views=${viewSetSummary()}")
        refreshRequiredViewLoaded()
    }

    fun markViewLoaded(viewId: String) {
        synchronized(viewLock) {
            attachedViewIds += viewId
            loadedViewIds += viewId
        }
        diag("markViewLoaded view=$viewId views=${viewSetSummary()}")
        refreshRequiredViewLoaded()
    }

    fun updateDisplayState(snapshot: RideNaviDisplayState) {
        val merged = _displayState.value.mergeFrom(snapshot)
        if (merged != _displayState.value) {
            _displayState.value = merged
        }
    }

    // 副屏/Service 入口没有 Compose 状态，统一从持久化的 APP 深色设置补齐地图日夜状态。
    fun syncDarkModeFromSettings(context: Context) {
        val isDarkMode = SettingsStore.isDarkModeEnabled(context)
        SettingsStore.syncAmapNaviDayNightMode(context, isDarkMode)
        val mapType = if (isDarkMode) {
            RideNaviDisplayState.MAP_TYPE_NIGHT
        } else {
            RideNaviDisplayState.MAP_TYPE_DAY
        }
        updateDisplayState(RideNaviDisplayState(mapType = mapType))
    }

    fun toggleCurrentThemeAfterNaviStart(context: Context, targetNight: Boolean, reason: String) {
        diag("toggleCurrentThemeAfterNaviStart reason=$reason targetNight=$targetNight")
        applyNaviThemeForToggle(context, !targetNight)
        mainHandler.postDelayed(
            { applyNaviThemeForToggle(context, targetNight) },
            NAVI_THEME_TOGGLE_BACK_DELAY_MS
        )
    }

    private fun applyNaviThemeForToggle(context: Context, isNight: Boolean) {
        SettingsStore.syncAmapNaviDayNightMode(context, isNight)
        updateDisplayState(
            RideNaviDisplayState(
                mapType = if (isNight) {
                    RideNaviDisplayState.MAP_TYPE_NIGHT
                } else {
                    RideNaviDisplayState.MAP_TYPE_DAY
                }
            )
        )
    }

    fun currentDestination(): NaviLatLng? = endPoint ?: _uiState.value.destination

    fun setPerspectiveMode(useThreeDimensionalView: Boolean) {
        updateDisplayState(
            RideNaviDisplayState(
                naviMode = if (useThreeDimensionalView) {
                    AMapNaviView.CAR_UP_MODE
                } else {
                    AMapNaviView.NORTH_UP_MODE
                },
                tilt = if (useThreeDimensionalView) DEFAULT_NAVI_TILT else 0
            )
        )
    }

    fun adjustZoom(delta: Int) {
        val currentZoom = _displayState.value.zoom ?: DEFAULT_NAVI_ZOOM
        val nextZoom = normalizeNaviZoom(currentZoom + delta)
        if (abs(nextZoom - currentZoom) < NAVI_ZOOM_EPSILON) {
            return
        }
        updateDisplayState(RideNaviDisplayState(zoom = nextZoom))
    }

    fun setZoom(zoom: Float) {
        val currentZoom = _displayState.value.zoom ?: DEFAULT_NAVI_ZOOM
        val nextZoom = normalizeNaviZoom(zoom)
        if (abs(nextZoom - currentZoom) < NAVI_ZOOM_EPSILON) {
            return
        }
        updateDisplayState(RideNaviDisplayState(zoom = nextZoom))
    }

    fun selectRoute(routeId: Int): Boolean {
        val current = _uiState.value
        diag("selectRoute request routeId=$routeId state=${current.summary()}")
        val selectedOption = current.routeOptions.firstOrNull { it.routeId == routeId } ?: run {
            diag("selectRoute rejected missing routeId=$routeId options=${current.routeOptions.map { it.routeId }}")
            return false
        }
        if (current.selectedRouteId == routeId) {
            diag("selectRoute already selected routeId=$routeId")
            return true
        }
        val applied = if (current.routeOptions.size > 1) {
            runCatching { aMapNavi?.selectRouteId(routeId) }.getOrDefault(false) == true
        } else {
            true
        }
        if (!applied && current.routeOptions.size > 1) {
            diag("selectRoute failed sdkRejected routeId=$routeId optionCount=${current.routeOptions.size}")
            return false
        }
        _uiState.value = current.copy(
            selectedRouteId = routeId,
            naviPath = selectedOption.path,
            routeDistanceKm = selectedOption.distanceKm,
            routeTimeMinutes = selectedOption.timeMinutes
        )
        if (!current.naviStarted) {
            updateDisplayState(
                RideNaviDisplayState(showMode = AMapNaviViewShowMode.SHOW_MODE_DISPLAY_OVERVIEW)
            )
        }
        diag("selectRoute success routeId=$routeId applied=$applied")
        return true
    }

    fun endNavigation(stopGps: Boolean = true) {
        diag("endNavigation begin stopGps=$stopGps state=${_uiState.value.summary()}")
        activeRouteAttemptId = null
        requiredLoadedViewId = null
        endPoint = null
        val navi = aMapNavi
        val stopNaviResult = runCatching { navi?.stopNavi() }
        val current = _uiState.value
        val gpsStarted = if (stopGps) {
            val stopGpsResult = runCatching { navi?.stopGPS() }
            diag("endNavigation stopNavi=${stopNaviResult.isSuccess} stopGPS=${stopGpsResult.isSuccess} restartGps=false")
            false
        } else {
            val stopGpsResult = runCatching { navi?.stopGPS() }
            if (locationPermissionGranted && current.naviReady) {
                val restarted = navi?.startGPS() == true
                diag(
                    "endNavigation stopNavi=${stopNaviResult.isSuccess} stopGPS=${stopGpsResult.isSuccess} " +
                        "restartGps=$restarted"
                )
                restarted
            } else {
                diag(
                    "endNavigation stopNavi=${stopNaviResult.isSuccess} stopGPS=${stopGpsResult.isSuccess} " +
                        "restartGps=false permission=$locationPermissionGranted naviReady=${current.naviReady}"
                )
                false
            }
        }
        _uiState.value = current.copy(
            destination = null,
            routeStatus = RideNaviRouteStatus.Idle,
            pendingRoute = false,
            routeReady = false,
            naviStarted = false,
            isSimulating = false,
            gpsStarted = gpsStarted,
            requiredViewLoaded = false,
            lastNaviLocation = null,
            naviPath = null,
            routeOptions = emptyList(),
            selectedRouteId = null,
            naviInfo = null,
            routeDistanceKm = null,
            routeTimeMinutes = null,
            initFailed = false
        )
        updateDisplayState(
            RideNaviDisplayState(
                showMode = AMapNaviViewShowMode.SHOW_MODE_LOCK_CAR
            )
        )
        diag("endNavigation done state=${_uiState.value.summary()}")
    }

    fun startGpsNavigation(): Boolean {
        val navi = aMapNavi ?: return false
        val state = _uiState.value
        diag("startGpsNavigation request state=${state.summary()}")
        if (!canStartNavigationWithCurrentView(state)) {
            diag(
                "startGpsNavigation rejected routeReady=${state.routeReady} dest=${formatLatLng(state.destination)} " +
                    "requiredViewLoaded=${state.requiredViewLoaded} requiredView=$requiredLoadedViewId " +
                    "attached=${isRequiredViewAttached()} views=${viewSetSummary()}"
            )
            return false
        }
        if (state.naviStarted && !state.isSimulating) {
            updateDisplayState(
                RideNaviDisplayState(showMode = AMapNaviViewShowMode.SHOW_MODE_LOCK_CAR)
            )
            return true
        }
        state.selectedRouteId?.let { routeId ->
            if (state.routeOptions.size > 1) {
                runCatching { navi.selectRouteId(routeId) }
            }
        }
        runCatching { navi.stopNavi() }
        val gpsStarted = if (state.gpsStarted) {
            true
        } else {
            navi.startGPS() == true
        }
        if (!gpsStarted) {
            diag("startGpsNavigation failed startGPS=false")
            _uiState.value = state.copy(
                gpsStarted = false,
                routeStatus = RideNaviRouteStatus.Failed
            )
            return false
        }
        requiredLoadedViewId = null
        val started = runCatching { navi.startNavi(NaviType.GPS) }.getOrDefault(false)
        diag("startGpsNavigation startNavi=$started gpsStarted=$gpsStarted selectedRoute=${state.selectedRouteId}")
        _uiState.value = state.copy(
            naviStarted = started,
            isSimulating = false,
            gpsStarted = gpsStarted,
            requiredViewLoaded = true,
            routeStatus = if (started) {
                RideNaviRouteStatus.Navigating
            } else {
                state.routeStatus
            }
        )
        if (started) {
            updateDisplayState(
                RideNaviDisplayState(showMode = AMapNaviViewShowMode.SHOW_MODE_LOCK_CAR)
            )
        }
        return started
    }

    fun startSimulationNavigation(speedKmh: Int = DEFAULT_RIDE_EMULATOR_SPEED_KMH): Boolean {
        val navi = aMapNavi ?: return false
        val state = _uiState.value
        diag("startSimulationNavigation request speed=$speedKmh state=${state.summary()}")
        if (!canStartNavigationWithCurrentView(state)) {
            diag(
                "startSimulationNavigation rejected routeReady=${state.routeReady} dest=${formatLatLng(state.destination)} " +
                    "requiredViewLoaded=${state.requiredViewLoaded} requiredView=$requiredLoadedViewId " +
                    "attached=${isRequiredViewAttached()} views=${viewSetSummary()}"
            )
            return false
        }
        if (state.isSimulating && state.naviStarted) {
            return true
        }
        state.selectedRouteId?.let { routeId ->
            if (state.routeOptions.size > 1) {
                runCatching { navi.selectRouteId(routeId) }
            }
        }
        runCatching { navi.stopNavi() }
        runCatching { navi.stopGPS() }
        runCatching { navi.setEmulatorNaviSpeed(speedKmh.coerceIn(10, 50)) }
        requiredLoadedViewId = null
        val started = runCatching { navi.startNavi(NaviType.EMULATOR) }.getOrDefault(false)
        diag("startSimulationNavigation startNavi=$started selectedRoute=${state.selectedRouteId}")
        _uiState.value = state.copy(
            naviStarted = started,
            isSimulating = started,
            gpsStarted = false,
            requiredViewLoaded = true,
            routeStatus = if (started) {
                RideNaviRouteStatus.Navigating
            } else {
                state.routeStatus
            }
        )
        if (started) {
            updateDisplayState(
                RideNaviDisplayState(showMode = AMapNaviViewShowMode.SHOW_MODE_LOCK_CAR)
            )
        }
        return started
    }

    private fun hasLoadedView(): Boolean {
        return synchronized(viewLock) {
            loadedViewIds.isNotEmpty()
        }
    }

    private fun isRequiredViewAttached(): Boolean {
        val requiredView = requiredLoadedViewId ?: return synchronized(viewLock) {
            attachedViewIds.isNotEmpty()
        }
        return synchronized(viewLock) {
            requiredView in attachedViewIds
        }
    }

    private fun isRequiredViewLoaded(): Boolean {
        val requiredView = requiredLoadedViewId ?: return hasLoadedView()
        return synchronized(viewLock) {
            requiredView in loadedViewIds
        }
    }

    private fun canStartNavigationWithCurrentView(state: RideNaviUiState): Boolean {
        if (!state.routeReady || state.destination == null) {
            return false
        }
        if (state.requiredViewLoaded) {
            return true
        }
        return requiredLoadedViewId == RideNaviPresentation.VIEW_ID && isRequiredViewAttached()
    }

    private fun refreshRequiredViewLoaded() {
        val current = _uiState.value
        val loaded = isRequiredViewLoaded()
        if (current.requiredViewLoaded != loaded) {
            diag("refreshRequiredViewLoaded $loaded required=$requiredLoadedViewId views=${viewSetSummary()}")
            _uiState.value = current.copy(requiredViewLoaded = loaded)
        }
    }

    private fun startGpsIfNeeded() {
        val state = _uiState.value
        if (!locationPermissionGranted || !state.naviReady || state.gpsStarted) {
            diag(
                "startGpsIfNeeded skip permission=$locationPermissionGranted " +
                    "naviReady=${state.naviReady} gpsStarted=${state.gpsStarted}"
            )
            return
        }
        val started = aMapNavi?.startGPS() == true
        diag("startGpsIfNeeded startGPS=$started state=${state.summary()}")
        _uiState.value = state.copy(
            gpsStarted = started,
            routeStatus = when {
                !started -> RideNaviRouteStatus.Failed
                state.destination != null && !state.routeReady -> RideNaviRouteStatus.WaitingLocation
                else -> state.routeStatus
            }
        )
    }

    private fun requestRouteIfPossible() {
        val state = _uiState.value
        val destination = endPoint ?: state.destination
        val navi = aMapNavi
        val blockedReason = when {
            !state.naviReady -> "navi_not_ready"
            state.pendingRoute -> "pending_route"
            state.routeReady -> "route_ready"
            destination == null -> "destination_null"
            navi == null -> "navi_null"
            else -> null
        }
        if (blockedReason != null) {
            diag("requestRouteIfPossible skip reason=$blockedReason dest=${formatLatLng(destination)} state=${state.summary()}")
            return
        }
        navi ?: return
        destination ?: return
        val naviLocation = state.lastNaviLocation
        if (!hasUsableNaviLocation(naviLocation)) {
            diag("requestRouteIfPossible waitLocation reason=${locationDiagnostic(naviLocation)} state=${state.summary()}")
            if (state.routeStatus != RideNaviRouteStatus.WaitingLocation) {
                _uiState.value = state.copy(routeStatus = RideNaviRouteStatus.WaitingLocation)
            }
            return
        }
        val fromPoi = buildCurrentPoi(naviLocation) ?: run {
            diag("requestRouteIfPossible abort fromPoi_null reason=${locationDiagnostic(naviLocation)}")
            return
        }
        val toPoi = NaviPoi(
            "目的地",
            LatLng(destination.latitude, destination.longitude),
            null
        )
        val attemptId = ++routeAttemptSeq
        activeRouteAttemptId = attemptId
        // 体检打点：记录每次真实发给高德 SDK 的算路请求，方便和回调/errorCode 对齐。
        diag(
            "routeRequest#$attemptId start strategy=MULTIPLE from=${formatLatLng(fromPoi.coordinate)} " +
                "to=${formatLatLng(destination)} location=${locationDiagnostic(naviLocation)}"
        )
        _uiState.value = state.copy(
            destination = destination,
            pendingRoute = true,
            routeStatus = RideNaviRouteStatus.Planning,
            routeOptions = emptyList(),
            selectedRouteId = null,
            initFailed = false
        )
        val success = runCatching {
            navi.calculateRideRoute(fromPoi, toPoi, TravelStrategy.MULTIPLE)
        }.onFailure { error ->
            diag("routeRequest#$attemptId calculateRideRoute MULTIPLE threw ${error.javaClass.simpleName}:${error.message}")
        }.getOrDefault(false)
        diag("routeRequest#$attemptId calculateRideRoute MULTIPLE returned=$success")
        if (!success) {
            val fallback = runCatching { navi.calculateRideRoute(destination) }
                .onFailure { error ->
                    diag("routeRequest#$attemptId calculateRideRoute latLngFallback threw ${error.javaClass.simpleName}:${error.message}")
                }
                .getOrDefault(false)
            diag("routeRequest#$attemptId calculateRideRoute latLngFallback returned=$fallback")
            if (!fallback) {
                diag("routeRequest#$attemptId failed before callback both request methods returned false")
                activeRouteAttemptId = null
                _uiState.value = _uiState.value.copy(
                    pendingRoute = false,
                    routeReady = false,
                    naviStarted = false,
                    routeStatus = RideNaviRouteStatus.Failed
                )
            } else {
                scheduleRouteTimeout(attemptId)
            }
        } else {
            scheduleRouteTimeout(attemptId)
        }
    }

    private fun scheduleRouteTimeout(attemptId: Long) {
        mainHandler.postDelayed({
            if (activeRouteAttemptId != attemptId) {
                return@postDelayed
            }
            val current = _uiState.value
            if (!current.pendingRoute) {
                return@postDelayed
            }
            diag("routeRequest#$attemptId timeout after ${ROUTE_REQUEST_TIMEOUT_MS}ms state=${current.summary()}")
            activeRouteAttemptId = null
            _uiState.value = current.copy(
                pendingRoute = false,
                routeReady = false,
                naviStarted = false,
                isSimulating = false,
                naviPath = null,
                routeOptions = emptyList(),
                selectedRouteId = null,
                naviInfo = null,
                routeDistanceKm = null,
                routeTimeMinutes = null,
                routeStatus = RideNaviRouteStatus.Failed
            )
        }, ROUTE_REQUEST_TIMEOUT_MS)
    }

    private fun buildCurrentPoi(location: AMapNaviLocation?): NaviPoi? {
        val coord = location?.coord ?: return null
        return NaviPoi(
            "当前位置",
            LatLng(coord.latitude, coord.longitude),
            null
        )
    }

    private fun sameDestination(first: NaviLatLng?, second: NaviLatLng?): Boolean {
        if (first == null || second == null) {
            return first == second
        }
        return abs(first.latitude - second.latitude) < 1e-6 &&
            abs(first.longitude - second.longitude) < 1e-6
    }

    private fun hasUsableNaviLocation(location: AMapNaviLocation?): Boolean {
        val coord = location?.coord ?: return false
        if (coord.latitude == 0.0 && coord.longitude == 0.0) {
            return false
        }
        if (coord.latitude !in -80.0..80.0 || coord.longitude !in -180.0..180.0) {
            return false
        }
        val time = location.time ?: return false
        val ageMs = (System.currentTimeMillis() - time).coerceAtLeast(0L)
        if (ageMs > MAX_LOCATION_AGE_MS) {
            return false
        }
        if (location.accuracy > MAX_LOCATION_ACCURACY_METERS) {
            return false
        }
        return true
    }

    private fun locationDiagnostic(location: AMapNaviLocation?): String {
        val coord = location?.coord ?: return "missing_coord"
        if (coord.latitude == 0.0 && coord.longitude == 0.0) {
            return "zero_coord"
        }
        if (coord.latitude !in -80.0..80.0 || coord.longitude !in -180.0..180.0) {
            return "invalid_coord lat=${coord.latitude} lng=${coord.longitude}"
        }
        val time = location.time ?: return "missing_time lat=${coord.latitude} lng=${coord.longitude}"
        val ageMs = (System.currentTimeMillis() - time).coerceAtLeast(0L)
        if (ageMs > MAX_LOCATION_AGE_MS) {
            return "stale ageMs=$ageMs lat=${coord.latitude} lng=${coord.longitude} acc=${location.accuracy}"
        }
        if (location.accuracy > MAX_LOCATION_ACCURACY_METERS) {
            return "poor_accuracy acc=${location.accuracy} ageMs=$ageMs lat=${coord.latitude} lng=${coord.longitude}"
        }
        return "usable ageMs=$ageMs acc=${location.accuracy} lat=${coord.latitude} lng=${coord.longitude} type=${location.locationType}"
    }

    private fun buildRouteOptions(
        routeIds: List<Int>,
        routeMap: Map<Int, AMapNaviPath>
    ): List<RideRouteOption> {
        val orderedEntries = routeIds.mapNotNull { routeId ->
            routeMap[routeId]?.let { routeId to it }
        }.ifEmpty {
            routeMap.entries
                .sortedBy { it.key }
                .map { it.key to it.value }
        }
        if (orderedEntries.isEmpty()) {
            return emptyList()
        }

        val rankingByKind = mapOf(
            RideRouteOptionKind.GoodRide to orderedEntries.sortedWith(
                compareBy<Pair<Int, AMapNaviPath>> { goodRideScore(it.second, orderedEntries.map { entry -> entry.second }) }
                    .thenBy { it.second.allTime }
                    .thenBy { it.second.allLength }
            ),
            RideRouteOptionKind.SmallRoad to orderedEntries.sortedWith(
                compareByDescending<Pair<Int, AMapNaviPath>> { turnDensity(it.second) }
                    .thenBy { it.second.allLength }
            ),
            RideRouteOptionKind.AvoidSmallRoad to orderedEntries.sortedWith(
                compareBy<Pair<Int, AMapNaviPath>> { turnDensity(it.second) }
                    .thenBy { it.second.allTime }
                    .thenByDescending { it.second.allLength }
            )
        )

        val usedRouteIds = mutableSetOf<Int>()
        val assigned = linkedMapOf<RideRouteOptionKind, Pair<Int, AMapNaviPath>>()
        val orderedKinds = listOf(
            RideRouteOptionKind.GoodRide,
            RideRouteOptionKind.SmallRoad,
            RideRouteOptionKind.AvoidSmallRoad
        )

        orderedKinds.forEach { kind ->
            val selected = rankingByKind.getValue(kind).firstOrNull { it.first !in usedRouteIds }
                ?: orderedEntries.firstOrNull { it.first !in usedRouteIds }
            if (selected != null) {
                assigned[kind] = selected
                usedRouteIds += selected.first
            }
        }

        return orderedKinds.mapNotNull { kind ->
            val assignedRoute = assigned[kind] ?: return@mapNotNull null
            val path = assignedRoute.second
            RideRouteOption(
                routeId = assignedRoute.first,
                kind = kind,
                path = path,
                distanceKm = path.allLength / 1000.0,
                timeMinutes = path.allTime / 60,
                turnDensity = turnDensity(path)
            )
        }
    }

    private fun buildSingleRouteFallbackOption(
        routeId: Int,
        path: AMapNaviPath
    ): RideRouteOption {
        return RideRouteOption(
            routeId = routeId,
            kind = RideRouteOptionKind.GoodRide,
            path = path,
            distanceKm = path.allLength / 1000.0,
            timeMinutes = path.allTime / 60,
            turnDensity = turnDensity(path)
        )
    }

    private fun applyRouteSuccess(
        callbackRouteIds: List<Int>,
        source: String
    ) {
        val current = _uiState.value
        if (!current.pendingRoute) {
            diag("routeCallback active=$activeRouteAttemptId $source apply ignored reason=no_pending_route")
            return
        }
        val routeMap = aMapNavi?.naviPaths.orEmpty()
        val routeIds = callbackRouteIds.ifEmpty {
            routeMap.keys.sorted()
        }
        val fallbackPath = aMapNavi?.naviPath
        val routeOptions = buildRouteOptions(routeIds, routeMap).ifEmpty {
            fallbackPath?.let { path ->
                listOf(
                    buildSingleRouteFallbackOption(
                        routeId = routeIds.firstOrNull()
                            ?: routeMap.keys.firstOrNull()
                            ?: SINGLE_ROUTE_FALLBACK_ID,
                        path = path
                    )
                )
            }.orEmpty()
        }
        val selectedRouteId = current.selectedRouteId
            ?.takeIf { routeOptions.any { option -> option.routeId == it } }
            ?: routeOptions.firstOrNull()?.routeId
        if (selectedRouteId != null && routeOptions.map { it.routeId }.distinct().size > 1) {
            runCatching { aMapNavi?.selectRouteId(selectedRouteId) }
        }
        val selectedPath = routeOptions.firstOrNull { it.routeId == selectedRouteId }?.path
            ?: fallbackPath
        val shouldKeepNavigating = current.naviStarted
        activeRouteAttemptId = null
        diag(
            "routeCallback $source success built routeIds=$routeIds " +
                "optionIds=${routeOptions.map { it.routeId }} selected=$selectedRouteId " +
                "selectedPath=${selectedPath != null} fallbackPath=${fallbackPath != null}"
        )
        _uiState.value = current.copy(
            pendingRoute = false,
            routeReady = selectedPath != null,
            routeStatus = if (shouldKeepNavigating) {
                RideNaviRouteStatus.Navigating
            } else {
                RideNaviRouteStatus.Ready
            },
            naviPath = selectedPath,
            routeOptions = routeOptions,
            selectedRouteId = selectedRouteId,
            routeDistanceKm = selectedPath?.allLength?.div(1000.0),
            routeTimeMinutes = selectedPath?.allTime?.div(60),
            requiredViewLoaded = isRequiredViewLoaded()
        )
        if (!shouldKeepNavigating) {
            updateDisplayState(
                RideNaviDisplayState(
                    showMode = AMapNaviViewShowMode.SHOW_MODE_DISPLAY_OVERVIEW
                )
            )
        }
    }

    private fun goodRideScore(
        path: AMapNaviPath,
        allPaths: List<AMapNaviPath>
    ): Double {
        val timeScore = normalize(path.allTime.toDouble(), allPaths.map { it.allTime.toDouble() })
        val lengthScore = normalize(path.allLength.toDouble(), allPaths.map { it.allLength.toDouble() })
        val turnScore = normalize(turnDensity(path), allPaths.map { turnDensity(it) })
        return timeScore * 0.5 + lengthScore * 0.2 + turnScore * 0.3
    }

    private fun normalize(value: Double, allValues: List<Double>): Double {
        val min = allValues.minOrNull() ?: return 0.0
        val max = allValues.maxOrNull() ?: return 0.0
        if (max - min < 1e-6) {
            return 0.0
        }
        return (value - min) / (max - min)
    }

    private fun turnDensity(path: AMapNaviPath): Double {
        val lengthKm = (path.allLength / 1000.0).coerceAtLeast(0.1)
        val steps = path.stepsCount.takeIf { it > 0 } ?: path.steps?.size ?: 0
        return steps / lengthKm
    }

    private val naviListener = object : SimpleNaviListener() {
        override fun onInitNaviSuccess() {
            val current = _uiState.value
            diag("onInitNaviSuccess state=${current.summary()} views=${viewSetSummary()}")
            _uiState.value = current.copy(
                naviReady = true,
                initFailed = false,
                requiredViewLoaded = isRequiredViewLoaded(),
                routeStatus = if (current.destination != null) {
                    RideNaviRouteStatus.WaitingLocation
                } else {
                    RideNaviRouteStatus.Idle
                }
            )
            startGpsIfNeeded()
            requestRouteIfPossible()
        }

        override fun onInitNaviFailure() {
            diag("onInitNaviFailure")
            _uiState.value = _uiState.value.copy(
                initFailed = true,
                naviReady = false,
                routeStatus = RideNaviRouteStatus.Failed
            )
        }

        override fun onCalculateRouteSuccess(routeResult: AMapCalcRouteResult?) {
            val current = _uiState.value
            diag(
                "routeCallback active=$activeRouteAttemptId newSuccess ${formatRouteResult(routeResult)} " +
                    "paths=${routePathSummary()} state=${current.summary()}"
            )
            if (!current.pendingRoute) {
                diag("routeCallback active=$activeRouteAttemptId newSuccess ignored reason=no_pending_route")
                return
            }
            if (endPoint == null && current.destination == null) {
                diag("routeCallback active=$activeRouteAttemptId success ignored because destination cleared")
                activeRouteAttemptId = null
                _uiState.value = current.copy(
                    pendingRoute = false,
                    routeReady = false,
                    naviStarted = false,
                    isSimulating = false,
                    naviPath = null,
                    routeOptions = emptyList(),
                    selectedRouteId = null,
                    naviInfo = null,
                    routeDistanceKm = null,
                    routeTimeMinutes = null,
                    routeStatus = RideNaviRouteStatus.Idle
                )
                return
            }
            applyRouteSuccess(routeResult?.routeid?.toList().orEmpty(), "newSuccess")
        }

        override fun onCalculateRouteFailure(routeResult: AMapCalcRouteResult?) {
            val current = _uiState.value
            diag(
                "routeCallback active=$activeRouteAttemptId newFailure ${formatRouteResult(routeResult)} " +
                    "paths=${routePathSummary()} state=${current.summary()}"
            )
            if (!current.pendingRoute) {
                diag("routeCallback active=$activeRouteAttemptId newFailure ignored reason=no_pending_route")
                return
            }
            if (endPoint == null && current.destination == null) {
                diag("routeCallback active=$activeRouteAttemptId failure ignored because destination cleared")
                activeRouteAttemptId = null
                _uiState.value = current.copy(
                    pendingRoute = false,
                    routeReady = false,
                    naviStarted = false,
                    isSimulating = false,
                    naviPath = null,
                    routeOptions = emptyList(),
                    selectedRouteId = null,
                    naviInfo = null,
                    routeDistanceKm = null,
                    routeTimeMinutes = null,
                    routeStatus = RideNaviRouteStatus.Idle
                )
                return
            }
            activeRouteAttemptId = null
            _uiState.value = _uiState.value.copy(
                pendingRoute = false,
                routeReady = false,
                naviStarted = false,
                isSimulating = false,
                naviPath = null,
                routeOptions = emptyList(),
                selectedRouteId = null,
                naviInfo = null,
                routeDistanceKm = null,
                routeTimeMinutes = null,
                routeStatus = RideNaviRouteStatus.Failed
            )
        }

        @Deprecated("Deprecated by AMap SDK but still may callback normally.")
        override fun onCalculateRouteSuccess(routeIds: IntArray?) {
            // 体检打点：旧回调可能比新回调先到；延迟兜底，避免重复处理新旧双回调。
            diag(
                "routeCallback active=$activeRouteAttemptId legacySuccess routeIds=${routeIds?.joinToString()} " +
                    "paths=${routePathSummary()} state=${_uiState.value.summary()}"
            )
            val attemptId = activeRouteAttemptId ?: return
            mainHandler.postDelayed({
                val current = _uiState.value
                if (activeRouteAttemptId != attemptId || !current.pendingRoute) {
                    return@postDelayed
                }
                diag("routeCallback active=$attemptId legacySuccess fallback apply")
                applyRouteSuccess(routeIds?.toList().orEmpty(), "legacySuccess")
            }, LEGACY_ROUTE_CALLBACK_GRACE_MS)
        }

        @Deprecated("Deprecated by AMap SDK but still may callback normally.")
        override fun onCalculateRouteFailure(errorCode: Int) {
            // 体检打点：旧失败回调也要兜底释放 pendingRoute，但给新回调一个很短的优先窗口。
            diag(
                "routeCallback active=$activeRouteAttemptId legacyFailure errorCode=$errorCode " +
                    "paths=${routePathSummary()} state=${_uiState.value.summary()}"
            )
            val attemptId = activeRouteAttemptId ?: return
            mainHandler.postDelayed({
                val current = _uiState.value
                if (activeRouteAttemptId != attemptId || !current.pendingRoute) {
                    return@postDelayed
                }
                diag("routeCallback active=$attemptId legacyFailure fallback errorCode=$errorCode")
                activeRouteAttemptId = null
                _uiState.value = current.copy(
                    pendingRoute = false,
                    routeReady = false,
                    naviStarted = false,
                    isSimulating = false,
                    naviPath = null,
                    routeOptions = emptyList(),
                    selectedRouteId = null,
                    naviInfo = null,
                    routeDistanceKm = null,
                    routeTimeMinutes = null,
                    routeStatus = RideNaviRouteStatus.Failed
                )
            }, LEGACY_ROUTE_CALLBACK_GRACE_MS)
        }

        override fun onStartNavi(type: Int) {
            val current = _uiState.value
            diag("onStartNavi type=$type state=${current.summary()}")
            if (endPoint == null && current.destination == null) {
                diag("onStartNavi stop because destination cleared")
                runCatching { aMapNavi?.stopNavi() }
                return
            }
            requiredLoadedViewId = null
            _uiState.value = _uiState.value.copy(
                naviStarted = true,
                isSimulating = type == NaviType.EMULATOR,
                requiredViewLoaded = true,
                routeStatus = RideNaviRouteStatus.Navigating
            )
            updateDisplayState(
                RideNaviDisplayState(showMode = AMapNaviViewShowMode.SHOW_MODE_LOCK_CAR)
            )
        }

        override fun onEndEmulatorNavi() {
            diag("onEndEmulatorNavi")
            endNavigation(stopGps = false)
        }

        override fun onLocationChange(location: AMapNaviLocation?) {
            val now = System.currentTimeMillis()
            if (now - lastLocationDiagAtMs >= LOCATION_DIAG_INTERVAL_MS) {
                lastLocationDiagAtMs = now
                diag("onLocationChange ${locationDiagnostic(location)} state=${_uiState.value.summary()}")
            }
            _uiState.value = _uiState.value.copy(lastNaviLocation = location)
            val state = _uiState.value
            if (!state.routeReady && !state.pendingRoute) {
                requestRouteIfPossible()
            }
        }

        override fun onNaviInfoUpdate(naviInfo: NaviInfo?) {
            _uiState.value = _uiState.value.copy(naviInfo = naviInfo)
        }

        override fun onArriveDestination() {
            diag("onArriveDestination")
            endNavigation(stopGps = false)
        }
    }

    private const val MAX_LOCATION_AGE_MS = 15_000L
    private const val MAX_LOCATION_ACCURACY_METERS = 80f
    private const val LOCATION_DIAG_INTERVAL_MS = 2_000L
    private const val ROUTE_REQUEST_TIMEOUT_MS = 15_000L
    private const val LEGACY_ROUTE_CALLBACK_GRACE_MS = 250L
    private const val DEFAULT_RIDE_EMULATOR_SPEED_KMH = 35
    private const val SINGLE_ROUTE_FALLBACK_ID = -1
    private const val DEFAULT_NAVI_TILT = 55
    private const val NAVI_THEME_TOGGLE_BACK_DELAY_MS = 120L
    const val DEFAULT_NAVI_ZOOM = 16f
    const val MIN_NAVI_ZOOM = 14.1f
    const val MAX_NAVI_ZOOM = 20.5f
    const val NAVI_ZOOM_STEP = 0.1f
    private const val NAVI_ZOOM_EPSILON = 0.001f
    private const val TAG = "GTNaviDiag"

    private fun normalizeNaviZoom(zoom: Float): Float {
        val stepped = (zoom / NAVI_ZOOM_STEP).roundToInt() * NAVI_ZOOM_STEP
        return stepped.coerceIn(MIN_NAVI_ZOOM, MAX_NAVI_ZOOM)
    }

    private fun diag(message: String) {
        GtLog.i(TAG, message)
    }

    private fun RideNaviUiState.summary(): String {
        return "status=$routeStatus pending=$pendingRoute ready=$routeReady started=$naviStarted " +
            "sim=$isSimulating gps=$gpsStarted naviReady=$naviReady requiredLoaded=$requiredViewLoaded " +
            "dest=${formatLatLng(destination)} selected=$selectedRouteId options=${routeOptions.map { it.routeId }}"
    }

    private fun viewSetSummary(): String {
        return synchronized(viewLock) {
            "required=$requiredLoadedViewId attached=${attachedViewIds.toList()} loaded=${loadedViewIds.toList()}"
        }
    }

    private fun routePathSummary(): String {
        val navi = aMapNavi
        return "mapKeys=${navi?.naviPaths?.keys?.toList()} currentPath=${navi?.naviPath != null}"
    }

    private fun formatRouteResult(routeResult: AMapCalcRouteResult?): String {
        routeResult ?: return "result=null"
        return "errorCode=${routeResult.errorCode} desc=${routeResult.errorDescription} " +
            "detail=${routeResult.errorDetail} calcType=${routeResult.calcRouteType} " +
            "routeIds=${routeResult.routeid?.joinToString()}"
    }

    private fun formatLatLng(point: NaviLatLng?): String {
        return point?.let { "${it.latitude},${it.longitude}" } ?: "null"
    }

    private fun formatLatLng(point: LatLng?): String {
        return point?.let { "${it.latitude},${it.longitude}" } ?: "null"
    }
}
