/**
 * 导航主地图 View 的宿主与生命周期管理。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import android.content.Context
import android.os.Bundle
import com.gtapp.gtmap.core.GtLog
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.AMapNaviViewListener
import com.amap.api.navi.AMapNaviViewOptions
import com.amap.api.navi.view.TrafficProgressBar
import com.amap.api.navi.enums.MapStyle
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
import java.util.Locale
import java.text.DateFormat
import java.util.Date
import java.lang.reflect.Field
import kotlin.math.roundToInt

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
    private var lastSecondaryEyrieNight: Boolean? = null
    private var lastSecondaryEyrieApplied: Boolean? = null
    private var lastUiNavigating = false
    private var syncJob: Job? = null
    private var lastSecondaryCenterY: Int? = null
    private var funnyTurnHintView: TextView? = null
    private var funnyHintHideJob: Job? = null
    private var lastFunnyHintKey: String? = null
    private var customTrafficBar: TrafficProgressBar? = null

    fun create(savedInstanceState: Bundle?) {
        if (started) {
            diag("create skip alreadyStarted")
            return
        }
        started = true
        if (!RideNaviSession.ensureInitialized(context)) {
            routeInfoView.text = context.getString(R.string.navi_init_failed)
            diag("create failed navi init")
            return
        }
        viewCreated = true
        diag("create begin savedState=${savedInstanceState != null}")
        naviView.onCreate(savedInstanceState)
        naviView.setAMapNaviViewListener(this)
        applyInitialViewOptions()
        RideNaviSession.attachView(viewId)
        observeSession()
        startFunnyTurnHints()
        syncGpsInfoVisibility(force = true)
        syncCurrentViewState()
        if (isSecondaryDisplay) {
            naviView.post { installCustomTrafficBar() }
        }
        diag("create done")
    }

    fun resume() {
        if (!started || !viewCreated) {
            diag("resume skip started=$started viewCreated=$viewCreated")
            return
        }
        diag("resume")
        naviView.onResume()
        syncGpsInfoVisibility(force = true)
        syncSecondaryEyrieNightRendering("resume")
        naviView.postDelayed({ syncSecondaryEyrieNightRendering("resume+250") }, 250L)
        naviView.postDelayed({ syncSecondaryEyrieNightRendering("resume+900") }, 900L)
        startViewStateLoop()
    }

    fun pause() {
        if (!started || !viewCreated) {
            diag("pause skip started=$started viewCreated=$viewCreated")
            return
        }
        diag("pause")
        syncJob?.cancel()
        syncJob = null
        naviView.onPause()
    }

    fun destroy() {
        if (!started) {
            diag("destroy skip notStarted")
            return
        }
        diag("destroy viewCreated=$viewCreated")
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
                diag(
                    "observeUi status=${state.routeStatus} pending=${state.pendingRoute} ready=${state.routeReady} " +
                        "requiredLoaded=${state.requiredViewLoaded} started=${state.naviStarted}"
                )
                routeInfoView.text = routeInfoText
                updateLoadingState(state, routeInfoText)
                if (showGpsInfo) {
                    gpsInfoView.text = formatRideNaviLocationInfo(state.lastNaviLocation)
                }
                val isNavigating = state.naviStarted ||
                    state.isSimulating ||
                    state.routeStatus == RideNaviRouteStatus.Navigating
                if (isNavigating) {
                    syncSecondaryEyrieNightRendering("uiStateNavigating")
                    if (!lastUiNavigating) {
                        scheduleSecondaryEyrieNightRendering("uiStateNavigationStart")
                    }
                }
                lastUiNavigating = isNavigating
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
                syncSecondaryEyrieNightRendering("viewLoop")
                delay(VIEW_SYNC_INTERVAL_MS)
            }
        }
    }

    private fun syncCurrentViewState() {
        val options = naviView.viewOptions ?: return
        val appMapType = appMapTypeFromSettings()
        lastMapType = appMapType
        val snapshot = RideNaviDisplayState(
            naviMode = runCatching { naviView.naviMode }.getOrNull(),
            showMode = lastShowMode,
            mapType = appMapType,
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
            // Replaced by the custom tall TrafficProgressBar installed lazily.
            options.setTrafficBarEnabled(false)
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
            applyNaviMapStyle(options, isNight)
            optionsChanged = true
        }
        state.tilt?.let { tilt ->
            options.setTilt(tilt.coerceIn(0, 60))
            optionsChanged = true
        }
        state.zoom?.let { zoom ->
            options.setZoom(zoom.roundToInt())
            optionsChanged = true
        }

        if (optionsChanged) {
            naviView.setViewOptions(options)
        }
        state.isNightMode?.let {
            syncSecondaryEyrieNightRendering("displayState")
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
        state.zoom?.let { zoom ->
            applyFineZoom(zoom)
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
        diag(
            "loadingOverlay show=$shouldShowOverlay hasDest=$hasDestination text=$routeInfoText " +
                "status=${state.routeStatus} requiredLoaded=${state.requiredViewLoaded}"
        )
        val routePanel = routeInfoView.parent as? ViewGroup
        routePanel?.alpha = if (!hasDestination || shouldShowOverlay) 0f else 1f
        val navigating = state.naviStarted ||
            state.isSimulating ||
            state.routeStatus == RideNaviRouteStatus.Navigating
        // Waiting screen: clock stays in the top-right corner until navigation
        // actually starts, then it disappears.
        idleClockView?.visibility = if (navigating) View.GONE else View.VISIBLE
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
        diag("onNaviMapMode mode=$naviMode")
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
        diag("onNaviViewLoaded")
        RideNaviSession.markViewLoaded(viewId)
        syncCurrentViewState()
        applySecondaryUiTweaks()
        syncSecondaryEyrieNightRendering("viewLoaded")
        naviView.postDelayed({ applySecondaryUiTweaks() }, 250L)
        naviView.postDelayed({ applySecondaryUiTweaks() }, 800L)
        naviView.postDelayed({ syncSecondaryEyrieNightRendering("viewLoaded+250") }, 250L)
        naviView.postDelayed({ syncSecondaryEyrieNightRendering("viewLoaded+1200") }, 1200L)
    }

    override fun onMapTypeChanged(mapType: Int) {
        diag("onMapTypeChanged mapType=$mapType")
        // SDK 的 mapType 回调不能覆盖 APP 深色模式；副屏定位图也依赖这个全局状态。
        lastMapType = appMapTypeFromSettings()
        RideNaviSession.updateDisplayState(RideNaviDisplayState(mapType = lastMapType))
    }

    override fun onNaviViewShowMode(mode: Int) {
        diag("onNaviViewShowMode mode=$mode")
        lastShowMode = mode
        RideNaviSession.updateDisplayState(RideNaviDisplayState(showMode = mode))
        syncSecondaryEyrieNightRendering("showModeChanged")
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
        // 首帧前就把导航 View 切到 APP 指定的日夜模式，避免异显示屏先亮出日间底图。
        displayState.isNightMode?.let { isNight ->
            applyNaviMapStyle(options, isNight)
            lastMapType = displayState.mapType
            optionsChanged = true
        }
        displayState.tilt?.let { tilt ->
            options.setTilt(tilt.coerceIn(0, 60))
            optionsChanged = true
        }
        displayState.zoom?.let { zoom ->
            options.setZoom(zoom.roundToInt())
            optionsChanged = true
        }
        if (isSecondaryDisplay) {
            options.setSettingMenuEnabled(false)
            options.setRouteListButtonShow(false)
            options.setAutoLockCar(true)
            options.setScreenAlwaysBright(true)
            // Replaced by the custom tall TrafficProgressBar installed lazily.
            options.setTrafficBarEnabled(false)
            optionsChanged = true
        }
        if (optionsChanged) {
            naviView.setViewOptions(options)
        }
        displayState.zoom?.let { zoom ->
            applyFineZoom(zoom)
        }
        applySecondaryUiTweaks()
        displayState.isNightMode?.let {
            syncSecondaryEyrieNightRendering("initialOptions")
        }
    }

    private fun appMapTypeFromSettings(): Int {
        return if (SettingsStore.isDarkModeEnabled(context)) {
            RideNaviDisplayState.MAP_TYPE_NIGHT
        } else {
            RideNaviDisplayState.MAP_TYPE_DAY
        }
    }

    private fun applyNaviMapStyle(options: AMapNaviViewOptions, isNight: Boolean) {
        // 官方推荐用 setMapStyle 控制导航地图日夜样式；构造期和运行期都走同一入口。
        options.setMapStyle(if (isNight) MapStyle.NIGHT else MapStyle.DAY, "")
    }

    private fun scheduleSecondaryEyrieNightRendering(reason: String) {
        if (!isSecondaryDisplay) {
            return
        }
        SECONDARY_NAVI_NIGHT_REAPPLY_DELAYS_MS.forEach { delayMs ->
            naviView.postDelayed(
                { syncSecondaryEyrieNightRendering("$reason+$delayMs") },
                delayMs
            )
        }
    }

    private fun syncSecondaryEyrieNightRendering(reason: String) {
        if (!isSecondaryDisplay) {
            return
        }
        val isNight = SettingsStore.isDarkModeEnabled(context)
        val targetMapType = if (isNight) {
            AMap.MAP_TYPE_NAVI_NIGHT
        } else {
            AMap.MAP_TYPE_NAVI
        }
        val publicOptionsApplied = applyPublicNaviNightOptions(isNight)

        val applied = runCatching {
            val core = naviView.readPrivateField("core") ?: return@runCatching false
            val innerNaviView = core.readPrivateField("ba") ?: return@runCatching false
            applyReflectedNaviNightOptions(core, isNight)
            applyReflectedNaviNightOptions(innerNaviView, isNight)
            val sdkDayNightApplied = innerNaviView.invokeNoArg("updateDayNightMode") ||
                innerNaviView.invokeNoArg("checkDayAndNight")
            val mapTypeApplied = forceSecondaryNaviMapType(targetMapType)
            val eyrieApplied = innerNaviView.readPrivateField("c")?.let { eyrieManager ->
                val nightApplied = eyrieManager.invokeBoolean("updateMapViewIsNight", isNight)
                eyrieManager.invokeNoArg("performTasksBeforeFrameRendering")
                nightApplied
            } ?: false
            sdkDayNightApplied || mapTypeApplied || eyrieApplied
        }.getOrDefault(false)

        val appliedAny = publicOptionsApplied || applied
        if (lastSecondaryEyrieNight != isNight || lastSecondaryEyrieApplied != appliedAny) {
            lastSecondaryEyrieNight = isNight
            lastSecondaryEyrieApplied = appliedAny
            diag(
                "secondaryEyrieNight reason=$reason isNight=$isNight " +
                    "targetMapType=$targetMapType applied=$appliedAny"
            )
        }
    }

    private fun applyPublicNaviNightOptions(isNight: Boolean): Boolean {
        return runCatching {
            val options = naviView.viewOptions ?: return@runCatching false
            val needsUpdate = options.needsNaviNightUpdate(isNight)
            if (needsUpdate) {
                applyNaviMapStyle(options, isNight)
                naviView.setViewOptions(options)
            }
            needsUpdate
        }.getOrDefault(false)
    }

    private fun applyReflectedNaviNightOptions(target: Any, isNight: Boolean): Boolean {
        var applied = false
        REFLECTED_NAVI_OPTIONS_FIELDS.forEach { fieldName ->
            val options = target.readPrivateField(fieldName) as? AMapNaviViewOptions ?: return@forEach
            if (options.needsNaviNightUpdate(isNight)) {
                applied = true
            }
            applyNaviMapStyle(options, isNight)
        }
        return applied
    }

    private fun AMapNaviViewOptions.needsNaviNightUpdate(isNight: Boolean): Boolean {
        val currentIsNight = runCatching { isNaviNight() }.getOrNull()
        val currentIsAuto = runCatching { isAutoNaviViewNightMode() }.getOrNull()
        return currentIsNight != isNight || currentIsAuto != false
    }

    private fun forceSecondaryNaviMapType(targetMapType: Int): Boolean {
        return runCatching {
            val map = naviView.map ?: return@runCatching false
            val before = map.mapType
            if (before != targetMapType) {
                map.mapType = targetMapType
            }
            before != targetMapType || map.mapType == targetMapType
        }.getOrDefault(false)
    }

    private fun Any.invokeNoArg(name: String): Boolean {
        return runCatching {
            javaClass.getMethod(name).invoke(this)
            true
        }.getOrDefault(false)
    }

    private fun Any.invokeBoolean(name: String, value: Boolean): Boolean {
        return runCatching {
            javaClass.getMethod(name, java.lang.Boolean.TYPE).invoke(this, value)
            true
        }.getOrDefault(false)
    }

    private fun Any.readPrivateField(name: String): Any? {
        var type: Class<*>? = javaClass
        while (type != null) {
            val field = runCatching { type.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return field.getAccessibleValue(this)
            }
            type = type.superclass
        }
        return null
    }

    private fun Field.getAccessibleValue(target: Any): Any? {
        isAccessible = true
        return get(target)
    }

    private fun applySecondaryUiTweaks() {
        if (!isSecondaryDisplay) {
            return
        }
        installCustomTrafficBar()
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
        // The secondary dashboard does not need AMap's telemetry speedometer.
        hideViewIfPresent(com.amap.api.navi.R.id.navi_sdk_navi_speed)
        hideViewIfPresent(com.amap.api.navi.R.id.navi_sdk_lbs_navi_speed)
        hideViewIfPresent(com.amap.api.navi.R.id.autonavi_speed_mode)
        hideViewIfPresent(com.amap.api.navi.R.id.autonavi_speed_click_frame)
        hideViewIfPresent(com.amap.api.navi.R.id.sim_speed)
        shrinkIntersectionView()
        scaleOfficialNaviInfoPanels()

        val map = runCatching { naviView.map }.getOrNull() ?: return
        val uiSettings = map.uiSettings
        uiSettings.isZoomControlsEnabled = false
        AmapBrandingController.hideAuthorizedLogo(uiSettings, naviView, "secondary_navi")
        val viewHeight = naviView.height
        if (naviView.width > 0 && viewHeight > 0) {
            val desiredCenterY = (viewHeight * SECONDARY_POINT_TO_CENTER_Y_RATIO).toInt()
            if (lastSecondaryCenterY != desiredCenterY) {
                map.setPointToCenter(naviView.width / 2, desiredCenterY)
                lastSecondaryCenterY = desiredCenterY
            }
        }
    }

    private fun hideViewIfPresent(id: Int) {
        naviView.findViewById<View>(id)?.visibility = View.GONE
    }

    /**
     * AMap documents TrafficProgressBar as a hostable "lazy" view: the caller
     * decides its position and size, the SDK keeps it updated. A taller bar
     * gives the secondary display a longer route overview.
     */
    private fun installCustomTrafficBar() {
        if (!isSecondaryDisplay || customTrafficBar != null) return
        val parent = naviView.parent as? ViewGroup ?: return
        if (parent.height <= 0) return
        val height = (parent.height * TRAFFIC_BAR_HEIGHT_RATIO).toInt()
        val bar = TrafficProgressBar(context)
        val lp = FrameLayout.LayoutParams(
            dp(14),
            height,
            Gravity.END or Gravity.CENTER_VERTICAL,
        ).apply {
            rightMargin = dp(8)
        }
        parent.addView(bar, lp)
        runCatching { naviView.setLazyTrafficProgressBarView(bar) }
        customTrafficBar = bar
        diag("custom traffic bar installed height=$height")
    }

    /**
     * The SDK's zoom-in intersection picture covers too much of the secondary
     * map. Keep it, but turn it into a small corner thumbnail.
     */
    private fun shrinkIntersectionView() {
        if (!isSecondaryDisplay) return
        val root = runCatching { naviView.rootView }.getOrNull() ?: naviView
        val screenWidth = (naviView.width.takeIf { it > 0 } ?: root.width).takeIf { it > 0 } ?: return
        val targetWidth = (screenWidth * INTERSECTION_WIDTH_RATIO).toInt()
        val targetHeight = (targetWidth * INTERSECTION_ASPECT_RATIO).toInt()
        val visited = HashSet<View>()
        fun walk(view: View) {
            if (!visited.add(view)) return
            if (view.javaClass.name.endsWith("ZoomInIntersectionView") &&
                view.layoutParams != null &&
                (view.width != targetWidth || view.height != targetHeight)
            ) {
                val lp = view.layoutParams
                lp.width = targetWidth
                lp.height = targetHeight
                if (lp is FrameLayout.LayoutParams) {
                    lp.gravity = Gravity.BOTTOM or Gravity.START
                    lp.leftMargin = dp(12)
                    lp.bottomMargin = dp(12)
                }
                view.layoutParams = lp
                view.requestLayout()
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    walk(view.getChildAt(index))
                }
            }
        }
        walk(root)
    }

    private fun startFunnyTurnHints() {
        if (!isSecondaryDisplay) return
        scope.launch {
            RideNaviSession.uiState.collect { state ->
                updateFunnyTurnHint(state)
            }
        }
    }

    private fun ensureFunnyTurnHint() {
        if (!isSecondaryDisplay || funnyTurnHintView != null) return
        val parent = naviView.parent as? ViewGroup ?: return
        val hint = TextView(context).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setBackgroundColor(0xCC111827.toInt())
            visibility = View.GONE
            isSingleLine = true
        }
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply {
            bottomMargin = dp(48)
        }
        parent.addView(hint, lp)
        funnyTurnHintView = hint
    }

    private fun updateFunnyTurnHint(state: RideNaviUiState) {
        if (!isSecondaryDisplay) return
        ensureFunnyTurnHint()
        val hint = funnyTurnHintView ?: return
        val naviInfo = state.naviInfo
        if (!state.naviStarted || naviInfo == null) {
            hint.visibility = View.GONE
            lastFunnyHintKey = null
            return
        }
        val key = "${naviInfo.iconType}:${naviInfo.nextRoadName}"
        if (key == lastFunnyHintKey && hint.visibility == View.VISIBLE) return
        lastFunnyHintKey = key
        hint.text = funnyTurnPrompt(naviInfo.iconType)
        hint.visibility = View.VISIBLE
        hint.bringToFront()
        funnyHintHideJob?.cancel()
        funnyHintHideJob = scope.launch {
            delay(3200L)
            if (lastFunnyHintKey == key) {
                hint.visibility = View.GONE
            }
        }
    }

    private fun funnyTurnPrompt(iconType: Int): String = when (iconType) {
        2, 3, 4, 8 -> "前方左转，别拐错啦～"
        5, 6, 7, 9 -> "前方右转，跟着箭头走就对啦"
        1 -> "直行，稳住别飘～"
        else -> "注意看仪表指示，别走神～"
    }

    private fun applyFineZoom(zoom: Float) {
        runCatching {
            naviView.map.moveCamera(CameraUpdateFactory.zoomTo(zoom))
        }
    }

    private fun scaleOfficialNaviInfoPanels() {
        // 边界：只缩高德官方 NaviInfoLayout_L/P 根节点。
        // 不改 AMapNaviView、不改内部文字/箭头/路名/距离的 layoutParams，避免再次破坏官方测量。
        scaleOfficialNaviInfoPanelFrom(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_left)
        scaleOfficialNaviInfoPanelFrom(com.amap.api.navi.R.id.navi_sdk_lbs_naviinfo_land_top)
        scaleOfficialNaviInfoPanelFrom(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_expand)
        scaleOfficialNaviInfoPanelFrom(com.amap.api.navi.R.id.navi_sdk_lbs_por_naviinfo_collapsed)
    }

    private fun scaleOfficialNaviInfoPanelFrom(anchorId: Int) {
        val anchor = naviView.findViewById<View>(anchorId) ?: return
        val panel = findOfficialNaviInfoPanel(anchor) ?: return
        panel.pivotX = 0f
        panel.pivotY = 0f
        if (panel.scaleX != SECONDARY_NAVI_INFO_PANEL_SCALE) {
            panel.scaleX = SECONDARY_NAVI_INFO_PANEL_SCALE
        }
        if (panel.scaleY != SECONDARY_NAVI_INFO_PANEL_SCALE) {
            panel.scaleY = SECONDARY_NAVI_INFO_PANEL_SCALE
        }
        if (panel.translationY != SECONDARY_NAVI_INFO_PANEL_TRANSLATION_Y_PX) {
            panel.translationY = SECONDARY_NAVI_INFO_PANEL_TRANSLATION_Y_PX
        }
    }

    private fun findOfficialNaviInfoPanel(anchor: View): View? {
        var current: View? = anchor
        while (current != null && current != naviView) {
            val className = current.javaClass.name
            if (className == OFFICIAL_NAVI_INFO_LAYOUT_L || className == OFFICIAL_NAVI_INFO_LAYOUT_P) {
                return current
            }
            current = current.parent as? View
        }
        return null
    }

    private fun dp(value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }

    private companion object {
        private const val TAG = "GTNaviDiag"
        const val VIEW_SYNC_INTERVAL_MS = 500L
        const val SECONDARY_NAVI_INFO_PANEL_SCALE = 0.675f
        const val SECONDARY_NAVI_INFO_PANEL_TRANSLATION_Y_PX = -16f
        const val SECONDARY_POINT_TO_CENTER_Y_RATIO = 0.5f
        const val INTERSECTION_WIDTH_RATIO = 0.30f
        const val INTERSECTION_ASPECT_RATIO = 0.62f
        const val TRAFFIC_BAR_HEIGHT_RATIO = 0.78f
        const val OFFICIAL_NAVI_INFO_LAYOUT_L = "com.amap.api.navi.view.NaviInfoLayout_L"
        const val OFFICIAL_NAVI_INFO_LAYOUT_P = "com.amap.api.navi.view.NaviInfoLayout_P"
        val SECONDARY_NAVI_NIGHT_REAPPLY_DELAYS_MS = longArrayOf(0L, 120L, 350L, 900L, 1800L)
        val REFLECTED_NAVI_OPTIONS_FIELDS = arrayOf("be", "mAMapNaviViewOptions")
    }

    private fun diag(message: String) {
        GtLog.i(TAG, "ViewHost[$viewId secondary=$isSecondaryDisplay] $message")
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
        .append("\nlat=").append(String.format(Locale.US, "%.6f", coord.latitude))
        .append("\nlng=").append(String.format(Locale.US, "%.6f", coord.longitude))
        .append("\naccuracy=").append(String.format(Locale.US, "%.1f", location.accuracy)).append("m")
        .append("\naltitude=").append(String.format(Locale.US, "%.1f", location.altitude)).append("m")
        .append("\nspeed=").append(String.format(Locale.US, "%.2f", location.speed)).append("m/s")
        .append("\nbearing=").append(String.format(Locale.US, "%.1f", location.bearing)).append("°")
        .append("\nroadBearing=").append(String.format(Locale.US, "%.1f", location.roadBearing)).append("°")
        .append("\ntime=").append(timeText)
        .append("\nlocationType=").append(location.locationType)
        .append("\nmatch=").append(location.isMatchNaviPath)
    return builder.toString()
}

