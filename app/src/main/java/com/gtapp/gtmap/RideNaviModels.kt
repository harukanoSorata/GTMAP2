package com.gtapp.gtmap

import com.amap.api.navi.model.AMapNaviLocation
import com.amap.api.navi.model.AMapNaviPath
import com.amap.api.navi.model.NaviInfo
import com.amap.api.navi.model.NaviLatLng

enum class RideNaviRouteStatus {
    Idle,
    WaitingLocation,
    Planning,
    Ready,
    Navigating,
    Failed
}

enum class RideRouteOptionKind {
    GoodRide,
    SmallRoad,
    AvoidSmallRoad
}

data class RideRouteOption(
    val routeId: Int,
    val kind: RideRouteOptionKind,
    val path: AMapNaviPath,
    val distanceKm: Double,
    val timeMinutes: Int,
    val turnDensity: Double
)

data class RideNaviUiState(
    val destination: NaviLatLng? = null,
    val routeStatus: RideNaviRouteStatus = RideNaviRouteStatus.Idle,
    val naviReady: Boolean = false,
    val pendingRoute: Boolean = false,
    val routeReady: Boolean = false,
    val naviStarted: Boolean = false,
    val isSimulating: Boolean = false,
    val gpsStarted: Boolean = false,
    val requiredViewLoaded: Boolean = false,
    val lastNaviLocation: AMapNaviLocation? = null,
    val naviPath: AMapNaviPath? = null,
    val routeOptions: List<RideRouteOption> = emptyList(),
    val selectedRouteId: Int? = null,
    val naviInfo: NaviInfo? = null,
    val routeDistanceKm: Double? = null,
    val routeTimeMinutes: Int? = null,
    val initFailed: Boolean = false
)

data class RideNaviDisplayState(
    val naviMode: Int? = null,
    val showMode: Int? = null,
    val mapType: Int? = null,
    val trafficLine: Boolean? = null,
    val tilt: Int? = null,
    val zoom: Float? = null
) {
    fun mergeFrom(other: RideNaviDisplayState): RideNaviDisplayState {
        return RideNaviDisplayState(
            naviMode = other.naviMode ?: naviMode,
            showMode = other.showMode ?: showMode,
            mapType = other.mapType ?: mapType,
            trafficLine = other.trafficLine ?: trafficLine,
            tilt = other.tilt ?: tilt,
            zoom = other.zoom ?: zoom
        )
    }

    val isNightMode: Boolean?
        get() = mapType?.let { it == MAP_TYPE_NIGHT }

    companion object {
        const val MAP_TYPE_NIGHT = 3
        const val MAP_TYPE_DAY = 4
    }
}

