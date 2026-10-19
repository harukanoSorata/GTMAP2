/**
 * 高德路线规划与路线候选评分。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.gtapp.gtmap.core.GtLog
import com.amap.api.maps.AMapException
import com.amap.api.maps.model.LatLng
import com.amap.api.navi.AMapNavi
import com.amap.api.navi.AMapNaviView
import com.amap.api.navi.SimpleNaviListener
import com.amap.api.navi.enums.AMapNaviViewShowMode
import com.amap.api.navi.enums.NaviType
import com.amap.api.navi.enums.PathPlanningStrategy
import com.amap.api.navi.model.AMapCalcRouteResult
import com.amap.api.navi.model.AMapNaviLocation
import com.amap.api.navi.model.AMapNaviPath
import com.amap.api.navi.model.NaviInfo
import com.amap.api.navi.model.NaviLatLng
import com.amap.api.navi.model.NaviPoi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

private const val ROUTE_TAG = "RideNavi"

internal fun RideNaviSession.requestRouteIfPossible() {
    val state = _uiState.value
    val destination = endPoint ?: state.destination
    val navi = aMapNavi
    val blockedReason = when {
        !state.naviReady -> "navi_not_ready"
        state.pendingRoute -> "pending_route"
        state.routeReady -> "route_ready"
        destination == null -> "destination_null"
        navi == null -> "navi_null"
        else -> null
    }
    if (blockedReason != null) {
        diag("requestRouteIfPossible skip reason=$blockedReason dest=${formatLatLng(destination)} state=${state.summary()}")
        return
    }
    navi ?: return
    destination ?: return
    val naviLocation = state.lastNaviLocation
    if (!hasUsableNaviLocation(naviLocation)) {
        diag("requestRouteIfPossible waitLocation reason=${locationDiagnostic(naviLocation)} state=${state.summary()}")
        if (state.routeStatus != RideNaviRouteStatus.WaitingLocation) {
            _uiState.value = state.copy(routeStatus = RideNaviRouteStatus.WaitingLocation)
        }
        return
    }
    val fromPoi = buildCurrentPoi(naviLocation) ?: run {
        diag("requestRouteIfPossible abort fromPoi_null reason=${locationDiagnostic(naviLocation)}")
        return
    }
    val toPoi = NaviPoi(
        "目的地",
        LatLng(destination.latitude, destination.longitude),
        null
    )
    val attemptId = ++routeAttemptSeq
    activeRouteAttemptId = attemptId
    // 体检打点：记录每次真实发给高德 SDK 的算路请求，方便和回调/errorCode 对齐。
    diag(
        "routeRequest#$attemptId start strategy=DRIVING_MULTIPLE_ROUTES_AVOID_HIGHSPEED from=${formatLatLng(fromPoi.coordinate)} " +
            "to=${formatLatLng(destination)} location=${locationDiagnostic(naviLocation)}"
    )
    _uiState.value = state.copy(
        destination = destination,
        pendingRoute = true,
        routeStatus = RideNaviRouteStatus.Planning,
        routeOptions = emptyList(),
        selectedRouteId = null,
        initFailed = false
    )
    val success =  runCatching {
        navi.calculateDriveRoute(
            fromPoi,
            toPoi,
            emptyList<NaviPoi>(),
            PathPlanningStrategy.DRIVING_MULTIPLE_ROUTES_AVOID_HIGHSPEED,
        )
    }.onFailure { error ->
        diag("routeRequest#$attemptId calculateDriveRoute AVOID_HIGHSPEED threw ${error.javaClass.simpleName}:${error.message}")
    }.getOrDefault(false)
    diag("routeRequest#$attemptId calculateDriveRoute AVOID_HIGHSPEED returned=$success")
    if (!success) {
        val fromLatLng = NaviLatLng(fromPoi.coordinate.latitude, fromPoi.coordinate.longitude)
        val toLatLng = NaviLatLng(destination.latitude, destination.longitude)
        val fallback = runCatching {
            navi.calculateDriveRoute(
                listOf(fromLatLng),
                listOf(toLatLng),
                PathPlanningStrategy.DRIVING_MULTIPLE_ROUTES_AVOID_HIGHSPEED,
            )
        }
            .onFailure { error ->
                diag("routeRequest#$attemptId calculateDriveRoute latLngFallback threw ${error.javaClass.simpleName}:${error.message}")
            }
            .getOrDefault(false)
        diag("routeRequest#$attemptId calculateDriveRoute latLngFallback returned=$fallback")
        if (!fallback) {
            diag("routeRequest#$attemptId failed before callback both request methods returned false")
            activeRouteAttemptId = null
            _uiState.value = _uiState.value.copy(
                pendingRoute = false,
                routeReady = false,
                naviStarted = false,
                routeStatus = RideNaviRouteStatus.Failed
            )
        } else {
            scheduleRouteTimeout(attemptId)
        }
    } else {
        scheduleRouteTimeout(attemptId)
    }
}

internal fun RideNaviSession.scheduleRouteTimeout(attemptId: Long) {
    mainHandler.postDelayed({
        if (activeRouteAttemptId != attemptId) {
            return@postDelayed
        }
        val current = _uiState.value
        if (!current.pendingRoute) {
            return@postDelayed
        }
        diag("routeRequest#$attemptId timeout after ${ROUTE_REQUEST_TIMEOUT_MS}ms state=${current.summary()}")
        activeRouteAttemptId = null
        _uiState.value = current.copy(
            pendingRoute = false,
            routeReady = false,
            naviStarted = false,
            isSimulating = false,
            naviPath = null,
            routeOptions = emptyList(),
            selectedRouteId = null,
            naviInfo = null,
            routeDistanceKm = null,
            routeTimeMinutes = null,
            routeStatus = RideNaviRouteStatus.Failed
        )
    }, ROUTE_REQUEST_TIMEOUT_MS)
}

internal fun RideNaviSession.buildCurrentPoi(location: AMapNaviLocation?): NaviPoi? {
    val coord = location?.coord ?: return null
    return NaviPoi(
        "当前位置",
        LatLng(coord.latitude, coord.longitude),
        null
    )
}

internal fun RideNaviSession.sameDestination(first: NaviLatLng?, second: NaviLatLng?): Boolean {
    if (first == null || second == null) {
        return first == second
    }
    return abs(first.latitude - second.latitude) < 1e-6 &&
        abs(first.longitude - second.longitude) < 1e-6
}

internal fun RideNaviSession.hasUsableNaviLocation(location: AMapNaviLocation?): Boolean {
    val coord = location?.coord ?: return false
    if (coord.latitude == 0.0 && coord.longitude == 0.0) {
        return false
    }
    if (coord.latitude !in -80.0..80.0 || coord.longitude !in -180.0..180.0) {
        return false
    }
    val time = location.time ?: return false
    val ageMs = (System.currentTimeMillis() - time).coerceAtLeast(0L)
    if (ageMs > MAX_LOCATION_AGE_MS) {
        return false
    }
    if (location.accuracy > MAX_LOCATION_ACCURACY_METERS) {
        return false
    }
    return true
}

internal fun RideNaviSession.locationDiagnostic(location: AMapNaviLocation?): String {
    val coord = location?.coord ?: return "missing_coord"
    if (coord.latitude == 0.0 && coord.longitude == 0.0) {
        return "zero_coord"
    }
    if (coord.latitude !in -80.0..80.0 || coord.longitude !in -180.0..180.0) {
        return "invalid_coord lat=${coord.latitude} lng=${coord.longitude}"
    }
    val time = location.time ?: return "missing_time lat=${coord.latitude} lng=${coord.longitude}"
    val ageMs = (System.currentTimeMillis() - time).coerceAtLeast(0L)
    if (ageMs > MAX_LOCATION_AGE_MS) {
        return "stale ageMs=$ageMs lat=${coord.latitude} lng=${coord.longitude} acc=${location.accuracy}"
    }
    if (location.accuracy > MAX_LOCATION_ACCURACY_METERS) {
        return "poor_accuracy acc=${location.accuracy} ageMs=$ageMs lat=${coord.latitude} lng=${coord.longitude}"
    }
    return "usable ageMs=$ageMs acc=${location.accuracy} lat=${coord.latitude} lng=${coord.longitude} type=${location.locationType}"
}

internal fun RideNaviSession.buildRouteOptions(
    routeIds: List<Int>,
    routeMap: Map<Int, AMapNaviPath>
): List<RideRouteOption> {
    val orderedEntries = routeIds.mapNotNull { routeId ->
        routeMap[routeId]?.let { routeId to it }
    }.ifEmpty {
        routeMap.entries
            .sortedBy { it.key }
            .map { it.key to it.value }
    }
    if (orderedEntries.isEmpty()) {
        return emptyList()
    }

    val rankingByKind = mapOf(
        RideRouteOptionKind.GoodRide to orderedEntries.sortedWith(
            compareBy<Pair<Int, AMapNaviPath>> { goodRideScore(it.second, orderedEntries.map { entry -> entry.second }) }
                .thenBy { it.second.allTime }
                .thenBy { it.second.allLength }
        ),
        RideRouteOptionKind.SmallRoad to orderedEntries.sortedWith(
            compareByDescending<Pair<Int, AMapNaviPath>> { turnDensity(it.second) }
                .thenBy { it.second.allLength }
        ),
        RideRouteOptionKind.AvoidSmallRoad to orderedEntries.sortedWith(
            compareBy<Pair<Int, AMapNaviPath>> { turnDensity(it.second) }
                .thenBy { it.second.allTime }
                .thenByDescending { it.second.allLength }
        )
    )

    val usedRouteIds = mutableSetOf<Int>()
    val assigned = linkedMapOf<RideRouteOptionKind, Pair<Int, AMapNaviPath>>()
    val orderedKinds = listOf(
        RideRouteOptionKind.GoodRide,
        RideRouteOptionKind.SmallRoad,
        RideRouteOptionKind.AvoidSmallRoad
    )

    orderedKinds.forEach { kind ->
        val selected = rankingByKind.getValue(kind).firstOrNull { it.first !in usedRouteIds }
            ?: orderedEntries.firstOrNull { it.first !in usedRouteIds }
        if (selected != null) {
            assigned[kind] = selected
            usedRouteIds += selected.first
        }
    }

    return orderedKinds.mapNotNull { kind ->
        val assignedRoute = assigned[kind] ?: return@mapNotNull null
        val path = assignedRoute.second
        RideRouteOption(
            routeId = assignedRoute.first,
            kind = kind,
            path = path,
            distanceKm = path.allLength / 1000.0,
            timeMinutes = path.allTime / 60,
            turnDensity = turnDensity(path)
        )
    }
}

internal fun RideNaviSession.buildSingleRouteFallbackOption(
    routeId: Int,
    path: AMapNaviPath
): RideRouteOption {
    return RideRouteOption(
        routeId = routeId,
        kind = RideRouteOptionKind.GoodRide,
        path = path,
        distanceKm = path.allLength / 1000.0,
        timeMinutes = path.allTime / 60,
        turnDensity = turnDensity(path)
    )
}

internal fun RideNaviSession.applyRouteSuccess(
    callbackRouteIds: List<Int>,
    source: String
) {
    val current = _uiState.value
    if (!current.pendingRoute) {
        diag("routeCallback active=$activeRouteAttemptId $source apply ignored reason=no_pending_route")
        return
    }
    val routeMap = aMapNavi?.naviPaths.orEmpty()
    val routeIds = callbackRouteIds.ifEmpty {
        routeMap.keys.sorted()
    }
    val fallbackPath = aMapNavi?.naviPath
    val routeOptions = buildRouteOptions(routeIds, routeMap).ifEmpty {
        fallbackPath?.let { path ->
            listOf(
                buildSingleRouteFallbackOption(
                    routeId = routeIds.firstOrNull()
                        ?: routeMap.keys.firstOrNull()
                        ?: SINGLE_ROUTE_FALLBACK_ID,
                    path = path
                )
            )
        }.orEmpty()
    }
    val selectedRouteId = current.selectedRouteId
        ?.takeIf { routeOptions.any { option -> option.routeId == it } }
        ?: routeOptions.firstOrNull()?.routeId
    if (selectedRouteId != null && routeOptions.map { it.routeId }.distinct().size > 1) {
        runCatching { aMapNavi?.selectRouteId(selectedRouteId) }
    }
    val selectedPath = routeOptions.firstOrNull { it.routeId == selectedRouteId }?.path
        ?: fallbackPath
    val shouldKeepNavigating = current.naviStarted
    activeRouteAttemptId = null
    diag(
        "routeCallback $source success built routeIds=$routeIds " +
            "optionIds=${routeOptions.map { it.routeId }} selected=$selectedRouteId " +
            "selectedPath=${selectedPath != null} fallbackPath=${fallbackPath != null}"
    )
    _uiState.value = current.copy(
        pendingRoute = false,
        routeReady = selectedPath != null,
        routeStatus = if (shouldKeepNavigating) {
            RideNaviRouteStatus.Navigating
        } else {
            RideNaviRouteStatus.Ready
        },
        naviPath = selectedPath,
        routeOptions = routeOptions,
        selectedRouteId = selectedRouteId,
        routeDistanceKm = selectedPath?.allLength?.div(1000.0),
        routeTimeMinutes = selectedPath?.allTime?.div(60),
        requiredViewLoaded = isRequiredViewLoaded()
    )
    if (!shouldKeepNavigating) {
        updateDisplayState(
            RideNaviDisplayState(
                showMode = AMapNaviViewShowMode.SHOW_MODE_DISPLAY_OVERVIEW
            )
        )
    }
}

