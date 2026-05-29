package com.gtapp.gtmap

import android.content.Context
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

    val uiState: StateFlow<RideNaviUiState> = _uiState.asStateFlow()
    val displayState: StateFlow<RideNaviDisplayState> = _displayState.asStateFlow()

    fun ensureInitialized(context: Context): Boolean {
        if (aMapNavi != null) {
            return true
        }
        return try {
            AMapNavi.getInstance(context.applicationContext).also { navi ->
                navi.setIsNaviTravelView(true)
                navi.addAMapNaviListener(naviListener)
                navi.setUseInnerVoice(true, true)
                navi.setTravelInfo(AMapTravelInfo(TransportType.Ride))
                aMapNavi = navi
            }
            _uiState.value = _uiState.value.copy(initFailed = false)
            true
        } catch (_: AMapException) {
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
            return false
        }
        if (hasLocationPermission) {
            locationPermissionGranted = true
        }

        val state = _uiState.value
        val destinationChanged = !sameDestination(endPoint, destination)
        val needsRetry = !state.routeReady || state.routeStatus == RideNaviRouteStatus.Failed
        endPoint = destination
        requiredLoadedViewId = requiredViewId

        if (destinationChanged || needsRetry) {
            if (state.naviStarted) {
                runCatching { aMapNavi?.stopNavi() }
            }
            _uiState.value = state.copy(
                destination = destination,
                routeStatus = RideNaviRouteStatus.WaitingLocation,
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
                requiredViewLoaded = isRequiredViewLoaded(),
                initFailed = false
            )
        } else if (state.destination == null || state.requiredViewLoaded != isRequiredViewLoaded()) {
            _uiState.value = state.copy(
                destination = destination,
                requiredViewLoaded = isRequiredViewLoaded()
            )
        }

        startGpsIfNeeded()
        requestRouteIfPossible()
        return true
    }

    fun onLocationPermissionAvailable(context: Context) {
        if (!ensureInitialized(context)) {
            return
        }
        locationPermissionGranted = true
        startGpsIfNeeded()
        requestRouteIfPossible()
    }

    fun attachView(viewId: String) {
        synchronized(viewLock) {
            attachedViewIds += viewId
        }
        refreshRequiredViewLoaded()
    }

    fun detachView(viewId: String) {
        synchronized(viewLock) {
            attachedViewIds -= viewId
            loadedViewIds -= viewId
        }
        refreshRequiredViewLoaded()
    }

    fun markViewLoaded(viewId: String) {
        synchronized(viewLock) {
            attachedViewIds += viewId
            loadedViewIds += viewId
        }
        refreshRequiredViewLoaded()
    }

    fun updateDisplayState(snapshot: RideNaviDisplayState) {
        val merged = _displayState.value.mergeFrom(snapshot)
        if (merged != _displayState.value) {
            _displayState.value = merged
        }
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
        val selectedOption = current.routeOptions.firstOrNull { it.routeId == routeId } ?: return false
        if (current.selectedRouteId == routeId) {
            return true
        }
        val applied = if (current.routeOptions.size > 1) {
            runCatching { aMapNavi?.selectRouteId(routeId) }.getOrDefault(false) == true
        } else {
            true
        }
        if (!applied && current.routeOptions.size > 1) {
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
        return true
    }

    fun endNavigation(stopGps: Boolean = true) {
        requiredLoadedViewId = null
        endPoint = null
        val navi = aMapNavi
        runCatching { navi?.stopNavi() }
        val current = _uiState.value
        val gpsStarted = if (stopGps) {
            runCatching { navi?.stopGPS() }
            false
        } else {
            runCatching { navi?.stopGPS() }
            if (locationPermissionGranted && current.naviReady) {
                navi?.startGPS() == true
            } else {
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
    }

    fun startGpsNavigation(): Boolean {
        val navi = aMapNavi ?: return false
        val state = _uiState.value
        if (!canStartNavigationWithCurrentView(state)) {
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
            _uiState.value = state.copy(
                gpsStarted = false,
                routeStatus = RideNaviRouteStatus.Failed
            )
            return false
        }
        requiredLoadedViewId = null
        val started = runCatching { navi.startNavi(NaviType.GPS) }.getOrDefault(false)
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
        if (!canStartNavigationWithCurrentView(state)) {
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
            _uiState.value = current.copy(requiredViewLoaded = loaded)
        }
    }

    private fun startGpsIfNeeded() {
        val state = _uiState.value
        if (!locationPermissionGranted || !state.naviReady || state.gpsStarted) {
            return
        }
        val started = aMapNavi?.startGPS() == true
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
        if (!state.naviReady || state.pendingRoute || state.routeReady || destination == null || navi == null) {
            return
        }
        val naviLocation = state.lastNaviLocation
        if (!hasUsableNaviLocation(naviLocation)) {
            if (state.routeStatus != RideNaviRouteStatus.WaitingLocation) {
                _uiState.value = state.copy(routeStatus = RideNaviRouteStatus.WaitingLocation)
            }
            return
        }
        val fromPoi = buildCurrentPoi(naviLocation) ?: return
        val toPoi = NaviPoi(
            "目的地",
            LatLng(destination.latitude, destination.longitude),
            null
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
        }.getOrDefault(false)
        if (!success) {
            val fallback = runCatching { navi.calculateRideRoute(destination) }.getOrDefault(false)
            if (!fallback) {
                _uiState.value = _uiState.value.copy(
                    pendingRoute = false,
                    routeReady = false,
                    naviStarted = false,
                    routeStatus = RideNaviRouteStatus.Failed
                )
            }
        }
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
            _uiState.value = _uiState.value.copy(
                initFailed = true,
                naviReady = false,
                routeStatus = RideNaviRouteStatus.Failed
            )
        }

        override fun onCalculateRouteSuccess(routeResult: AMapCalcRouteResult?) {
            val current = _uiState.value
            if (endPoint == null && current.destination == null) {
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
            val routeMap = aMapNavi?.naviPaths.orEmpty()
            val routeIds = routeResult?.routeid?.toList().orEmpty().ifEmpty {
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

        override fun onCalculateRouteFailure(routeResult: AMapCalcRouteResult?) {
            val current = _uiState.value
            if (endPoint == null && current.destination == null) {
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

        override fun onStartNavi(type: Int) {
            val current = _uiState.value
            if (endPoint == null && current.destination == null) {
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
            endNavigation(stopGps = false)
        }

        override fun onLocationChange(location: AMapNaviLocation?) {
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
            endNavigation(stopGps = false)
        }
    }

    private const val MAX_LOCATION_AGE_MS = 15_000L
    private const val MAX_LOCATION_ACCURACY_METERS = 80f
    private const val DEFAULT_RIDE_EMULATOR_SPEED_KMH = 35
    private const val SINGLE_ROUTE_FALLBACK_ID = -1
    private const val DEFAULT_NAVI_TILT = 55
    const val DEFAULT_NAVI_ZOOM = 16f
    const val MIN_NAVI_ZOOM = 14.1f
    const val MAX_NAVI_ZOOM = 20.5f
    const val NAVI_ZOOM_STEP = 0.1f
    private const val NAVI_ZOOM_EPSILON = 0.001f

    private fun normalizeNaviZoom(zoom: Float): Float {
        val stepped = (zoom / NAVI_ZOOM_STEP).roundToInt() * NAVI_ZOOM_STEP
        return stepped.coerceIn(MIN_NAVI_ZOOM, MAX_NAVI_ZOOM)
    }
}
