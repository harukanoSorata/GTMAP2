/**
 * 车锁/TBOX 地图卡片。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.location.Location
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gtapp.gtmap.R
import com.gtapp.gtmap.SearchResultItem
import com.gtapp.gtmap.AmapBrandingController
import com.gtapp.gtmap.garage.ui.nightSurfaceBorder
import com.gtapp.gtmap.garage.ui.nightSurfaceShadow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.material.icons.filled.MyLocation
import com.amap.api.maps.model.BitmapDescriptor
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.LatLngBounds
import androidx.core.content.ContextCompat
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.AMap
import com.amap.api.maps.MapView
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.MyLocationStyle
import java.util.Locale
import kotlin.math.roundToInt

internal val BikeLockCardShape = RoundedCornerShape(18.dp)
internal val BikeLockButtonShape = RoundedCornerShape(18.dp)
internal val BikeLockChoiceShape = RoundedCornerShape(18.dp)

internal fun bikeLockCardModifier(
    darkMode: Boolean,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(20.dp)
) = modifier
    .fillMaxWidth()
    .nightSurfaceShadow(darkMode, BikeLockCardShape, lightElevation = 2.dp)
    .clip(BikeLockCardShape)
    .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
    .nightSurfaceBorder(darkMode, BikeLockCardShape)
    .padding(padding)

private fun wgs84ToGcj02(lat: Double, lon: Double): Pair<Double, Double> {
    if (lat < 0.8293 || lat > 55.8271 || lon < 72.004 || lon > 137.8347) {
        return lat to lon
    }
    var dLat = transformLat(lon - 105.0, lat - 35.0)
    var dLon = transformLon(lon - 105.0, lat - 35.0)
    val radLat = lat / 180.0 * Math.PI
    var magic = Math.sin(radLat)
    magic = 1 - 0.00669342162296594323 * magic * magic
    val sqrtMagic = Math.sqrt(magic)
    dLat = (dLat * 180.0) / ((6378245.0 * (1 - 0.00669342162296594323)) / (magic * sqrtMagic) * Math.PI)
    dLon = (dLon * 180.0) / ((6378245.0 / sqrtMagic) * Math.cos(radLat) * Math.PI)
    return (lat + dLat) to (lon + dLon)
}

private fun transformLat(x: Double, y: Double): Double {
    var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
    ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0
    ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0
    ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320.0 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0
    return ret
}

private fun transformLon(x: Double, y: Double): Double {
    var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
    ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0
    ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0
    ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0
    return ret
}
@Composable
internal fun TboxLocationMap(
    darkMode: Boolean,
    latitude: Double?,
    longitude: Double?,
    userLocation: Location?,
    lastUpdatedAt: Long?,
    refreshing: Boolean,
    onRefreshLocation: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (expanded) BackHandler { expanded = false }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // Do not construct AMap synchronously during the first composition: entering a
    // vehicle container would otherwise block the main thread and look "stuck".
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var renderedLocationKey by remember { mutableStateOf<String?>(null) }
    var initialFitDone by remember { mutableStateOf(false) }
    var lastVehicleKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        mapView = MapView(context).apply {
            onCreate(null)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                onResume()
            }
        }
    }
    DisposableEffect(lifecycleOwner, mapView) {
        val view = mapView ?: return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_DESTROY -> runCatching { view.onDestroy() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Release the surface when leaving the vehicle page. Reusing a destroyed
            // MapView is what produced a black map after repeated garage <-> vehicle.
            runCatching { view.onPause() }
            runCatching { view.onDestroy() }
        }
    }

    val vehiclePoint = remember(latitude, longitude) {
        if (latitude != null && longitude != null) {
            val gcj = wgs84ToGcj02(latitude, longitude)
            LatLng(gcj.first, gcj.second)
        } else {
            null
        }
    }
    val userPoint = remember(userLocation?.latitude, userLocation?.longitude) {
        userLocation?.let {
            val gcj = wgs84ToGcj02(it.latitude, it.longitude)
            LatLng(gcj.first, gcj.second)
        }
    }
    val vehicleKey = vehiclePoint?.let { "%.6f,%.6f".format(Locale.US, it.latitude, it.longitude) }
    val userKey = userPoint?.let { "%.6f,%.6f".format(Locale.US, it.latitude, it.longitude) }
    val markerKey = "$vehicleKey|$userKey"
    val vehicleMarkerIcon = remember(context) { buildAmapVehicleMarker(context) }
    val userMarkerIcon = remember(context) { buildAmapUserMarker(context) }

    Column(modifier = Modifier.fillMaxWidth()) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (expanded) 560.dp else 260.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (darkMode) Color(0xFF1A1C20) else Color(0xFFE9EEF5))
    ) {
        mapView?.let { map ->
            AndroidView(
                factory = { map },
                modifier = Modifier.fillMaxSize().pointerInteropFilter { event ->
                    // Map must win gestures inside the scrollable vehicle page.
                    when (event.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN,
                        android.view.MotionEvent.ACTION_MOVE,
                        android.view.MotionEvent.ACTION_POINTER_DOWN ->
                            map.parent?.requestDisallowInterceptTouchEvent(true)
                        android.view.MotionEvent.ACTION_UP,
                        android.view.MotionEvent.ACTION_CANCEL ->
                            map.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    false
                },
                update = { view ->
                    if (markerKey != renderedLocationKey) {
                        renderedLocationKey = markerKey
                        view.map.clear()
                        vehiclePoint?.let { point ->
                            view.map.addMarker(
                                MarkerOptions()
                                    .position(point)
                                    .title("车辆位置")
                                    .icon(vehicleMarkerIcon)
                                    .anchor(0.5f, 0.5f)
                                    .zIndex(2f)
                            )
                        }
                        userPoint?.let { point ->
                            view.map.addMarker(
                                MarkerOptions()
                                    .position(point)
                                    .title("我的位置")
                                    .icon(userMarkerIcon)
                                    .anchor(0.5f, 0.5f)
                                    .zIndex(3f)
                            )
                        }
                        when {
                            !initialFitDone && vehiclePoint != null && userPoint != null -> {
                                val bounds = LatLngBounds.builder().include(vehiclePoint).include(userPoint).build()
                                view.map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 72))
                                initialFitDone = true
                            }
                            !initialFitDone && vehiclePoint != null -> {
                                view.map.moveCamera(CameraUpdateFactory.newLatLngZoom(vehiclePoint, 16f))
                                initialFitDone = true
                            }
                            vehiclePoint != null && vehicleKey != lastVehicleKey -> {
                                view.map.animateCamera(CameraUpdateFactory.newLatLngZoom(vehiclePoint, 16f))
                            }
                        }
                        lastVehicleKey = vehicleKey
                    }
                    view.map.mapType = if (darkMode) 3 else 1
                }
            )
        } ?: Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = HtmlReplicaColors.Primary,
                strokeWidth = 2.dp,
            )
        }

        if (vehiclePoint == null && userPoint == null) {
            Text(
                text = if (refreshing) "正在查询车辆位置…" else "暂无车辆位置",
                color = if (darkMode) Color.White else Color(0xFF374151),
                modifier = Modifier.align(Alignment.Center),
                fontSize = 13.sp
            )
        }
        IconButton(
            onClick = { expanded = !expanded },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (darkMode) Color(0xCC1A1C20) else Color(0xCCFFFFFF))
        ) {
            Icon(
                imageVector = if (expanded) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                contentDescription = if (expanded) "退出全屏" else "全屏查看",
                tint = if (darkMode) Color.White else Color.Black,
                modifier = Modifier.size(24.dp)
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, start = 3.dp, end = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "最后更新：${lastUpdatedAt?.let(::formatTboxUpdateTime) ?: "暂无"}",
            color = if (darkMode) Color(0xFF9CA3AF) else Color(0xFF6B7280),
            fontSize = 11.sp,
            modifier = Modifier.weight(1f),
        )
        MapActionButton(
            icon = Icons.Default.Refresh,
            contentDescription = "查询位置",
            enabled = !refreshing,
            onClick = onRefreshLocation,
        )
        Spacer(modifier = Modifier.width(8.dp))
        MapActionButton(
            icon = Icons.Default.TwoWheeler,
            contentDescription = "定位车辆",
            enabled = vehiclePoint != null,
            onClick = {
                vehiclePoint?.let {
                    mapView?.map?.animateCamera(CameraUpdateFactory.newLatLngZoom(it, 16f))
                }
            },
        )
        Spacer(modifier = Modifier.width(8.dp))
        MapActionButton(
            icon = Icons.Default.MyLocation,
            contentDescription = "定位我的位置",
            enabled = userPoint != null,
            onClick = {
                userPoint?.let {
                    mapView?.map?.animateCamera(CameraUpdateFactory.newLatLngZoom(it, 16f))
                }
            },
        )
    }
    }
}

@Composable
private fun MapActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) Color(0xE6FFFFFF) else Color(0x66FFFFFF)),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) Color(0xFF0066FF) else Color(0x660066FF),
            modifier = Modifier.size(22.dp),
        )
    }
}

/**
 * AMap-style flat vehicle marker: white ring + blue disc + white car glyph.
 * Drawn into a bitmap so it stays crisp at every map zoom and looks close to
 * the official AMap app marker instead of the default teardrop pin.
 */
