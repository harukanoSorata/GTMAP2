package com.gtapp.gtmap

import android.content.Context
import android.os.Bundle
import android.view.Gravity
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

        // 800x480 原生渲染后，高德官方左侧转向面板内部的图标/文字会挤在一起。
        // 只调整官方 view tree 的尺寸、字号和间距，不新增自绘覆盖层。
        compactPanelIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_left, 0.46f, 0.82f, 8)
        compactPanelIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_ll_view_left, 0.46f, 0.82f, 8)
        compactPanelIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_expand, 0.46f, 0.82f, 8)
        compactPanelIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_collapsed, 0.46f, 0.82f, 8)
        tuneOfficialTurnPanelChildren()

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

    private fun compactPanelIfPresent(id: Int, widthFraction: Float, scale: Float, topOffsetDp: Int = 0) {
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
        val desiredTranslationY = dp(topOffsetDp).toFloat()
        if (target.translationY != desiredTranslationY) {
            target.translationY = desiredTranslationY
        }
    }

    private fun tuneOfficialTurnPanelChildren() {
        // 高德横屏左侧卡片在 800x480 副屏上会把“距离/转向/路名”压在同一段 Y 区间。
        // 这里仍然只操作 SDK 官方控件：给三个区域明确高度、内边距和位移，避免文字被容器裁切。
        setViewSize(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_text_distancelayout, 148, 42)
        setViewSize(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_left_bottomlayout, 156, 44)
        setViewSize(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_nextturn_view_left, 62, 62)
        setViewSize(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_nextturn_view_top, 54, 54)
        setViewSize(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_nextturn_expand, 54, 54)
        setViewSize(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_nextturn_collapsed, 50, 50)

        tuneTextView(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_text_distance, 20f)
        tuneTextView(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_DisText_left, 12f)
        tuneTextView(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_DisText_top, 14f)
        tuneTextView(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_nextRoadNameText_left, 13f)
        tuneTextView(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_nextRoadNameText_top, 15f)
        tuneTextView(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_disText_expand, 14f)
        tuneTextView(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_disText_collapsed, 14f)
        tuneTextView(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_nextRoadText_expand, 15f)
        tuneTextView(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_nextRoadText_collapsed, 15f)

        setTopMargin(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_text_distancelayout, 12)
        setTopMargin(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_nextturn_view_left, 18)
        setTopMargin(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_left_bottomlayout, 18)
        setTopMargin(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_nextRoadNameText_left, 6)
        setTopMargin(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_nextRoadNameText_top, 4)
        setViewPadding(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_text_distancelayout, 6, 2, 6, 2)
        setViewPadding(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_left_bottomlayout, 6, 2, 6, 2)
        setViewTranslationY(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_nextturn_view_left, 8)
        setViewTranslationY(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_left_bottomlayout, 12)
    }

    private fun setViewSize(id: Int, widthDp: Int, heightDp: Int) {
        val view = naviView.findViewById<View>(id) ?: return
        val layoutParams = view.layoutParams ?: return
        val width = dp(widthDp)
        val height = dp(heightDp)
        if (layoutParams.width != width || layoutParams.height != height) {
            layoutParams.width = width
            layoutParams.height = height
            view.layoutParams = layoutParams
        }
    }

    private fun tuneTextView(id: Int, sizeSp: Float) {
        val textView = naviView.findViewById<TextView>(id) ?: return
        textView.textSize = sizeSp
        textView.includeFontPadding = true
        textView.maxLines = 1
        textView.gravity = Gravity.CENTER
    }

    private fun setTopMargin(id: Int, topMarginDp: Int) {
        val view = naviView.findViewById<View>(id) ?: return
        val layoutParams = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val topMargin = dp(topMarginDp)
        if (layoutParams.topMargin != topMargin) {
            layoutParams.topMargin = topMargin
            view.layoutParams = layoutParams
        }
    }

    private fun setViewPadding(id: Int, leftDp: Int, topDp: Int, rightDp: Int, bottomDp: Int) {
        naviView.findViewById<View>(id)?.setPadding(dp(leftDp), dp(topDp), dp(rightDp), dp(bottomDp))
    }

    private fun setViewTranslationY(id: Int, translationYDp: Int) {
        val view = naviView.findViewById<View>(id) ?: return
        val translationY = dp(translationYDp).toFloat()
        if (view.translationY != translationY) {
            view.translationY = translationY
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
