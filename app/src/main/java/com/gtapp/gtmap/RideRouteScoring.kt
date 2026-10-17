package com.gtapp.gtmap

import com.amap.api.navi.model.AMapNaviPath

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

