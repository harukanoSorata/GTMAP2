package com.gtapp.gtmap

import android.content.Context
import android.os.Bundle
import com.amap.api.maps.AMapException
import com.amap.api.navi.AMapNavi
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.AMapNaviViewListener
import com.amap.api.navi.AMapNaviViewOptions
import com.amap.api.navi.AmapPageType
import com.amap.api.navi.SimpleNaviListener
import com.amap.api.navi.enums.MapStyle
import com.amap.api.navi.enums.NaviType
import com.amap.api.navi.enums.TransportType
import com.amap.api.navi.model.AMapCalcRouteResult
import com.amap.api.navi.model.AMapLaneInfo
import com.amap.api.navi.model.AMapModelCross
import com.amap.api.navi.model.AMapNaviCameraInfo
import com.amap.api.navi.model.AMapNaviLocation
import com.amap.api.navi.model.AMapNaviRouteNotifyData
import com.amap.api.navi.model.AMapNaviTrafficFacilityInfo
import com.amap.api.navi.model.AMapServiceAreaInfo
import com.amap.api.navi.model.AMapTravelInfo
import com.amap.api.navi.model.AimLessModeCongestionInfo
import com.amap.api.navi.model.AimLessModeStat
import com.amap.api.navi.model.InnerNaviInfo
import com.amap.api.navi.model.NaviInfo
import com.amap.api.navi.model.NaviLatLng
import java.text.DateFormat
import java.util.Date

