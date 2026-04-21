package com.gtapp.gtmap

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.model.NaviLatLng
import kotlinx.coroutines.launch

class RideNaviActivity : ComponentActivity() {
    private lateinit var viewHost: RideNaviViewHost
    private lateinit var startNavigationButton: Button
    private lateinit var simulateRouteButton: Button
    private var endPoint: NaviLatLng? = null

    private val locationPermissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = locationPermissions.any { result[it] == true }
            if (!granted) {
                Toast.makeText(this, R.string.location_permission_required, Toast.LENGTH_LONG).show()
                finish()
            } else {
                RideNaviSession.onLocationPermissionAvailable(applicationContext)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIntentConfig()
        val destination = endPoint
        if (destination == null) {
            Toast.makeText(this, R.string.route_request_failed, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (!RideNaviSession.ensureInitialized(applicationContext)) {
            Toast.makeText(this, R.string.navi_init_failed, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        setContentView(R.layout.activity_ride_navi)
        startNavigationButton = findViewById<Button>(R.id.start_navigation_button).apply {
            setOnClickListener {
                val started = RideNaviSession.startGpsNavigation()
                if (!started) {
                    Toast.makeText(
                        this@RideNaviActivity,
                        R.string.begin_navi_unavailable,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        simulateRouteButton = findViewById<Button>(R.id.simulate_route_button).apply {
            setOnClickListener {
                val started = RideNaviSession.startSimulationNavigation()
                if (!started) {
                    Toast.makeText(
                        this@RideNaviActivity,
                        R.string.simulate_route_unavailable,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        viewHost = RideNaviViewHost(
            context = this,
            viewId = ACTIVITY_VIEW_ID,
            naviView = findViewById<AMapNaviView>(R.id.navi_view),
            routeInfoView = findViewById<TextView>(R.id.route_info),
            gpsInfoView = findViewById<TextView>(R.id.gps_info),
            loadingOverlayView = findViewById<View>(R.id.navi_loading_overlay),
            loadingTextView = findViewById<TextView>(R.id.navi_loading_text),
            onBackRequested = {
                finish()
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            }
        )
        viewHost.create(savedInstanceState)
        ensureLocationPermission()
        RideNaviSession.requestNavigation(
            context = applicationContext,
            destination = destination,
            hasLocationPermission = hasAnyLocationPermission(),
            requiredViewId = ACTIVITY_VIEW_ID
        )
        observeUiState()
    }

    override fun onResume() {
        super.onResume()
        if (::viewHost.isInitialized) {
            viewHost.resume()
        }
    }

    override fun onPause() {
        if (::viewHost.isInitialized) {
            viewHost.pause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        val shouldEndNavigation = isFinishing
        if (::viewHost.isInitialized) {
            viewHost.destroy()
        }
        if (shouldEndNavigation) {
            RideNaviSession.endNavigation(stopGps = false)
        }
        super.onDestroy()
    }

    private fun readIntentConfig() {
        val endLat = intent.getDoubleExtra(EXTRA_END_LAT, Double.NaN)
        val endLng = intent.getDoubleExtra(EXTRA_END_LNG, Double.NaN)
        endPoint = if (!endLat.isNaN() && !endLng.isNaN()) {
            NaviLatLng(endLat, endLng)
        } else {
            RideNaviSession.currentDestination()
        }
    }

    private fun ensureLocationPermission() {
        if (hasAnyLocationPermission()) {
            RideNaviSession.onLocationPermissionAvailable(applicationContext)
        } else {
            permissionLauncher.launch(locationPermissions)
        }
    }

    private fun hasAnyLocationPermission(): Boolean {
        return locationPermissions.any { hasPermission(it) }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun observeUiState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                RideNaviSession.uiState.collect { state ->
                    startNavigationButton.isEnabled =
                        state.routeReady &&
                            state.requiredViewLoaded &&
                            (!state.naviStarted || state.isSimulating)
                    startNavigationButton.text = getString(
                        if (state.naviStarted && !state.isSimulating) {
                            R.string.begin_navi_running
                        } else {
                            R.string.begin_navi_button
                        }
                    )
                    simulateRouteButton.isEnabled =
                        state.routeReady && state.requiredViewLoaded && !state.isSimulating
                    simulateRouteButton.text = getString(
                        if (state.isSimulating) {
                            R.string.simulate_route_running
                        } else {
                            R.string.simulate_route_button
                        }
                    )
                }
            }
        }
    }

    companion object {
        private const val ACTIVITY_VIEW_ID = "main_activity"
        const val EXTRA_END_LAT = "extra_end_lat"
        const val EXTRA_END_LNG = "extra_end_lng"
    }
}
