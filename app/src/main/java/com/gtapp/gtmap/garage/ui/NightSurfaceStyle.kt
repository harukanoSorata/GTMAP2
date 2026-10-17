/**
 * 夜间模式表面边框/阴影样式。
 *
 * 边界：车库 UI/导航；不承载设备协议。
 */
package com.gtapp.gtmap.garage.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Surface depth is expressed through the contrast between the page and its
 * cards, never through drop shadows. This keeps daylight screens calm and
 * prevents the white halo from leaking into daylight mode.
 */
internal fun Modifier.nightSurfaceShadow(
    darkMode: Boolean,
    shape: Shape,
    lightElevation: Dp = 0.dp,
    darkElevation: Dp = 0.dp,
): Modifier = this

/**
 * Cards and buttons are separated from the page by surface contrast rather
 * than a visible outline. Keep this modifier as a stable call site so visual
 * treatment can remain centralized without leaking into business UI code.
 */
internal fun Modifier.nightSurfaceBorder(darkMode: Boolean, shape: Shape): Modifier = this
