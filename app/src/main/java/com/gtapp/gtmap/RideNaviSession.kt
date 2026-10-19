/**
 * 导航会话、AMap 监听、视图挂载与 GPS 模拟。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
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

object RideNaviSession {
    internal val viewLock = Any()
    internal val attachedViewIds = linkedSetOf<String>()
    internal val loadedViewIds = linkedSetOf<String>()
    internal val mainHandler = Handler(Looper.getMainLooper())
    internal val _uiState = MutableStateFlow(RideNaviUiState())
    private val _displayState = MutableStateFlow(
        RideNaviDisplayState(
            naviMode = AMapNaviView.CAR_UP_MODE,
            showMode = AMapNaviViewShowMode.SHOW_MODE_LOCK_CAR,
            trafficLine = true,
            tilt = DEFAULT_NAVI_TILT,
            zoom = DEFAULT_NAVI_ZOOM
        )
    )

    internal var aMapNavi: AMapNavi? = null
    internal var endPoint: NaviLatLng? = null
    private var locationPermissionGranted = false
    internal var requiredLoadedViewId: String? = null
    internal var routeAttemptSeq = 0L
    internal var activeRouteAttemptId: Long? = null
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
                // 当前使用免费标准驾车算路（不走高速）作为摩托导航的临时方案。
                // 摩托车专属算路开通后，再恢复 AMapCarInfo(carType=11) + MOTOR_MULTIPLE_DEFAULT。
                navi.setTravelInfo(AMapTravelInfo(TransportType.Drive))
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

    internal fun isRequiredViewLoaded(): Boolean {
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

    internal const val MAX_LOCATION_AGE_MS = 15_000L
    internal const val MAX_LOCATION_ACCURACY_METERS = 80f
    private const val LOCATION_DIAG_INTERVAL_MS = 2_000L
    internal const val ROUTE_REQUEST_TIMEOUT_MS = 15_000L
    private const val LEGACY_ROUTE_CALLBACK_GRACE_MS = 250L
    private const val DEFAULT_RIDE_EMULATOR_SPEED_KMH = 35
    internal const val SINGLE_ROUTE_FALLBACK_ID = -1
    private const val DEFAULT_NAVI_TILT = 55
    private const val NAVI_THEME_TOGGLE_BACK_DELAY_MS = 120L
    const val DEFAULT_NAVI_ZOOM = 18.5f
    const val MIN_NAVI_ZOOM = 14.1f
    const val MAX_NAVI_ZOOM = 20.5f
    const val NAVI_ZOOM_STEP = 0.1f
    private const val NAVI_ZOOM_EPSILON = 0.001f
    private const val TAG = "GTNaviDiag"

    private fun normalizeNaviZoom(zoom: Float): Float {
        val stepped = (zoom / NAVI_ZOOM_STEP).roundToInt() * NAVI_ZOOM_STEP
        return stepped.coerceIn(MIN_NAVI_ZOOM, MAX_NAVI_ZOOM)
    }

    internal fun diag(message: String) {
        GtLog.i(TAG, message)
    }

    internal fun RideNaviUiState.summary(): String {
        return "status=$routeStatus pending=$pendingRoute ready=$routeReady started=$naviStarted " +
            "sim=$isSimulating gps=$gpsStarted naviReady=$naviReady requiredLoaded=$requiredViewLoaded " +
            "dest=${formatLatLng(destination)} selected=$selectedRouteId options=${routeOptions.map { it.routeId }}"
    }
}

internal fun RideNaviSession.viewSetSummary(): String {
    return synchronized(viewLock) {
        "required=$requiredLoadedViewId attached=${attachedViewIds.toList()} loaded=${loadedViewIds.toList()}"
    }
}

internal fun RideNaviSession.routePathSummary(): String {
    val navi = aMapNavi
    return "mapKeys=${navi?.naviPaths?.keys?.toList()} currentPath=${navi?.naviPath != null}"
}

internal fun RideNaviSession.formatRouteResult(routeResult: AMapCalcRouteResult?): String {
    routeResult ?: return "result=null"
    return "errorCode=${routeResult.errorCode} desc=${routeResult.errorDescription} " +
        "detail=${routeResult.errorDetail} calcType=${routeResult.calcRouteType} " +
        "routeIds=${routeResult.routeid?.joinToString()}"
}

internal fun RideNaviSession.formatLatLng(point: NaviLatLng?): String {
    return point?.let { "${it.latitude},${it.longitude}" } ?: "null"
}

internal fun RideNaviSession.formatLatLng(point: LatLng?): String {
    return point?.let { "${it.latitude},${it.longitude}" } ?: "null"
}
