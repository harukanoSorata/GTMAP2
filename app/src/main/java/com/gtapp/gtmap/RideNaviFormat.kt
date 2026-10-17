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
import com.amap.api.navi.enums.TransportType
import com.amap.api.navi.enums.TravelStrategy
import com.amap.api.navi.model.AMapCalcRouteResult
import com.amap.api.navi.model.AMapNaviLocation
import com.amap.api.navi.model.AMapNaviPath
import com.amap.api.navi.model.AMapTravelInfo
import com.amap.api.navi.model.NaviInfo
import com.amap.api.navi.model.NaviLatLng
import com.amap.api.navi.model.NaviPoi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun RideNaviSession.viewSetSummary(): String {
    return synchronized(viewLock) {
        "required=$requiredLoadedViewId attached=${attachedViewIds.toList()} loaded=${loadedViewIds.toList()}"
    }
}

internal fun RideNaviSession.routePathSummary(): String {
    val navi = aMapNavi
    return "mapKeys=${navi?.naviPaths?.keys?.toList()} currentPath=${navi?.naviPath != null}"
}

internal fun RideNaviSession.formatRouteResult(routeResult: AMapCalcRouteResult?): String {
    routeResult ?: return "result=null"
    return "errorCode=${routeResult.errorCode} desc=${routeResult.errorDescription} " +
        "detail=${routeResult.errorDetail} calcType=${routeResult.calcRouteType} " +
        "routeIds=${routeResult.routeid?.joinToString()}"
}

internal fun RideNaviSession.formatLatLng(point: NaviLatLng?): String {
    return point?.let { "${it.latitude},${it.longitude}" } ?: "null"
}

internal fun RideNaviSession.formatLatLng(point: LatLng?): String {
    return point?.let { "${it.latitude},${it.longitude}" } ?: "null"
}
