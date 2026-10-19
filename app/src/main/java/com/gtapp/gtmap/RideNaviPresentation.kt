/**
 * 导航状态文案、诊断信息与展示映射。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import com.gtapp.gtmap.core.GtLog
import android.view.Display
import android.view.View
import android.widget.FrameLayout
import com.amap.api.maps.MapView
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.AMapNaviViewOptions
import com.amap.api.navi.enums.MapStyle
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RideNaviPresentation(
    outerContext: Context,
    display: Display
) : Presentation(outerContext, display) {
    private data class DisplayMode(
        val showOfficialNavigation: Boolean,
        val warmOfficialNavigation: Boolean
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val clockFormatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private var locationViewHost: SecondaryLocationViewHost? = null
    private var viewHost: RideNaviViewHost? = null
    private var clockView: TextView? = null
    private var locationContainer: View? = null
    private var navigationContainer: View? = null
    private var clockJob: Job? = null
    private var displayMode: DisplayMode? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        diag("onCreate display=${display.displayId} savedState=${savedInstanceState != null}")
        RideNaviSession.ensureInitialized(context)
        // 异显示屏由 Service 创建，进入布局前先补齐 APP 的日夜地图状态。
        RideNaviSession.syncDarkModeFromSettings(context)
        setContentView(R.layout.presentation_secondary_navigation)
        clockView = findViewById(R.id.secondary_clock)
        locationContainer = findViewById(R.id.secondary_location_container)
        navigationContainer = findViewById(R.id.secondary_navigation_container)

        locationViewHost = SecondaryLocationViewHost(
            context = context,
            mapView = findViewById<MapView>(R.id.location_map),
            clockView = clockView as TextView,
            statusTitleView = findViewById<TextView>(R.id.secondary_status_title),
            statusSubtitleView = findViewById<TextView>(R.id.secondary_status_subtitle)
        ).also { host ->
            host.create(savedInstanceState)
        }

        val naviView = createSecondaryNaviView()

        viewHost = RideNaviViewHost(
            context = context,
            viewId = VIEW_ID,
            naviView = naviView,
            routeInfoView = findViewById<TextView>(R.id.route_info),
            gpsInfoView = findViewById<TextView>(R.id.gps_info),
            loadingOverlayView = findViewById<View>(R.id.navi_loading_overlay),
            loadingTextView = findViewById<TextView>(R.id.navi_loading_text),
            idleClockView = clockView,
            isSecondaryDisplay = true,
            onBackRequested = {
                RideNaviSession.endNavigation(stopGps = false)
            }
        ).also { host ->
            host.create(savedInstanceState)
        }

        startClock()
        observeUiState()
        updateDisplayedMode(RideNaviSession.uiState.value)
        diag("onCreate done")
    }

    private fun createSecondaryNaviView(): AMapNaviView {
        val container = findViewById<FrameLayout>(R.id.navi_view_container)
        val naviView = AMapNaviView(context, buildSecondaryNaviOptions()).apply {
            id = R.id.navi_view
            keepScreenOn = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        // 导航地图样式属于初始化参数，XML 默认构造会先按白天样式建图。
        container.addView(naviView, 0)
        return naviView
    }

    private fun buildSecondaryNaviOptions(): AMapNaviViewOptions {
        return AMapNaviViewOptions().apply {
            setMapStyle(
                if (SettingsStore.isDarkModeEnabled(context)) MapStyle.NIGHT else MapStyle.DAY,
                ""
            )
        }
    }

    override fun dismiss() {
        diag("dismiss")
        clockJob?.cancel()
        clockJob = null
        locationViewHost?.pause()
        locationViewHost?.destroy()
        locationViewHost = null
        viewHost?.pause()
        viewHost?.destroy()
        viewHost = null
        clockView = null
        locationContainer = null
        navigationContainer = null
        scope.cancel()
        super.dismiss()
    }

    private fun observeUiState() {
        scope.launch {
            RideNaviSession.uiState.collect { state ->
                updateDisplayedMode(state)
            }
        }
    }

    private fun updateDisplayedMode(state: RideNaviUiState) {
        val nextMode = DisplayMode(
            showOfficialNavigation = state.naviStarted || state.isSimulating,
            warmOfficialNavigation = state.destination != null &&
                !state.naviStarted &&
                !state.isSimulating &&
                !state.requiredViewLoaded
        )
        if (displayMode != nextMode) {
            diag(
                "displayMode $displayMode -> $nextMode status=${state.routeStatus} " +
                    "pending=${state.pendingRoute} ready=${state.routeReady} requiredLoaded=${state.requiredViewLoaded}"
            )
            displayMode = nextMode
            if (nextMode.showOfficialNavigation) {
                navigationContainer?.visibility = View.VISIBLE
                locationContainer?.visibility = View.GONE
                locationViewHost?.pause()
                viewHost?.resume()
                navigationContainer?.bringToFront()
            } else {
                navigationContainer?.visibility =
                    if (nextMode.warmOfficialNavigation) View.VISIBLE else View.GONE
                navigationContainer?.alpha = if (nextMode.warmOfficialNavigation) 0.01f else 1f
                locationContainer?.visibility = View.VISIBLE
                locationViewHost?.resume()
                if (nextMode.warmOfficialNavigation) {
                    viewHost?.resume()
                } else {
                    viewHost?.pause()
                }
                locationContainer?.bringToFront()
            }
        }
        clockView?.visibility = if (nextMode.showOfficialNavigation) View.GONE else View.VISIBLE
        if (nextMode.showOfficialNavigation.not()) {
            clockView?.bringToFront()
        }
    }

    private fun startClock() {
        if (clockJob?.isActive == true) {
            return
        }
        clockJob = scope.launch {
            while (isActive) {
                clockView?.text = clockFormatter.format(Date())
                val remainder = System.currentTimeMillis() % 1000L
                delay(if (remainder == 0L) 1000L else 1000L - remainder)
            }
        }
    }

    companion object {
        const val VIEW_ID = "secondary_presentation"
        private const val TAG = "GTNaviDiag"
    }

    private fun diag(message: String) {
        GtLog.i(TAG, "Presentation $message")
    }
}
