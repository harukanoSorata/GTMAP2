package com.gtapp.gtmap

import android.content.Context
import android.os.Bundle
import com.amap.api.maps.AMapException
import com.amap.api.navi.AMapNavi
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.AMapNaviViewListener
import com.amap.api.navi.AmapPageType
import com.amap.api.navi.SimpleNaviListener
import com.amap.api.navi.enums.NaviType
import com.amap.api.navi.enums.TransportType
import com.amap.api.navi.model.AMapCalcRouteResult
import com.amap.api.navi.model.AMapLaneInfo
import com.amap.api.navi.model.AMapModelCross
import com.amap.api.navi.model.AMapNaviCameraInfo
import com.amap.api.navi.model.AMapNaviRouteNotifyData
import com.amap.api.navi.model.AMapNaviTrafficFacilityInfo
import com.amap.api.navi.model.AMapServiceAreaInfo
import com.amap.api.navi.model.AMapTravelInfo
import com.amap.api.navi.model.AimLessModeCongestionInfo
import com.amap.api.navi.model.AimLessModeStat
import com.amap.api.navi.model.NaviLatLng

class OfficialRideNaviSession(
    context: Context,
    private val callbacks: Callbacks
) {
    data class Callbacks(
        val onFatalError: (String) -> Unit = {},
        val onSessionEnded: () -> Unit = {}
    )

    private val appContext = context.applicationContext
    private val textContext = context

    private var naviView: AMapNaviView? = null
    private var aMapNavi: AMapNavi? = null
    private var sessionConfig: RideNaviSessionConfig? = null
    private var naviReady = false
    private var routeRequested = false
    private var naviStarted = false
    private var locationPermissionGranted = false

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
            vNaviLog("OfficialRideNaviSession onNaviViewLoaded")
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
            vNaviLog("OfficialRideNaviSession onInitNaviSuccess")
            naviReady = true
            requestRouteIfPossible()
        }

        override fun onInitNaviFailure() {
            callbacks.onFatalError(textContext.getString(R.string.navi_init_failed))
        }

        override fun onStartNavi(type: Int) {
            naviStarted = true
            vNaviLog("OfficialRideNaviSession onStartNavi type=$type")
        }

        override fun onCalculateRouteSuccess(routeIds: IntArray?) {
            vNaviLog(
                "OfficialRideNaviSession onCalculateRouteSuccess(ids) " +
                    "routeIds=${routeIds?.contentToString()}"
            )
        }

        override fun onCalculateRouteSuccess(routeResult: AMapCalcRouteResult?) {
            vNaviLog(
                "OfficialRideNaviSession onCalculateRouteSuccess(result) " +
                    "errorCode=${routeResult?.errorCode} routeType=${routeResult?.calcRouteType}"
            )
            startNaviIfNeeded()
        }

        override fun onCalculateRouteFailure(routeResult: AMapCalcRouteResult?) {
            vNaviLog(
                "OfficialRideNaviSession onCalculateRouteFailure " +
                    "code=${routeResult?.errorCode} message=${routeResult?.errorDescription}"
            )
            routeRequested = false
            callbacks.onFatalError(
                routeResult?.errorDescription ?: textContext.getString(R.string.route_request_failed)
            )
        }

        override fun onArriveDestination() {
            callbacks.onSessionEnded()
        }

        override fun onEndEmulatorNavi() {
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

        override fun updateCameraInfo(cameraInfos: Array<out AMapNaviCameraInfo>?) = Unit

        override fun updateIntervalCameraInfo(
            cameraInfo: AMapNaviCameraInfo?,
            intervalCameraInfo: AMapNaviCameraInfo?,
            remainDistance: Int
        ) = Unit

        override fun OnUpdateTrafficFacility(trafficFacilityInfo: AMapNaviTrafficFacilityInfo?) = Unit

        override fun OnUpdateTrafficFacility(trafficFacilityInfos: Array<out AMapNaviTrafficFacilityInfo>?) = Unit

        override fun updateAimlessModeStatistics(stat: AimLessModeStat?) = Unit

        override fun updateAimlessModeCongestionInfo(info: AimLessModeCongestionInfo?) = Unit

        override fun onPlayRing(type: Int) = Unit

        override fun notifyParallelRoad(parallelRoadType: Int) = Unit

        override fun onNaviRouteNotify(routeNotifyData: AMapNaviRouteNotifyData?) = Unit

        override fun onGpsSignalWeak(weak: Boolean) = Unit
    }

    fun attach(view: AMapNaviView, savedInstanceState: Bundle?) {
        naviView = view
        view.onCreate(savedInstanceState)
        view.setAMapNaviViewListener(viewListener)
        initNavi()
    }

    fun updateLocationPermissionGranted(granted: Boolean) {
        locationPermissionGranted = granted
        requestRouteIfPossible()
    }

    fun startSession(config: RideNaviSessionConfig) {
        val sameConfig = sessionConfig == config
        sessionConfig = config
        if (!sameConfig) {
            aMapNavi?.stopNavi()
            routeRequested = false
            naviStarted = false
        }
        if (config.simulateNavigation) {
            locationPermissionGranted = true
        }
        initNavi()
        requestRouteIfPossible()
    }

    fun stopSession(notifyEnded: Boolean = false) {
        routeRequested = false
        naviStarted = false
        sessionConfig = null
        aMapNavi?.stopNavi()
        if (notifyEnded) {
            callbacks.onSessionEnded()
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
        naviReady = false
        routeRequested = false
        naviStarted = false
        sessionConfig = null
        AMapNavi.destroy()
    }

    private fun initNavi() {
        val config = sessionConfig ?: return
        if (aMapNavi != null) {
            aMapNavi?.setEmulatorNaviSpeed(config.simulationSpeedKmh.coerceIn(10, 75))
            aMapNavi?.setIsNaviTravelView(true)
            aMapNavi?.setTravelInfo(AMapTravelInfo(TransportType.Ride))
            return
        }
        try {
            aMapNavi = AMapNavi.getInstance(appContext).also { navi ->
                navi.addAMapNaviListener(naviListener)
                navi.setUseInnerVoice(true, true)
                navi.setEmulatorNaviSpeed(config.simulationSpeedKmh.coerceIn(10, 75))
                navi.setIsNaviTravelView(true)
                navi.setTravelInfo(AMapTravelInfo(TransportType.Ride))
                navi.getNaviSetting()?.setScreenAlwaysBright(false)
            }
        } catch (_: AMapException) {
            callbacks.onFatalError(textContext.getString(R.string.navi_init_failed))
        }
    }

    private fun requestRouteIfPossible() {
        val config = sessionConfig ?: return
        if (!naviReady || routeRequested) {
            return
        }
        if (!config.simulateNavigation && !locationPermissionGranted) {
            return
        }

        routeRequested = true
        val success = aMapNavi?.calculateRideRoute(
            NaviLatLng(config.startLat, config.startLng),
            NaviLatLng(config.endLat, config.endLng)
        ) == true
        vNaviLog(
            "OfficialRideNaviSession calculateRideRoute success=$success " +
                "from=${config.startLat},${config.startLng} " +
                "to=${config.endLat},${config.endLng}"
        )
        if (!success) {
            routeRequested = false
            callbacks.onFatalError(textContext.getString(R.string.route_request_failed))
        }
    }

    private fun startNaviIfNeeded() {
        val config = sessionConfig ?: return
        if (naviStarted) {
            return
        }
        val naviType = if (config.simulateNavigation) NaviType.EMULATOR else NaviType.GPS
        val success = aMapNavi?.startNavi(naviType) == true
        vNaviLog("OfficialRideNaviSession startNavi type=$naviType success=$success")
        if (!success) {
            callbacks.onFatalError(textContext.getString(R.string.route_start_failed))
        }
    }
}
