package com.gtapp.gtmap

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.view.Display
import android.view.View
import com.amap.api.navi.AMapNaviView
import com.amap.api.maps.MapView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class RideNaviPresentation(
    outerContext: Context,
    display: Display
) : Presentation(outerContext, display) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var locationViewHost: SecondaryLocationViewHost? = null
    private var viewHost: RideNaviViewHost? = null
    private var clockView: View? = null
    private var locationContainer: View? = null
    private var navigationContainer: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RideNaviSession.ensureInitialized(context)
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
            host.resume()
        }

        viewHost = RideNaviViewHost(
            context = context,
            viewId = VIEW_ID,
            naviView = findViewById<AMapNaviView>(R.id.navi_view),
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
            host.resume()
        }
        observeUiState()
        updateDisplayedMode(
            RideNaviSession.uiState.value.naviStarted || RideNaviSession.uiState.value.isSimulating
        )
    }

    override fun dismiss() {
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
                updateDisplayedMode(state.naviStarted || state.isSimulating)
            }
        }
    }

    private fun updateDisplayedMode(showOfficialNavigation: Boolean) {
        navigationContainer?.visibility = View.VISIBLE
        locationContainer?.visibility = if (showOfficialNavigation) View.GONE else View.VISIBLE
        if (showOfficialNavigation) {
            navigationContainer?.bringToFront()
        } else {
            locationContainer?.bringToFront()
        }
        clockView?.bringToFront()
    }

    companion object {
        const val VIEW_ID = "secondary_presentation"
    }
}
