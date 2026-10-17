/**
 * 导航 Activity 壳，托管导航会话与地图 View。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.model.NaviLatLng
import com.gtapp.gtmap.device.instrument.connection.internal.PairingStatus
import com.gtapp.gtmap.garage.navigation.FormalDeviceModules
import kotlinx.coroutines.launch

class RideNaviActivity : ComponentActivity() {
    private lateinit var viewHost: RideNaviViewHost
    private lateinit var startNavigationButton: Button
    private lateinit var simulateRouteButton: Button
    private lateinit var promptDialogController: AppPromptDialogController
    private var endPoint: NaviLatLng? = null

    private fun isInstrumentConnected(): Boolean {
        val state = FormalDeviceModules.instrumentState.value
        return state.status == PairingStatus.DeviceReady && state.discoveredIp != null
    }

    private val locationPermissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = locationPermissions.any { result[it] == true }
            if (!granted) {
                showLocationPermissionPrompt()
            } else {
                RideNaviSession.onLocationPermissionAvailable(applicationContext)
            }
        }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        promptDialogController = AppPromptDialogController(this)
        readIntentConfig()
        val destination = endPoint
        if (destination == null) {
            showPromptAndFinish(
                title = "路线请求失败",
                message = getString(R.string.route_request_failed)
            )
            return
        }
        if (!RideNaviSession.ensureInitialized(applicationContext)) {
            showPromptAndFinish(
                title = "导航初始化失败",
                message = getString(R.string.navi_init_failed)
            )
            return
        }

        setContentView(R.layout.activity_ride_navi)
        startNavigationButton = findViewById<Button>(R.id.start_navigation_button).apply {
            setOnClickListener {
                if (!isInstrumentConnected()) {
                    showPrompt(
                        AppPromptState(
                            title = "请先连接仪表",
                            message = "请靠近仪表并确认仪表已开机后再开始导航。",
                            tone = AppPromptTone.Warning,
                        )
                    )
                    return@setOnClickListener
                }
                val started = RideNaviSession.startGpsNavigation()
                if (!started) {
                    showPrompt(
                        AppPromptState(
                            title = "暂时不能开始导航",
                            message = getString(R.string.begin_navi_unavailable)
                        )
                    )
                } else {
                    RideNaviSession.toggleCurrentThemeAfterNaviStart(
                        context = applicationContext,
                        targetNight = SettingsStore.isDarkModeEnabled(applicationContext),
                        reason = "activityGps"
                    )
                }
            }
        }
        simulateRouteButton = findViewById<Button>(R.id.simulate_route_button).apply {
            setOnClickListener {
                if (!isInstrumentConnected()) {
                    showPrompt(
                        AppPromptState(
                            title = "请先连接仪表",
                            message = "请靠近仪表并确认仪表已开机后再开始模拟导航。",
                            tone = AppPromptTone.Warning,
                        )
                    )
                    return@setOnClickListener
                }
                val started = RideNaviSession.startSimulationNavigation()
                if (!started) {
                    showPrompt(
                        AppPromptState(
                            title = "暂时不能开始模拟",
                            message = getString(R.string.simulate_route_unavailable)
                        )
                    )
                } else {
                    RideNaviSession.toggleCurrentThemeAfterNaviStart(
                        context = applicationContext,
                        targetNight = SettingsStore.isDarkModeEnabled(applicationContext),
                        reason = "activitySimulation"
                    )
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
        if (::promptDialogController.isInitialized) {
            promptDialogController.dismiss()
        }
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
            locationPermissions.forEach { SettingsStore.markPermissionRequested(this, it) }
            permissionLauncher.launch(locationPermissions)
        }
    }

    private fun hasAnyLocationPermission(): Boolean {
        return locationPermissions.any { hasPermission(it) }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun showPrompt(state: AppPromptState) {
        promptDialogController.show(state)
    }

    private fun showPromptAndFinish(title: String, message: String) {
        showPrompt(
            AppPromptState(
                title = title,
                message = message,
                onConfirm = { finish() },
                onDismiss = { finish() }
            )
        )
    }

    private fun showLocationPermissionPrompt() {
        val missing = locationPermissions.filterNot(::hasPermission)
        val openSettings = missing.all { permission ->
            SettingsStore.hasRequestedPermission(this, permission) &&
                !ActivityCompat.shouldShowRequestPermissionRationale(this, permission)
        }
        showPrompt(
            AppPromptState(
                title = "需要定位权限",
                message = "没有定位权限时，导航页无法拿到当前位置，也就不能正常规划路线和开始骑行导航。",
                tone = AppPromptTone.Warning,
                confirmLabel = if (openSettings) "去设置" else "开启权限",
                dismissLabel = "返回",
                onConfirm = {
                    if (openSettings) {
                        startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", packageName, null)
                            )
                        )
                        finish()
                    } else {
                        locationPermissions.forEach { SettingsStore.markPermissionRequested(this, it) }
                        permissionLauncher.launch(locationPermissions)
                    }
                },
                onDismiss = { finish() }
            )
        )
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
