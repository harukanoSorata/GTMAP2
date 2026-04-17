package com.gtapp.gtmap

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.amap.api.maps.AMapException
import com.amap.api.navi.AMapNavi
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.AMapNaviViewListener
import com.amap.api.navi.SimpleNaviListener
import com.amap.api.navi.enums.NaviType
import com.amap.api.navi.enums.TransportType
import com.amap.api.navi.model.AMapCalcRouteResult
import com.amap.api.navi.model.AMapNaviLocation
import com.amap.api.navi.model.AMapTravelInfo
import com.amap.api.navi.model.NaviLatLng
import java.text.DateFormat
import java.util.Date

class RideNaviActivity : ComponentActivity(), AMapNaviViewListener {
    private lateinit var naviView: AMapNaviView
    private var aMapNavi: AMapNavi? = null
    private var naviReady = false
    private var pendingRoute = false
    private var routeReady = false
    private var naviStarted = false
    private var gpsStarted = false
    private var naviViewLoaded = false
    private var allowStartPointFallback = false
    private var routeRequestedFromCurrentLocation = false

    private var startPoint: NaviLatLng? = null
    private var endPoint: NaviLatLng? = null

    private lateinit var routeInfo: TextView
    private lateinit var gpsInfoView: TextView
    private var showGpsInfo = false
    private var lastNaviLocation: AMapNaviLocation? = null
    private val startPointFallbackRunnable = Runnable {
        allowStartPointFallback = true
        requestRideRouteIfPossible()
    }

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
                startGpsIfNeeded()
            }
        }

    private val naviListener = object : SimpleNaviListener() {
        override fun onInitNaviSuccess() {
            naviReady = true
            startGpsIfNeeded()
            scheduleStartPointFallbackIfNeeded()
            requestRideRouteIfPossible()
        }

        override fun onCalculateRouteSuccess(routeResult: AMapCalcRouteResult?) {
            pendingRoute = false
            routeReady = true
            updateRouteInfo()
            startNavigationIfReady()
        }

        override fun onCalculateRouteFailure(routeResult: AMapCalcRouteResult?) {
            pendingRoute = false
            if (routeRequestedFromCurrentLocation && startPoint != null && !allowStartPointFallback) {
                allowStartPointFallback = true
                requestRideRouteIfPossible()
                return
            }
            routeReady = false
            routeInfo.text = getString(R.string.route_failed)
            Toast.makeText(this@RideNaviActivity, R.string.route_failed, Toast.LENGTH_LONG).show()
        }

        override fun onStartNavi(type: Int) {
            routeInfo.text = getString(R.string.route_navigating)
        }

        override fun onLocationChange(location: AMapNaviLocation?) {
            lastNaviLocation = location
            if (showGpsInfo) {
                gpsInfoView.text = formatNaviLocationInfo(location)
            }
            if (!routeReady && !pendingRoute) {
                requestRideRouteIfPossible()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ride_navi)

        readIntentConfig()

        naviView = findViewById(R.id.navi_view)
        naviView.onCreate(savedInstanceState)
        naviView.setAMapNaviViewListener(this)

        routeInfo = findViewById(R.id.route_info)
        routeInfo.text = getString(R.string.location_loading)

        gpsInfoView = findViewById(R.id.gps_info)
        showGpsInfo = SettingsStore.isShowGpsInfo(this)
        applyGpsInfoVisibility()

        initNavi()
        ensureLocationPermission()
    }

    override fun onResume() {
        super.onResume()
        naviView.onResume()
        showGpsInfo = SettingsStore.isShowGpsInfo(this)
        applyGpsInfoVisibility()
    }

    override fun onPause() {
        super.onPause()
        naviView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        naviView.removeCallbacks(startPointFallbackRunnable)
        naviView.onDestroy()
        aMapNavi?.removeAMapNaviListener(naviListener)
        aMapNavi?.stopNavi()
        aMapNavi?.stopGPS()
        AMapNavi.destroy()
    }

    private fun initNavi() {
        try {
            aMapNavi = AMapNavi.getInstance(applicationContext)
        } catch (e: AMapException) {
            Toast.makeText(this, R.string.navi_init_failed, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        aMapNavi?.addAMapNaviListener(naviListener)
        aMapNavi?.setUseInnerVoice(true, true)
        aMapNavi?.setIsNaviTravelView(true)
        aMapNavi?.setTravelInfo(AMapTravelInfo(TransportType.Ride))
    }

    private fun ensureLocationPermission() {
        if (hasAnyLocationPermission()) {
            startGpsIfNeeded()
        } else {
            permissionLauncher.launch(locationPermissions)
        }
    }

    private fun startGpsIfNeeded() {
        if (!naviReady || gpsStarted || !hasAnyLocationPermission()) {
            return
        }
        gpsStarted = aMapNavi?.startGPS() == true
        if (!gpsStarted) {
            Toast.makeText(this, getString(R.string.location_error, "gps"), Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun hasAnyLocationPermission(): Boolean {
        return locationPermissions.any { hasPermission(it) }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestRideRouteIfPossible() {
        val end = endPoint
        val navi = aMapNavi
        if (!naviReady || !naviViewLoaded || pendingRoute || routeReady || end == null || navi == null) {
            return
        }
        val success = when {
            hasUsableNaviLocation(lastNaviLocation) -> {
                routeRequestedFromCurrentLocation = true
                pendingRoute = true
                routeInfo.text = getString(R.string.route_planning)
                navi.calculateRideRoute(end)
            }
            allowStartPointFallback && startPoint != null -> {
                routeRequestedFromCurrentLocation = false
                pendingRoute = true
                routeInfo.text = getString(R.string.route_planning)
                navi.calculateRideRoute(startPoint, end)
            }
            else -> {
                routeInfo.text = getString(R.string.location_loading)
                scheduleStartPointFallbackIfNeeded()
                return
            }
        }
        if (!success) {
            pendingRoute = false
            if (routeRequestedFromCurrentLocation && startPoint != null && !allowStartPointFallback) {
                allowStartPointFallback = true
                requestRideRouteIfPossible()
                return
            }
            routeReady = false
            routeInfo.text = getString(R.string.route_failed)
            Toast.makeText(this, R.string.route_request_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun startNavigationIfReady() {
        if (!naviViewLoaded || !routeReady || pendingRoute || naviStarted) {
            return
        }
        naviStarted = true
        aMapNavi?.startNavi(NaviType.GPS)
    }

    private fun scheduleStartPointFallbackIfNeeded() {
        if (!naviViewLoaded || allowStartPointFallback || startPoint == null || !::naviView.isInitialized) {
            return
        }
        naviView.removeCallbacks(startPointFallbackRunnable)
        naviView.postDelayed(startPointFallbackRunnable, START_POINT_FALLBACK_DELAY_MS)
    }

    private fun hasUsableNaviLocation(location: AMapNaviLocation?): Boolean {
        val coord = location?.coord ?: return false
        if (coord.latitude == 0.0 && coord.longitude == 0.0) {
            return false
        }
        return coord.latitude in -90.0..90.0 && coord.longitude in -180.0..180.0
    }

    private fun updateRouteInfo() {
        val path = aMapNavi?.naviPath
        if (path == null) {
            routeInfo.text = getString(R.string.route_ready_unknown)
            return
        }
        val distanceKm = path.allLength / 1000.0
        val timeMinutes = path.allTime / 60
        routeInfo.text = getString(
            R.string.route_ready,
            String.format("%.1f", distanceKm),
            timeMinutes
        )
    }

    private fun readIntentConfig() {
        val startLat = intent.getDoubleExtra(EXTRA_START_LAT, Double.NaN)
        val startLng = intent.getDoubleExtra(EXTRA_START_LNG, Double.NaN)
        val endLat = intent.getDoubleExtra(EXTRA_END_LAT, Double.NaN)
        val endLng = intent.getDoubleExtra(EXTRA_END_LNG, Double.NaN)
        if (!startLat.isNaN() && !startLng.isNaN()) {
            startPoint = NaviLatLng(startLat, startLng)
        }
        if (!endLat.isNaN() && !endLng.isNaN()) {
            endPoint = NaviLatLng(endLat, endLng)
        }
        if (endPoint == null) {
            Toast.makeText(this, R.string.route_request_failed, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun applyGpsInfoVisibility() {
        gpsInfoView.visibility = if (showGpsInfo) View.VISIBLE else View.GONE
        if (showGpsInfo) {
            gpsInfoView.text = formatNaviLocationInfo(lastNaviLocation)
        }
    }

    private fun formatNaviLocationInfo(location: AMapNaviLocation?): String {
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

    override fun onNaviBackClick(): Boolean {
        finish()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        return true
    }

    override fun onNaviCancel() {
        finish()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    override fun onNaviSetting() {
    }

    override fun onNaviMapMode(naviMode: Int) {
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
        naviViewLoaded = true
        requestRideRouteIfPossible()
        startNavigationIfReady()
    }

    override fun onMapTypeChanged(mapType: Int) {
    }

    override fun onNaviViewShowMode(mode: Int) {
    }

    companion object {
        private const val START_POINT_FALLBACK_DELAY_MS = 5000L
        const val EXTRA_START_LAT = "extra_start_lat"
        const val EXTRA_START_LNG = "extra_start_lng"
        const val EXTRA_END_LAT = "extra_end_lat"
        const val EXTRA_END_LNG = "extra_end_lng"
    }
}
