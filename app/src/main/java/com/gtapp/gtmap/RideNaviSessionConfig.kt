package com.gtapp.gtmap

import android.graphics.Bitmap

data class RideNaviSessionConfig(
    val startLat: Double,
    val startLng: Double,
    val endLat: Double,
    val endLng: Double,
    val simulateNavigation: Boolean = false,
    val simulationSpeedKmh: Int = DEFAULT_SIMULATION_SPEED_KMH
)

const val DEFAULT_SIMULATION_SPEED_KMH = 40

data class RideNaviGuidanceState(
    val primaryText: String = "",
    val secondaryText: String = "",
    val remainingDistanceText: String = "",
    val remainingTimeText: String = "",
    val speedText: String = "",
    val maneuverIcon: Bitmap? = null,
    val trafficLightText: String = "",
    val trafficFacilityText: String = "",
    val trafficCongestionText: String = ""
)

data class RideNaviUiCallbacks(
    val onRouteInfoChanged: (String) -> Unit = {},
    val onGpsInfoChanged: (String) -> Unit = {},
    val onGpsVisibilityChanged: (Boolean) -> Unit = {},
    val onPermissionRequired: () -> Unit = {},
    val onFatalError: (String) -> Unit = {},
    val onGuidanceChanged: (RideNaviGuidanceState) -> Unit = {},
    val onSessionEnded: () -> Unit = {}
)
