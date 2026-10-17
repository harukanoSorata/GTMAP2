/**
 * 第二地点/备选地图 View 宿主。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import android.content.Context
import android.os.Bundle
import android.widget.TextView
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.CameraPosition
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.LatLngBounds
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.navi.model.AMapNaviLocation
import com.amap.api.navi.model.AMapNaviPath
import com.amap.api.navi.model.NaviInfo
import com.amap.api.navi.view.RouteOverLay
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

class SecondaryLocationViewHost(
    private val context: Context,
    private val mapView: MapView,
    private val clockView: TextView,
    private val statusTitleView: TextView,
    private val statusSubtitleView: TextView
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val clockFormatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private var created = false
    private var clockJob: Job? = null
    private var lastNightMode: Boolean? = null
    private var lastTrafficEnabled: Boolean? = null
    private var routeOverlays = linkedMapOf<Int, RouteOverLay>()
    private var lastRouteSignature: List<Pair<Int, Long>> = emptyList()
    private var lastSelectedRouteId: Int? = null
    private var lastOverviewSignature: String? = null
    private var locationMarker: Marker? = null
    private var lastCameraTarget: LatLng? = null
    private var lastCameraBearing: Float? = null

    fun create(savedInstanceState: Bundle?) {
        if (created) {
            return
        }
        created = true
        mapView.onCreate(savedInstanceState)
        configureMap()
        observeSession()
        updateClock()
    }

    fun resume() {
        if (!created) {
            return
        }
        mapView.onResume()
        startClock()
    }

    fun pause() {
        if (!created) {
            return
        }
        clockJob?.cancel()
        clockJob = null
        mapView.onPause()
    }

    fun destroy() {
        if (!created) {
            return
        }
        created = false
        clockJob?.cancel()
        clockJob = null
        scope.cancel()
        clearRouteOverlays()
        locationMarker?.remove()
        locationMarker = null
        mapView.onDestroy()
    }

    private fun configureMap() {
        val map = mapView.map
        map.uiSettings.isZoomControlsEnabled = false
        map.uiSettings.isMyLocationButtonEnabled = false
        map.uiSettings.isScaleControlsEnabled = false
        map.uiSettings.isRotateGesturesEnabled = false
        map.uiSettings.isTiltGesturesEnabled = false
        AmapBrandingController.hideAuthorizedLogo(map.uiSettings, mapView, "secondary_location")
        map.moveCamera(CameraUpdateFactory.zoomTo(16f))
        applyNightMode(RideNaviSession.displayState.value.isNightMode)
        applyTrafficEnabled(RideNaviSession.displayState.value.trafficLine)
    }

    private fun observeSession() {
        scope.launch {
            RideNaviSession.uiState.collect { state ->
                renderState(state)
            }
        }
        scope.launch {
            RideNaviSession.displayState.collect { state ->
                applyNightMode(state.isNightMode)
                applyTrafficEnabled(state.trafficLine)
            }
        }
    }

    private fun applyNightMode(isNightMode: Boolean?) {
        if (isNightMode == null || isNightMode == lastNightMode) {
            return
        }
        lastNightMode = isNightMode
        mapView.map.mapType = if (isNightMode) {
            AMap.MAP_TYPE_NIGHT
        } else {
            AMap.MAP_TYPE_NORMAL
        }
    }

    private fun applyTrafficEnabled(enabled: Boolean?) {
        if (enabled == null || enabled == lastTrafficEnabled) {
            return
        }
        lastTrafficEnabled = enabled
        mapView.map.isTrafficEnabled = enabled
    }

    private fun renderState(state: RideNaviUiState) {
        val shouldShowRoute = state.destination != null
        val shouldShowPreStartOverview = shouldShowRoute && state.routeReady && !state.naviStarted
        val shouldFollowLocation = !shouldShowPreStartOverview
        renderRoutes(
            routeOptions = state.routeOptions,
            selectedRouteId = state.selectedRouteId,
            shouldShowRoute = shouldShowRoute,
            showOverview = shouldShowPreStartOverview
        )
        renderLocation(
            location = state.lastNaviLocation,
            followLocation = shouldFollowLocation,
            rotateMarker = state.naviStarted
        )
        renderStatus(state)
    }

    private fun renderRoutes(
        routeOptions: List<RideRouteOption>,
        selectedRouteId: Int?,
        shouldShowRoute: Boolean,
        showOverview: Boolean
    ) {
        val availableRoutes = routeOptions.filter { it.path.coordList?.isNotEmpty() == true }
        if (!shouldShowRoute || availableRoutes.isEmpty()) {
            clearRouteOverlays()
            lastRouteSignature = emptyList()
            lastSelectedRouteId = null
            lastOverviewSignature = null
            return
        }

        val routeSignature = availableRoutes.map { it.routeId to it.path.pathid }
        val shouldRebuild = routeSignature != lastRouteSignature
        if (shouldRebuild) {
            clearRouteOverlays()
            availableRoutes.forEach { option ->
                routeOverlays[option.routeId] = RouteOverLay(mapView.map, option.path, context).also { overlay ->
                    overlay.setArrowOnRoute(option.routeId == selectedRouteId)
                    overlay.addToMap()
                }
            }
            lastRouteSignature = routeSignature
        }

        if (shouldRebuild || lastSelectedRouteId != selectedRouteId) {
            syncRouteSelection(selectedRouteId)
        }

        val overviewSignature = buildString {
            append(showOverview)
            append(':')
            append(selectedRouteId ?: -1)
            append(':')
            routeSignature.forEach { (routeId, pathId) ->
                append(routeId)
                append('-')
                append(pathId)
                append('|')
            }
        }
        if (showOverview && overviewSignature != lastOverviewSignature) {
            showRouteOverview(availableRoutes.map { it.path })
            lastOverviewSignature = overviewSignature
        } else if (!showOverview) {
            lastOverviewSignature = null
        }
    }

    private fun syncRouteSelection(selectedRouteId: Int?) {
        lastSelectedRouteId = selectedRouteId
        var zIndex = 1
        routeOverlays.forEach { (routeId, overlay) ->
            val isSelected = routeId == selectedRouteId || (selectedRouteId == null && routeOverlays.size == 1)
            overlay.setTransparency(if (isSelected) 1f else 0.25f)
            overlay.setZindex(if (isSelected) 200 + zIndex else zIndex)
            overlay.setArrowOnRoute(isSelected)
            zIndex += 1
        }
    }

    private fun renderLocation(
        location: AMapNaviLocation?,
        followLocation: Boolean,
        rotateMarker: Boolean
    ) {
        val coord = location?.coord
        if (coord == null) {
            locationMarker?.isVisible = false
            return
        }
        val target = LatLng(coord.latitude, coord.longitude)
        val marker = locationMarker ?: mapView.map.addMarker(
            MarkerOptions()
                .position(target)
                .anchor(0.5f, 0.5f)
                .setFlat(true)
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE))
        )?.also {
            locationMarker = it
        }
        marker ?: return
        marker.isVisible = true
        marker.position = target
        if (rotateMarker) {
            marker.rotateAngle = normalizeMarkerRotation(location)
        } else {
            marker.rotateAngle = 0f
        }
        if (followLocation) {
            updateCamera(target, location, rotateMarker)
        }
    }

    private fun updateCamera(target: LatLng, location: AMapNaviLocation, isNavigation: Boolean) {
        val zoom = if (isNavigation) 17.5f else 16f
        val tilt = if (isNavigation) 45f else 0f
        val bearing = if (isNavigation) normalizeCameraBearing(location) else 0f
        val targetChanged = lastCameraTarget?.let {
            distanceSquared(it, target) > CAMERA_MOVE_THRESHOLD_SQUARED
        } ?: true
        val bearingChanged = lastCameraBearing?.let { kotlin.math.abs(it - bearing) > CAMERA_BEARING_THRESHOLD } ?: true
        if (!targetChanged && !bearingChanged) {
            return
        }
        lastCameraTarget = target
        lastCameraBearing = bearing
        mapView.map.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition(target, zoom, tilt, bearing)
            )
        )
    }

    private fun renderStatus(state: RideNaviUiState) {
        if (state.destination == null) {
            statusTitleView.text = context.getString(R.string.secondary_idle_location_ready)
            statusSubtitleView.text = if (state.lastNaviLocation == null) {
                context.getString(R.string.location_loading)
            } else {
                context.getString(R.string.secondary_idle_waiting_navigation)
            }
            return
        }
        statusTitleView.text = buildNavigationTitle(state)
        statusSubtitleView.text = buildNavigationSubtitle(state)
    }

    private fun startClock() {
        if (clockJob?.isActive == true) {
            return
        }
        clockJob = scope.launch {
            while (isActive) {
                updateClock()
                val remainder = System.currentTimeMillis() % 1000L
                delay(if (remainder == 0L) 1000L else 1000L - remainder)
            }
        }
    }

    private fun updateClock() {
        clockView.text = clockFormatter.format(Date())
    }

    private fun buildNavigationTitle(state: RideNaviUiState): String {
        return when {
            !state.naviReady -> context.getString(R.string.route_preparing_engine)
            state.routeStatus == RideNaviRouteStatus.WaitingLocation -> context.getString(R.string.route_waiting_gps_fix)
            state.routeStatus == RideNaviRouteStatus.Planning -> context.getString(R.string.route_planning_multiple)
            state.routeStatus == RideNaviRouteStatus.Ready -> context.getString(R.string.route_preview_ready)
            state.routeStatus == RideNaviRouteStatus.Navigating ->
                state.naviInfo?.currentRoadName
                    ?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.route_navigating)
            state.routeStatus == RideNaviRouteStatus.Failed -> context.getString(R.string.route_failed)
            else -> context.getString(R.string.secondary_idle_location_ready)
        }
    }

    private fun buildNavigationSubtitle(state: RideNaviUiState): String {
        if (state.routeStatus == RideNaviRouteStatus.Ready) {
            val distanceKm = state.routeDistanceKm
            val timeMinutes = state.routeTimeMinutes
            if (distanceKm != null && timeMinutes != null) {
                return if (state.requiredViewLoaded) {
                    context.getString(
                        R.string.secondary_route_ready_wait_start,
                        String.format(Locale.getDefault(), "%.1f", distanceKm),
                        timeMinutes
                    )
                } else {
                    context.getString(
                        R.string.route_ready_wait_view,
                        String.format(Locale.getDefault(), "%.1f", distanceKm),
                        timeMinutes
                    )
                }
            }
            return context.getString(R.string.secondary_route_ready_wait_start_unknown)
        }
        val naviInfo: NaviInfo? = state.naviInfo
        if (naviInfo != null) {
            val nextRoad = naviInfo.nextRoadName?.takeIf { it.isNotBlank() }
            val remainDistance = naviInfo.pathRetainDistance
            val remainMinutes = (naviInfo.pathRetainTime / 60f).toInt()
            val remainDistanceText = if (remainDistance >= 1000) {
                String.format(Locale.getDefault(), "%.1f km", remainDistance / 1000f)
            } else {
                "$remainDistance m"
            }
            return if (nextRoad != null) {
                context.getString(
                    R.string.secondary_navigation_status,
                    remainDistanceText,
                    remainMinutes,
                    nextRoad
                )
            } else {
                context.getString(
                    R.string.secondary_navigation_status_no_road,
                    remainDistanceText,
                    remainMinutes
                )
            }
        }
        return when {
            !state.naviReady -> context.getString(R.string.route_preparing_engine_detail)
            state.routeStatus == RideNaviRouteStatus.WaitingLocation -> context.getString(R.string.route_waiting_gps_fix_detail)
            state.routeStatus == RideNaviRouteStatus.Planning -> context.getString(R.string.route_planning_multiple_detail)
            state.routeStatus == RideNaviRouteStatus.Navigating -> context.getString(R.string.route_navigating)
            state.routeStatus == RideNaviRouteStatus.Failed -> context.getString(R.string.route_failed)
            else -> context.getString(R.string.secondary_route_ready_wait_start_unknown)
        }
    }

    private fun clearRouteOverlays() {
        routeOverlays.values.forEach { overlay ->
            overlay.removeFromMap()
            overlay.destroy()
        }
        routeOverlays.clear()
    }

    private fun normalizeMarkerRotation(location: AMapNaviLocation): Float {
        val roadBearing = location.roadBearing
        if (roadBearing.isFinite() && roadBearing != 0f) {
            return roadBearing
        }
        val bearing = location.bearing
        return if (bearing.isFinite()) bearing else 0f
    }

    private fun normalizeCameraBearing(location: AMapNaviLocation): Float {
        val bearing = normalizeMarkerRotation(location)
        return (360f - bearing).mod(360f)
    }

    private fun distanceSquared(first: LatLng, second: LatLng): Double {
        val lat = first.latitude - second.latitude
        val lng = first.longitude - second.longitude
        return lat * lat + lng * lng
    }

    private fun showRouteOverview(paths: List<AMapNaviPath>) {
        val bounds = buildBoundsFromPaths(paths)
        if (bounds == null) {
            lastOverviewSignature = null
            return
        }
        lastCameraTarget = null
        lastCameraBearing = null
        mapView.post {
            if (!created) {
                return@post
            }
            mapView.map.animateCamera(
                CameraUpdateFactory.newLatLngBoundsRect(
                    bounds,
                    dp(40),
                    dp(40),
                    dp(72),
                    dp(140)
                )
            )
        }
    }

    private fun buildBoundsFromPaths(paths: List<AMapNaviPath>): LatLngBounds? {
        val builder = LatLngBounds.builder()
        var hasPoint = false
        paths.forEach { path ->
            val bounds = path.boundsForPath
            if (bounds != null) {
                builder.include(bounds.northeast)
                builder.include(bounds.southwest)
                hasPoint = true
            } else {
                path.coordList.orEmpty().forEach { point ->
                    builder.include(LatLng(point.latitude, point.longitude))
                    hasPoint = true
                }
            }
        }
        return if (hasPoint) builder.build() else null
    }

    private fun dp(value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }

    private companion object {
        const val CAMERA_MOVE_THRESHOLD_SQUARED = 0.00000001
        const val CAMERA_BEARING_THRESHOLD = 8f
    }
}
