/**
 * 导航路线、状态与视图模型。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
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



internal fun goodRideScore(
    path: AMapNaviPath,
    allPaths: List<AMapNaviPath>
): Double {
    val timeScore = normalize(path.allTime.toDouble(), allPaths.map { it.allTime.toDouble() })
    val lengthScore = normalize(path.allLength.toDouble(), allPaths.map { it.allLength.toDouble() })
    val turnScore = normalize(turnDensity(path), allPaths.map { turnDensity(it) })
    return timeScore * 0.5 + lengthScore * 0.2 + turnScore * 0.3
}

internal fun normalize(value: Double, allValues: List<Double>): Double {
    val min = allValues.minOrNull() ?: return 0.0
    val max = allValues.maxOrNull() ?: return 0.0
    if (max - min < 1e-6) {
        return 0.0
    }
    return (value - min) / (max - min)
}

internal fun turnDensity(path: AMapNaviPath): Double {
    val lengthKm = (path.allLength / 1000.0).coerceAtLeast(0.1)
    val steps = path.stepsCount.takeIf { it > 0 } ?: path.steps?.size ?: 0
    return steps / lengthKm
}

