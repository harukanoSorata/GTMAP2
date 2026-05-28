package com.gtapp.gtmap

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.AMapNaviViewListener
import com.amap.api.navi.model.AMapNaviLocation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import java.text.DateFormat
import java.util.Date

@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class RideNaviViewHost(
    private val context: Context,
    private val viewId: String,
    private val naviView: AMapNaviView,
    private val routeInfoView: TextView,
    private val gpsInfoView: TextView,
    private val loadingOverlayView: View? = null,
    private val loadingTextView: TextView? = null,
    private val idleClockView: View? = null,
    private val isSecondaryDisplay: Boolean = false,
    private val onBackRequested: (() -> Unit)? = null
) : AMapNaviViewListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false
    private var viewCreated = false
    private var showGpsInfo = false
    private var lastMapType: Int? = null
    private var lastShowMode: Int? = null
    private var syncJob: Job? = null
    private var lastSecondaryCenterX: Int? = null
    private var lastSecondaryCenterY: Int? = null

    fun create(savedInstanceState: Bundle?) {
        if (started) {
            return
        }
        started = true
        if (!RideNaviSession.ensureInitialized(context)) {
            routeInfoView.text = context.getString(R.string.navi_init_failed)
            return
        }
        viewCreated = true
        naviView.onCreate(savedInstanceState)
        naviView.setAMapNaviViewListener(this)
        applyInitialViewOptions()
        RideNaviSession.attachView(viewId)
        observeSession()
        syncGpsInfoVisibility(force = true)
        syncCurrentViewState()
    }

    fun resume() {
        if (!started || !viewCreated) {
            return
        }
        naviView.onResume()
        syncGpsInfoVisibility(force = true)
        startViewStateLoop()
    }

    fun pause() {
        if (!started || !viewCreated) {
            return
        }
        syncJob?.cancel()
        syncJob = null
        naviView.onPause()
    }

    fun destroy() {
        if (!started) {
            return
        }
        started = false
        syncJob?.cancel()
        syncJob = null
        RideNaviSession.detachView(viewId)
        scope.cancel()
        if (viewCreated) {
            naviView.onDestroy()
        }
    }

    private fun observeSession() {
        scope.launch {
            RideNaviSession.uiState.collect { state ->
                val routeInfoText = buildRouteInfoText(state)
                routeInfoView.text = routeInfoText
                updateLoadingState(state, routeInfoText)
                if (showGpsInfo) {
                    gpsInfoView.text = formatRideNaviLocationInfo(state.lastNaviLocation)
                }
            }
        }
        scope.launch {
            RideNaviSession.displayState.collect { state ->
                applyDisplayState(state)
            }
        }
    }

    private fun startViewStateLoop() {
        if (syncJob?.isActive == true) {
            return
        }
        syncJob = scope.launch {
            while (isActive) {
                syncGpsInfoVisibility()
                syncCurrentViewState()
                applySecondaryUiTweaks()
                delay(VIEW_SYNC_INTERVAL_MS)
            }
        }
    }

    private fun syncCurrentViewState() {
        val options = naviView.viewOptions ?: return
        val snapshot = RideNaviDisplayState(
            naviMode = runCatching { naviView.naviMode }.getOrNull(),
            showMode = lastShowMode,
            mapType = lastMapType,
            trafficLine = runCatching { options.isTrafficLine() }.getOrNull()
        )
        RideNaviSession.updateDisplayState(snapshot)
    }

    private fun applyDisplayState(state: RideNaviDisplayState) {
        val options = naviView.viewOptions ?: return
        var optionsChanged = false

        if (isSecondaryDisplay) {
            options.setSettingMenuEnabled(false)
            options.setRouteListButtonShow(false)
            options.setAutoLockCar(true)
            options.setScreenAlwaysBright(true)
            optionsChanged = true
        }
        state.naviMode?.let { mode ->
            if (runCatching { naviView.naviMode }.getOrNull() != mode) {
                naviView.setNaviMode(mode)
                optionsChanged = true
            }
        }
        state.trafficLine?.let { trafficLine ->
            if (runCatching { options.isTrafficLine() }.getOrNull() != trafficLine) {
                options.setTrafficLine(trafficLine)
                optionsChanged = true
            }
        }
        state.isNightMode?.let { isNight ->
            options.setAutoNaviViewNightMode(false)
            options.setNaviNight(isNight)
            optionsChanged = true
        }
        state.tilt?.let { tilt ->
            options.setTilt(tilt.coerceIn(0, 60))
            optionsChanged = true
        }
        state.zoom?.let { zoom ->
            options.setZoom(zoom)
            optionsChanged = true
        }

        if (optionsChanged) {
            naviView.setViewOptions(options)
        }
        state.showMode?.let { showMode ->
            if (lastShowMode != showMode) {
                lastShowMode = showMode
                naviView.setShowMode(showMode)
            }
        }
        state.mapType?.let { mapType ->
            lastMapType = mapType
        }
        applySecondaryUiTweaks()
    }

    private fun syncGpsInfoVisibility(force: Boolean = false) {
        val newValue = SettingsStore.isShowGpsInfo(context)
        if (!force && newValue == showGpsInfo) {
            return
        }
        showGpsInfo = newValue
        gpsInfoView.visibility = if (showGpsInfo) View.VISIBLE else View.GONE
        if (showGpsInfo) {
            gpsInfoView.text = formatRideNaviLocationInfo(RideNaviSession.uiState.value.lastNaviLocation)
        }
    }

    private fun buildRouteInfoText(state: RideNaviUiState): String {
        if (state.initFailed) {
            return context.getString(R.string.navi_init_failed)
        }
        return when {
            !state.naviReady -> context.getString(R.string.route_preparing_engine)
            state.routeStatus == RideNaviRouteStatus.Idle ||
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
            state.routeStatus == RideNaviRouteStatus.Navigating ->
                context.getString(R.string.route_navigating)
            else -> context.getString(R.string.route_failed)
        }
    }

    private fun updateLoadingState(state: RideNaviUiState, routeInfoText: String) {
        val overlay = loadingOverlayView ?: return
        loadingTextView?.text = routeInfoText
        val hasDestination = state.destination != null
        val shouldShowOverlay = when {
            state.initFailed -> true
            !hasDestination -> false
            state.routeStatus == RideNaviRouteStatus.Failed -> true
            state.routeStatus == RideNaviRouteStatus.Ready -> false
            state.routeStatus == RideNaviRouteStatus.Navigating -> false
            else -> true
        }
        overlay.visibility = if (shouldShowOverlay) View.VISIBLE else View.GONE
        val routePanel = routeInfoView.parent as? ViewGroup
        routePanel?.alpha = if (!hasDestination || shouldShowOverlay) 0f else 1f
        idleClockView?.visibility = if (hasDestination) View.GONE else View.VISIBLE
    }

    override fun onNaviBackClick(): Boolean {
        onBackRequested?.invoke()
        return onBackRequested != null
    }

    override fun onNaviCancel() {
        onBackRequested?.invoke()
    }

    override fun onNaviSetting() {
    }

    override fun onNaviMapMode(naviMode: Int) {
        RideNaviSession.updateDisplayState(RideNaviDisplayState(naviMode = naviMode))
        syncCurrentViewState()
    }

    override fun onNaviTurnClick() {
    }

    override fun onNextRoadClick() {
    }

    override fun onScanViewButtonClick() {
    }

    override fun onLockMap(isLock: Boolean) {
    }

    override fun onNaviViewLoaded() {
        RideNaviSession.markViewLoaded(viewId)
        syncCurrentViewState()
        applySecondaryUiTweaks()
        naviView.postDelayed({ applySecondaryUiTweaks() }, 250L)
        naviView.postDelayed({ applySecondaryUiTweaks() }, 800L)
    }

    override fun onMapTypeChanged(mapType: Int) {
        lastMapType = mapType
        RideNaviSession.updateDisplayState(RideNaviDisplayState(mapType = mapType))
    }

    override fun onNaviViewShowMode(mode: Int) {
        lastShowMode = mode
        RideNaviSession.updateDisplayState(RideNaviDisplayState(showMode = mode))
    }

    private fun applyInitialViewOptions() {
        val options = naviView.viewOptions ?: return
        var optionsChanged = false
        val displayState = RideNaviSession.displayState.value
        val trafficEnabled = displayState.trafficLine ?: true
        if (runCatching { options.isTrafficLine() }.getOrNull() != trafficEnabled) {
            options.setTrafficLine(trafficEnabled)
            optionsChanged = true
        }
        displayState.naviMode?.let { mode ->
            naviView.setNaviMode(mode)
            optionsChanged = true
        }
        displayState.tilt?.let { tilt ->
            options.setTilt(tilt.coerceIn(0, 60))
            optionsChanged = true
        }
        displayState.zoom?.let { zoom ->
            options.setZoom(zoom)
            optionsChanged = true
        }
        if (isSecondaryDisplay) {
            options.setSettingMenuEnabled(false)
            options.setRouteListButtonShow(false)
            options.setAutoLockCar(true)
            options.setScreenAlwaysBright(true)
            optionsChanged = true
        }
        if (optionsChanged) {
            naviView.setViewOptions(options)
        }
        applySecondaryUiTweaks()
    }

    private fun applySecondaryUiTweaks() {
        if (!isSecondaryDisplay) {
            return
        }
        hideViewIfPresent(com.amap.api.navi.R.id.exit)
        hideViewIfPresent(com.amap.api.navi.R.id.exit_layout)
        hideViewIfPresent(com.amap.api.navi.R.id.cancel_navi_tv)
        hideViewIfPresent(com.amap.api.navi.R.id.exit_navi_tv)
        hideViewIfPresent(com.amap.api.navi.R.id.exit_navigation_land)
        hideViewIfPresent(com.amap.api.navi.R.id.exit_navigation_portrait)
        hideViewIfPresent(com.amap.api.navi.R.id.exit_navigation_sim)
        hideViewIfPresent(com.amap.api.navi.R.id.navi_sdk_title_btn_goback)
        hideViewIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_exit_left)
        hideViewIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_por_newRoad_exit_collapsed)
        hideViewIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_por_nextRoad_exit_collapsed)
        hideViewIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_por_nextRoad_exit_expand)
        hideViewIfPresent(com.amap.api.navi.R.id.autonavi_continue_navi)
        hideViewIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_navi_continue)
        hideSecondarySimulationControls()
        hidePauseLikeViews(naviView)

        compactPanelIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_left, 0.38f, 0.8f)
        compactPanelIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_ll_view_left, 0.38f, 0.8f)
        compactPanelIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_expand, 0.4f, 0.82f)
        compactPanelIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_collapsed, 0.4f, 0.82f)

        val map = runCatching { naviView.map }.getOrNull() ?: return
        val uiSettings = map.uiSettings
        uiSettings.isZoomControlsEnabled = false
        AmapBrandingController.hideAuthorizedLogo(uiSettings, naviView, "secondary_navi")
        val viewHeight = naviView.height
        if (naviView.width > 0 && viewHeight > 0) {
            // 旧版 X 是 width / 2。800x480 原生渲染后实机画面偏右，
            // 先轻微左移定位点，避免高德导航主体视觉中心偏到右侧。
            val desiredCenterX = (naviView.width * SECONDARY_POINT_TO_CENTER_X_RATIO).toInt()
            val desiredCenterY = (viewHeight * SECONDARY_POINT_TO_CENTER_Y_RATIO).toInt()
            if (lastSecondaryCenterX != desiredCenterX || lastSecondaryCenterY != desiredCenterY) {
                map.setPointToCenter(desiredCenterX, desiredCenterY)
                lastSecondaryCenterX = desiredCenterX
                lastSecondaryCenterY = desiredCenterY
            }
        }
    }

    private fun hideViewIfPresent(id: Int) {
        naviView.findViewById<View>(id)?.visibility = View.GONE
    }

    private fun hideSecondarySimulationControls() {
        // 模拟导航时 SDK 会额外挂一个控制条，里面可能包含暂停按钮；副屏只做展示，不保留这类交互控件。
        hideViewAndParentIfPresent(com.amap.api.navi.R.id.navigation_info_layout_sim)
        hideViewAndParentIfPresent(com.amap.api.navi.R.id.sim_speed)
        hideViewAndParentIfPresent(com.amap.api.navi.R.id.exit_navigation_sim)
        hideViewAndParentIfPresent(com.amap.api.navi.R.id.autonavi_speed_click_frame)
        hideViewAndParentIfPresent(com.amap.api.navi.R.id.autonavi_speed_mode)
    }

    private fun hideViewAndParentIfPresent(id: Int) {
        val view = naviView.findViewById<View>(id) ?: return
        view.visibility = View.GONE
        (view.parent as? View)?.visibility = View.GONE
    }

    private fun hidePauseLikeViews(view: View) {
        if (isPauseLikeView(view)) {
            view.visibility = View.GONE
            return
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                hidePauseLikeViews(view.getChildAt(index))
            }
        }
    }

    private fun isPauseLikeView(view: View): Boolean {
        val text = (view as? TextView)?.text?.toString()
        val description = view.contentDescription?.toString()
        return listOfNotNull(text, description).any { label ->
            label.contains("暂停") || label.contains("pause", ignoreCase = true)
        }
    }

    private fun compactPanelIfPresent(id: Int, widthFraction: Float, scale: Float) {
        val view = naviView.findViewById<View>(id) ?: return
        val target = (view.parent as? View) ?: view
        val desiredWidth = if (naviView.width > 0) {
            (naviView.width * widthFraction).toInt().coerceAtLeast(dp(104))
        } else {
            0
        }
        val layoutParams = target.layoutParams
        if (layoutParams != null && desiredWidth > 0) {
            var changed = false
            if (layoutParams.width != desiredWidth) {
                layoutParams.width = desiredWidth
                changed = true
            }
            if (layoutParams.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                changed = true
            }
            if (changed) {
                target.layoutParams = layoutParams
            }
        }
        target.pivotX = 0f
        target.pivotY = 0f
        if (target.scaleX != scale) {
            target.scaleX = scale
        }
        if (target.scaleY != scale) {
            target.scaleY = scale
        }
    }

    private fun dp(value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }

    private companion object {
        const val VIEW_SYNC_INTERVAL_MS = 500L
        const val SECONDARY_POINT_TO_CENTER_X_RATIO = 0.48f
        const val SECONDARY_POINT_TO_CENTER_Y_RATIO = 0.74f
    }
}

internal fun formatRideNaviLocationInfo(location: AMapNaviLocation?): String {
    if (location == null) {
        return "GPS: -"
    }
    val coord = location.coord ?: return "GPS: -"
    val timeText = location.time?.let {
        DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(it))
    } ?: "-"
    val builder = StringBuilder()
    builder.append("GPS")
        .append("\nlat=").append(String.format("%.6f", coord.latitude))
        .append("\nlng=").append(String.format("%.6f", coord.longitude))
        .append("\naccuracy=").append(String.format("%.1f", location.accuracy)).append("m")
        .append("\naltitude=").append(String.format("%.1f", location.altitude)).append("m")
        .append("\nspeed=").append(String.format("%.2f", location.speed)).append("m/s")
        .append("\nbearing=").append(String.format("%.1f", location.bearing)).append("°")
        .append("\nroadBearing=").append(String.format("%.1f", location.roadBearing)).append("°")
        .append("\ntime=").append(timeText)
        .append("\nlocationType=").append(location.locationType)
        .append("\nmatch=").append(location.isMatchNaviPath)
    return builder.toString()
}