private fun buildAmapVehicleMarker(context: android.content.Context): BitmapDescriptor {
    val density = context.resources.displayMetrics.density
    val size = (52f * density).roundToInt().coerceAtLeast(104)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = size / 2f
    val outerRadius = size * 0.40f
    val innerRadius = outerRadius - 3.5f * density

    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.TRANSPARENT
        setShadowLayer(5f * density, 0f, 2f * density, 0x66000000)
    }
    canvas.drawCircle(center, center, outerRadius, shadowPaint)

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
    }
    canvas.drawCircle(center, center, outerRadius, ringPaint)

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#1677FF")
    }
    canvas.drawCircle(center, center, innerRadius, fillPaint)

    val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x22FFFFFF
    }
    canvas.drawCircle(
        center - innerRadius * 0.22f,
        center - innerRadius * 0.28f,
        innerRadius * 0.72f,
        highlightPaint,
    )

    ContextCompat.getDrawable(context, R.drawable.ic_amap_vehicle_marker)?.let { glyph ->
        val glyphSize = (size * 0.47f).roundToInt()
        val left = ((size - glyphSize) / 2f).roundToInt()
        val top = ((size - glyphSize) / 2f).roundToInt()
        glyph.setBounds(left, top, left + glyphSize, top + glyphSize)
        glyph.setTint(android.graphics.Color.WHITE)
        glyph.draw(canvas)
    }
    return BitmapDescriptorFactory.fromBitmap(bitmap)
}

/**
 * AMap-style “my location” dot: soft shadow, white ring, blue center.
 */
private fun buildAmapUserMarker(context: android.content.Context): BitmapDescriptor {
    val density = context.resources.displayMetrics.density
    val size = (30f * density).roundToInt().coerceAtLeast(60)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = size / 2f
    val outerRadius = size * 0.40f
    val innerRadius = outerRadius - 3f * density

    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.TRANSPARENT
        setShadowLayer(4f * density, 0f, 1.5f * density, 0x55000000)
    }
    canvas.drawCircle(center, center, outerRadius, shadowPaint)

    canvas.drawCircle(
        center,
        center,
        outerRadius,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE },
    )
    val bluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#1677FF")
    }
    canvas.drawCircle(center, center, innerRadius, bluePaint)
    // Slight top-left highlight, matching AMap's flat blue location dot.
    canvas.drawCircle(
        center - innerRadius * 0.20f,
        center - innerRadius * 0.24f,
        innerRadius * 0.48f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x24FFFFFF },
    )
    return BitmapDescriptorFactory.fromBitmap(bitmap)
}

private fun formatTboxUpdateTime(millis: Long): String {
    return java.text.SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(java.util.Date(millis))
}

/** All arguments needed by a vendor-owned vehicle page. */
