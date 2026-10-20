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
import android.widget.LinearLayout
import android.widget.TextView
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.AMapNaviViewListener
import com.amap.api.navi.AMapNaviViewOptions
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
    private var customTurnPanel: TextView? = null
    private var customProgressBar: View? = null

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
        startSecondaryTweakLoop()
        syncGpsInfoVisibility(force = true)
        syncCurrentViewState()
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
                updateCustomOverlay(state)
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

    private fun ensureCustomOverlay() {
        if (!isSecondaryDisplay || customTurnPanel != null) return
        val parent = naviView.parent as? ViewGroup ?: return
        val panel = TextView(context).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(0xE6161D27.toInt())
            maxLines = 2
            visibility = View.GONE
        }
        parent.addView(
            panel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            ).apply {
                topMargin = dp(12)
                leftMargin = dp(12)
                rightMargin = dp(64)
            }
        )
        val bar = View(context).apply {
            setBackgroundColor(0xFF19B562.toInt())
        }
        val label = TextView(context).apply {
            text = "全程"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 10f
            gravity = Gravity.CENTER
        }
        val progressBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(bar, LinearLayout.LayoutParams(dp(10), 0, 1f))
            addView(label, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(18)
            ))
        }
        parent.addView(
            progressBox,
            FrameLayout.LayoutParams(
                dp(34),
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.END or Gravity.CENTER_VERTICAL,
            ).apply {
                rightMargin = dp(8)
            }
        )
        customTurnPanel = panel
        customProgressBar = progressBox
    }

    private fun updateCustomOverlay(state: RideNaviUiState) {
        if (!isSecondaryDisplay) return
        val navigating = state.naviStarted ||
            state.isSimulating ||
            state.routeStatus == RideNaviRouteStatus.Navigating
        val info = state.naviInfo
        if (!navigating || info == null) {
            customTurnPanel?.visibility = View.GONE
            customProgressBar?.visibility = View.GONE
            return
        }
        ensureCustomOverlay()
        val panel = customTurnPanel ?: return
        val progress = customProgressBar ?: return
        val distance = info.pathRetainDistance.coerceAtLeast(0)
        val distanceText = if (distance >= 1000) {
            String.format(Locale.US, "%.1f公里", distance / 1000f)
        } else {
            "${distance}米"
        }
        val turn = when (info.iconType) {
            2, 3, 4, 8 -> "左转"
            5, 6, 7, 9 -> "右转"
            1 -> "直行"
            else -> "转向"
        }
        val road = info.nextRoadName?.takeIf { it.isNotBlank() } ?: "无名道路"
        panel.text = "$distanceText · $turn\n进入$road"
        panel.visibility = View.VISIBLE
        progress.visibility = View.VISIBLE
        panel.bringToFront()
        progress.bringToFront()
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
            // Official custom-UI approach: hide the complete built-in HUD.
            // The secondary display renders its own minimal overlay instead.
            options.setLayoutVisible(false)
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
            // Official custom-UI approach: hide the complete built-in HUD.
            // The secondary display renders its own minimal overlay instead.
            options.setLayoutVisible(false)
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
     * Keep the SDK's built-in route overview bar but make it taller. The
     * built-in TrafficProgressBar is a normal view; its height can be extended
     * without replacing the SDK's update pipeline.
     */
    private fun stretchTrafficProgressBar() {
        if (!isSecondaryDisplay) return
        val root = runCatching { naviView.rootView }.getOrNull() ?: naviView
        val targetHeight = (root.height * TRAFFIC_BAR_HEIGHT_RATIO).toInt()
        if (targetHeight <= 0) return
        // Prefer the SDK's own id: this view is the green 全程 bar even when
        // the class is obfuscated or wrapped by a different layout.
        val bar = root.findViewById<View>(com.amap.api.navi.R.id.navi_sdk_lbs_navi_traffic_bar)
            ?: findTrafficBarByClass(root)
            ?: return
        if (bar.layoutParams != null && bar.layoutParams.height != targetHeight) {
            bar.layoutParams = bar.layoutParams.apply { height = targetHeight }
            bar.requestLayout()
        }
        val currentHeight = bar.height.takeIf { it > 0 } ?: return
        val fullHeightScale = (targetHeight.toFloat() / currentHeight).coerceAtLeast(1f)
        if (kotlin.math.abs(bar.scaleY - fullHeightScale) > 0.02f) {
            bar.pivotY = currentHeight / 2f
            bar.scaleY = fullHeightScale
        }
    }

    private fun findTrafficBarByClass(root: View): View? {
        val visited = HashSet<View>()
        var found: View? = null
        fun walk(view: View) {
            if (found != null || !visited.add(view)) return
            if (view.javaClass.name.contains("TrafficProgressBar") ||
                view.javaClass.name.contains("TmcBarView")
            ) {
                found = view
                return
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    walk(view.getChildAt(index))
                }
            }
        }
        walk(root)
        return found
    }

    /** Hide the blue lane-guidance strip even on SDK builds that ignore the option. */
    private fun hideLaneGuidanceByClass() {
        if (!isSecondaryDisplay) return
        val root = runCatching { naviView.rootView }.getOrNull() ?: naviView
        val visited = HashSet<View>()
        fun walk(view: View) {
            if (!visited.add(view)) return
            val name = view.javaClass.name
            if (name.endsWith("DriveWayView") || name.endsWith("DirectionView")) {
                view.visibility = View.GONE
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    walk(view.getChildAt(index))
                }
            }
        }
        walk(root)
    }

    /**
     * The SDK's zoom-in intersection picture covers too much of the secondary
     * map. Keep it, but scale it down to a bottom-left thumbnail. Using
     * scaleX/scaleY survives SDK re-layout of the view's layoutParams.
     */
    private fun shrinkIntersectionView() {
        if (!isSecondaryDisplay) return
        val root = runCatching { naviView.rootView }.getOrNull() ?: naviView
        val visited = HashSet<View>()
        fun walk(view: View) {
            if (!visited.add(view)) return
            val name = view.javaClass.name
            if (name.contains("ZoomInIntersection") ||
                name.contains("CrossDisplay") ||
                name.contains("IntersectionView")
            ) {
                // On the secondary dashboard this picture is not a thumbnail:
                // it covers the map and hides the route. Hide it entirely.
                view.visibility = View.GONE
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    walk(view.getChildAt(index))
                }
            }
        }
        walk(root)
    }

    private fun startSecondaryTweakLoop() {
        if (!isSecondaryDisplay) return
        scope.launch {
            while (isActive) {
                if (naviView.width > 0 && naviView.height > 0) {
                    applySecondaryUiTweaks()
                }
                delay(500L)
            }
        }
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
        const val TRAFFIC_BAR_HEIGHT_RATIO = 0.98f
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