class DriveNaviSessionController(
    private val context: Context,
    private val callbacks: RideNaviUiCallbacks
) {
    private val appContext = context.applicationContext

    private var naviView: AMapNaviView? = null
    private var aMapNavi: AMapNavi? = null
    private var sessionConfig: RideNaviSessionConfig? = null
    private var naviReady = false
    private var routeCalculating = false
    private var routeReady = false
    private var naviStarted = false
    private var locationPermissionGranted = false
    private var showGpsInfo = false
    private var ignoreNextStopCallback = false
    private var lastNaviLocation: AMapNaviLocation? = null
    private var lastNaviInfo: NaviInfo? = null
    private var lastInnerNaviInfo: InnerNaviInfo? = null
    private var lastNavigationText: String? = null
    private var lastTrafficFacilityInfo: AMapNaviTrafficFacilityInfo? = null
    private var lastCameraInfo: AMapNaviCameraInfo? = null

    private val minSimulationSpeedKmh = 10
    private val maxSimulationSpeedKmh = 50
    private val lockedZoom = 18
    private val lockedTilt = 60

    private val viewListener = object : AMapNaviViewListener {
        override fun onNaviSetting() = Unit

        override fun onNaviCancel() {
            stopSession(notifyEnded = true)
        }

        override fun onNaviBackClick(): Boolean = false

        override fun onNaviMapMode(naviMode: Int) = Unit

        override fun onNaviTurnClick() = Unit

        override fun onNextRoadClick() = Unit

        override fun onScanViewButtonClick() = Unit

        override fun onLockMap(isLock: Boolean) = Unit

        override fun onNaviViewLoaded() {
            vNaviLog("DriveNaviSessionController onNaviViewLoaded")
            requestRouteIfPossible()
        }

        override fun onMapTypeChanged(mapType: Int) = Unit

        override fun onNaviViewShowMode(mode: Int) = Unit

        override fun onStopSpeaking() = Unit

        override fun onViewTypeChanged(pageType: AmapPageType) = Unit

        override fun onAMapNaviViewExit() {
            stopSession(notifyEnded = true)
        }

        override fun onStrategyChanged(strategy: Int) = Unit

        override fun onBroadcastModeChanged(mode: Int) = Unit

        override fun onDayAndNightModeChanged(mode: Int) = Unit

        override fun onScaleAutoChanged(enabled: Boolean) = Unit

        override fun onListenToVoiceDuringCallChanged(enabled: Boolean) = Unit

        override fun onControlMusicVolumeModeChanged(mode: Int) = Unit

        override fun onEagleChanged(enabled: Boolean) = Unit

        override fun onNaviRouteHighlightChange(routeId: Long, reason: Int) = Unit
    }

    private val naviListener = object : SimpleNaviListener() {
        override fun onInitNaviSuccess() {
            vNaviLog("DriveNaviSessionController onInitNaviSuccess")
            naviReady = true
            requestRouteIfPossible()
        }

        override fun onInitNaviFailure() {
            callbacks.onFatalError(context.getString(R.string.navi_init_failed))
        }

        override fun onStartNavi(type: Int) {
            vNaviLog("DriveNaviSessionController onStartNavi type=$type")
            naviStarted = true
            callbacks.onRouteInfoChanged(sessionProgressLabel())
            publishGuidance()
        }

        override fun onCalculateRouteSuccess(routeIds: IntArray?) {
            routeIds?.firstOrNull()?.let { aMapNavi?.selectRouteId(it) }
            handleRouteReady("ids")
        }

        override fun onCalculateRouteSuccess(routeResult: AMapCalcRouteResult?) {
            handleRouteReady("result")
        }

        override fun onCalculateRouteFailure(routeResult: AMapCalcRouteResult?) {
            vNaviLog(
                "DriveNaviSessionController onCalculateRouteFailure " +
                    "code=${routeResult?.errorCode} message=${routeResult?.errorDescription}"
            )
            routeCalculating = false
            routeReady = false
            callbacks.onRouteInfoChanged(context.getString(R.string.route_failed))
            callbacks.onFatalError(context.getString(R.string.route_request_failed))
        }

        override fun onLocationChange(location: AMapNaviLocation?) {
            lastNaviLocation = location
            if (showGpsInfo) {
                callbacks.onGpsInfoChanged(formatNaviLocationInfo(location))
            }
            publishGuidance()
        }

        override fun onGetNavigationText(text: String?) {
            if (!text.isNullOrBlank()) {
                lastNavigationText = text
                publishGuidance()
            }
        }

        override fun onNaviInfoUpdate(naviInfo: NaviInfo?) {
            lastNaviInfo = naviInfo
            publishGuidance()
        }

        override fun onInnerNaviInfoUpdate(innerNaviInfo: InnerNaviInfo?) {
            lastInnerNaviInfo = innerNaviInfo
            publishGuidance()
        }

        override fun updateCameraInfo(cameraInfos: Array<out AMapNaviCameraInfo>?) {
            lastCameraInfo = cameraInfos?.firstOrNull()
            publishGuidance()
        }

        override fun updateIntervalCameraInfo(
            cameraInfo: AMapNaviCameraInfo?,
            intervalCameraInfo: AMapNaviCameraInfo?,
            remainDistance: Int
        ) {
            lastCameraInfo = cameraInfo ?: intervalCameraInfo
            publishGuidance()
        }

        override fun OnUpdateTrafficFacility(trafficFacilityInfo: AMapNaviTrafficFacilityInfo?) {
            lastTrafficFacilityInfo = trafficFacilityInfo
            publishGuidance()
        }

        override fun OnUpdateTrafficFacility(trafficFacilityInfos: Array<out AMapNaviTrafficFacilityInfo>?) {
            lastTrafficFacilityInfo = trafficFacilityInfos?.firstOrNull()
            publishGuidance()
        }

        override fun onReCalculateRouteForYaw() {
            routeCalculating = true
            routeReady = false
            callbacks.onRouteInfoChanged(context.getString(R.string.route_recalculating))
        }

        override fun onReCalculateRouteForTrafficJam() {
            routeCalculating = true
            routeReady = false
            callbacks.onRouteInfoChanged(context.getString(R.string.route_recalculating))
        }

        override fun onEndEmulatorNavi() {
            stopSession(notifyEnded = true)
        }

        override fun onArriveDestination() {
            callbacks.onRouteInfoChanged(context.getString(R.string.route_arrived))
            stopSession(notifyEnded = true)
        }

        override fun onStopNavi() {
            if (ignoreNextStopCallback) {
                ignoreNextStopCallback = false
                return
            }
            if (!hasLiveSession()) {
                return
            }
            clearSessionState()
            callbacks.onSessionEnded()
        }

        override fun onServiceAreaUpdate(serviceAreaInfos: Array<out AMapServiceAreaInfo>?) = Unit

        override fun onTrafficStatusUpdate() = Unit

        override fun showCross(cross: com.amap.api.navi.model.AMapNaviCross?) = Unit

        override fun hideCross() = Unit

        override fun showLaneInfo(
            laneInfos: Array<out AMapLaneInfo>?,
            laneBackgroundInfo: ByteArray?,
            laneRecommendedInfo: ByteArray?
        ) = Unit

        override fun hideLaneInfo() = Unit

        override fun showLaneInfo(laneInfo: AMapLaneInfo?) = Unit

        override fun showModeCross(modelCross: AMapModelCross?) = Unit

        override fun hideModeCross() = Unit

        override fun onPlayRing(type: Int) = Unit

        override fun updateAimlessModeStatistics(stat: AimLessModeStat?) = Unit

        override fun updateAimlessModeCongestionInfo(info: AimLessModeCongestionInfo?) = Unit

        override fun notifyParallelRoad(parallelRoadType: Int) = Unit

        override fun onNaviRouteNotify(routeNotifyData: AMapNaviRouteNotifyData?) = Unit

        override fun onGpsSignalWeak(weak: Boolean) = Unit
    }

    fun attach(view: AMapNaviView, savedInstanceState: Bundle?) {
        naviView = view
        initNavi()
        view.onCreate(savedInstanceState)
        configureNaviView(view)
        view.setAMapNaviViewListener(viewListener)
        callbacks.onRouteInfoChanged(context.getString(R.string.location_loading))
        callbacks.onGpsVisibilityChanged(showGpsInfo)
        if (showGpsInfo) {
            callbacks.onGpsInfoChanged(formatNaviLocationInfo(lastNaviLocation))
        }
    }

    fun updateShowGpsInfo(show: Boolean) {
        showGpsInfo = show
        callbacks.onGpsVisibilityChanged(show)
        if (show) {
            callbacks.onGpsInfoChanged(formatNaviLocationInfo(lastNaviLocation))
        }
    }

    fun setLocationPermissionGranted(granted: Boolean) {
        locationPermissionGranted = granted
        if (!granted && sessionConfig?.simulateNavigation == false) {
            callbacks.onPermissionRequired()
            return
        }
        if (routeReady) {
            startNaviIfReady()
        } else {
            requestRouteIfPossible()
        }
    }

    fun notifyNavigationVisible() {
        requestRouteIfPossible()
    }

    fun startSession(config: RideNaviSessionConfig) {
        vNaviLog(
            "DriveNaviSessionController startSession " +
                "from=${config.startLat},${config.startLng} to=${config.endLat},${config.endLng} " +
                "simulate=${config.simulateNavigation} speed=${config.simulationSpeedKmh}"
        )
        if (hasLiveSession()) {
            ignoreNextStopCallback = true
            aMapNavi?.stopNavi()
        }
        sessionConfig = config
        routeCalculating = false
        routeReady = false
        naviStarted = false
        lastNaviLocation = null
        lastNaviInfo = null
        lastInnerNaviInfo = null
        lastNavigationText = null
        lastTrafficFacilityInfo = null
        lastCameraInfo = null
        callbacks.onRouteInfoChanged(context.getString(R.string.route_planning))
        if (showGpsInfo) {
            callbacks.onGpsInfoChanged(formatNaviLocationInfo(lastNaviLocation))
        }
        publishGuidance()
        requestRouteIfPossible()
    }

    fun stopSession(notifyEnded: Boolean = false) {
        val hadLiveSession = hasLiveSession()
        clearSessionState()
        if (hadLiveSession) {
            ignoreNextStopCallback = true
            aMapNavi?.stopNavi()
            if (notifyEnded) {
                callbacks.onSessionEnded()
            }
        }
    }

    fun onResume() {
        naviView?.onResume()
    }

    fun onPause() {
        naviView?.onPause()
    }

    fun destroy() {
        naviView?.onDestroy()
        naviView = null
        aMapNavi?.removeAMapNaviListener(naviListener)
        aMapNavi?.stopNavi()
        aMapNavi = null
        AMapNavi.destroy()
    }

    private fun initNavi() {
        if (aMapNavi != null) {
            return
        }
        try {
            aMapNavi = AMapNavi.getInstance(appContext)
        } catch (_: AMapException) {
            callbacks.onFatalError(context.getString(R.string.navi_init_failed))
            return
        }
        aMapNavi?.addAMapNaviListener(naviListener)
        aMapNavi?.setUseInnerVoice(true, true)
        aMapNavi?.setIsNaviTravelView(true)
        aMapNavi?.setTravelInfo(AMapTravelInfo(TransportType.Ride))
        aMapNavi?.getNaviSetting()?.setScreenAlwaysBright(false)
    }

    private fun configureNaviView(view: AMapNaviView) {
        val options = view.viewOptions ?: AMapNaviViewOptions()
        options.setMapStyle(MapStyle.DAY, "")
        options.setAutoDrawRoute(true)
        options.setAutoLockCar(true)
        options.setAutoChangeZoom(true)
        options.setSensorEnable(true)
        options.setTrafficLine(true)
        options.setTrafficBarEnabled(true)
        options.setNaviArrowVisible(true)
        options.setZoom(lockedZoom)
        options.setTilt(lockedTilt)
        view.setViewOptions(options)
        view.setNaviMode(AMapNaviView.CAR_UP_MODE)
        view.getMap()?.let { map ->
            map.showMapText(true)
            map.showBuildings(true)
            map.showIndoorMap(true)
            map.setTrafficEnabled(true)
            map.setMapTextZIndex(30)
            map.setNaviLabelEnable(true, 12, 12)
            map.setRoadArrowEnable(true)
            map.setTouchPoiEnable(true)
            map.uiSettings.setZoomControlsEnabled(false)
            map.uiSettings.setCompassEnabled(false)
            map.uiSettings.setScaleControlsEnabled(false)
        }
    }

    private fun requestRouteIfPossible() {
        val config = sessionConfig ?: return
        if (!naviReady || routeCalculating) {
            return
        }
        if (!config.simulateNavigation && !locationPermissionGranted) {
            callbacks.onPermissionRequired()
            return
        }
        routeCalculating = true
        routeReady = false
        callbacks.onRouteInfoChanged(context.getString(R.string.route_planning))
        aMapNavi?.setIsNaviTravelView(true)
        aMapNavi?.setTravelInfo(AMapTravelInfo(TransportType.Ride))
        val success = aMapNavi?.calculateRideRoute(
            NaviLatLng(config.startLat, config.startLng),
            NaviLatLng(config.endLat, config.endLng)
        ) ?: false
        vNaviLog(
            "DriveNaviSessionController calculateRideRoute " +
                "success=$success from=${config.startLat},${config.startLng} " +
                "to=${config.endLat},${config.endLng}"
        )
        if (!success) {
            routeCalculating = false
            callbacks.onRouteInfoChanged(context.getString(R.string.route_failed))
            callbacks.onFatalError(context.getString(R.string.route_request_failed))
        }
    }

    private fun handleRouteReady(source: String) {
        vNaviLog("DriveNaviSessionController onCalculateRouteSuccess source=$source")
        routeCalculating = false
        routeReady = true
        updateRouteInfo()
        publishGuidance()
        startNaviIfReady()
    }

    private fun startNaviIfReady() {
        val config = sessionConfig ?: return
        if (!routeReady || naviStarted) {
            return
        }
        if (!config.simulateNavigation && !locationPermissionGranted) {
            callbacks.onPermissionRequired()
            return
        }
        if (config.simulateNavigation) {
            aMapNavi?.setEmulatorNaviSpeed(
                config.simulationSpeedKmh.coerceIn(minSimulationSpeedKmh, maxSimulationSpeedKmh)
            )
        }
        aMapNavi?.setIsNaviTravelView(true)
        aMapNavi?.setTravelInfo(AMapTravelInfo(TransportType.Ride))
        val naviType = if (config.simulateNavigation) NaviType.EMULATOR else NaviType.GPS
        val success = aMapNavi?.startNavi(naviType) == true
        vNaviLog("DriveNaviSessionController startNavi type=$naviType success=$success")
        if (!success) {
            callbacks.onFatalError(context.getString(R.string.route_request_failed))
        }
    }

    private fun updateRouteInfo() {
        val path = aMapNavi?.naviPath ?: run {
            callbacks.onRouteInfoChanged(context.getString(R.string.route_ready_unknown))
            return
        }
        callbacks.onRouteInfoChanged(
            context.getString(
                R.string.route_ready,
                String.format("%.1f", path.allLength / 1000.0),
                path.allTime / 60
            )
        )
    }

    private fun clearSessionState() {
        sessionConfig = null
        routeCalculating = false
        routeReady = false
        naviStarted = false
        lastNaviLocation = null
        lastNaviInfo = null
        lastInnerNaviInfo = null
        lastNavigationText = null
        lastTrafficFacilityInfo = null
        lastCameraInfo = null
        callbacks.onRouteInfoChanged(context.getString(R.string.route_stopped))
        publishGuidance()
        if (showGpsInfo) {
            callbacks.onGpsInfoChanged(formatNaviLocationInfo(null))
        }
    }

    private fun hasLiveSession(): Boolean {
        return sessionConfig != null || routeCalculating || routeReady || naviStarted
    }

    private fun sessionProgressLabel(): String {
        return if (sessionConfig?.simulateNavigation == true) {
            context.getString(R.string.route_simulating)
        } else {
            context.getString(R.string.route_navigating)
        }
    }

    private fun publishGuidance() {
        val info = lastNaviInfo
        callbacks.onGuidanceChanged(
            RideNaviGuidanceState(
                primaryText = lastNavigationText?.takeIf { it.isNotBlank() }
                    ?: if (hasLiveSession()) sessionProgressLabel()
                    else context.getString(R.string.navi_guidance_waiting),
                secondaryText = buildSecondaryText(info),
                remainingDistanceText = formatDistanceText(info?.pathRetainDistance),
                remainingTimeText = formatDurationText(info?.pathRetainTime),
                speedText = formatSpeedText(),
                maneuverIcon = lastInnerNaviInfo?.iconBitmap ?: info?.iconBitmap,
                trafficLightText = formatTrafficLightText(info),
                trafficFacilityText = formatTrafficFacilityText()
            )
        )
    }

    private fun buildSecondaryText(info: NaviInfo?): String {
        val currentRoad = info?.currentRoadName.orEmpty()
        val nextRoad = info?.nextRoadName.orEmpty()
        return when {
            currentRoad.isNotBlank() && nextRoad.isNotBlank() -> "$currentRoad -> $nextRoad"
            currentRoad.isNotBlank() -> currentRoad
            nextRoad.isNotBlank() -> nextRoad
            hasLiveSession() -> context.getString(R.string.route_ready_unknown)
            else -> context.getString(R.string.navi_guidance_secondary_waiting)
        }
    }

    private fun formatTrafficLightText(info: NaviInfo?): String {
        val count = info?.routeRemainLightCount ?: 0
        return if (count > 0) "红绿灯 $count" else ""
    }

    private fun formatTrafficFacilityText(): String {
        val cameraInfo = lastCameraInfo
        if (cameraInfo != null) {
            val distance = cameraInfo.cameraDistance.takeIf { it > 0 } ?: cameraInfo.distance
            val speed = cameraInfo.cameraSpeed
            val distanceText = if (distance > 0) "${distance}m" else "--"
            return if (speed > 0) {
                "监控 $distanceText  限速$speed"
            } else {
                "监控 $distanceText"
            }
        }
        val facility = lastTrafficFacilityInfo ?: return ""
        val distanceText = facility.distance.takeIf { it > 0 }?.let { "${it}m" } ?: "--"
        return if (facility.limitSpeed > 0) {
            "前方设施 $distanceText  限速${facility.limitSpeed}"
        } else {
            "前方设施 $distanceText"
        }
    }

    private fun formatDistanceText(value: Int?): String {
        val distance = value ?: return context.getString(R.string.navi_metric_distance_placeholder)
        if (distance <= 0) return context.getString(R.string.navi_metric_distance_placeholder)
        return if (distance >= 1000) {
            String.format("%.1f km", distance / 1000.0)
        } else {
            "$distance m"
        }
    }

    private fun formatDurationText(value: Int?): String {
        val seconds = value ?: return context.getString(R.string.navi_metric_time_placeholder)
        if (seconds <= 0) return context.getString(R.string.navi_metric_time_placeholder)
        val totalMinutes = (seconds / 60).coerceAtLeast(1)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours > 0) "%d小时%02d分".format(hours, minutes) else "${totalMinutes}分钟"
    }

    private fun formatSpeedText(): String {
        val speedKmh = when {
            (lastNaviInfo?.currentSpeed ?: 0) > 0 -> lastNaviInfo?.currentSpeed ?: 0
            (lastNaviLocation?.speed ?: 0f) > 0f -> ((lastNaviLocation?.speed ?: 0f) * 3.6f).toInt()
            else -> return context.getString(R.string.navi_metric_speed_placeholder)
        }
        return "$speedKmh km/h"
    }

    private fun formatNaviLocationInfo(location: AMapNaviLocation?): String {
        if (location == null) {
            return "GPS: -"
        }
        val coord = location.coord ?: return "GPS: -"
        val timeText = location.time?.let {
            DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(it))
        } ?: "-"
        return buildString {
            append("GPS")
            append("\nlat=").append(String.format("%.6f", coord.latitude))
            append("\nlng=").append(String.format("%.6f", coord.longitude))
            append("\nspeed=").append(String.format("%.2f", location.speed)).append("m/s")
            append("\nbearing=").append(String.format("%.1f", location.bearing)).append("°")
            append("\ntime=").append(timeText)
        }
    }
}
