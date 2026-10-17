/**
 * 车锁/TBOX 地图卡片。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import android.graphics.BitmapFactory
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
import com.gtapp.gtmap.SearchResultItem
import com.gtapp.gtmap.AmapBrandingController
import com.gtapp.gtmap.garage.ui.nightSurfaceBorder
import com.gtapp.gtmap.garage.ui.nightSurfaceShadow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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
    refreshing: Boolean,
    onRefresh: () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (expanded) BackHandler { expanded = false }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // Do not construct AMap synchronously during the first composition: entering a
    // vehicle container would otherwise block the main thread and look "stuck".
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var renderedLocationKey by remember { mutableStateOf<String?>(null) }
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
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (expanded) 520.dp else 190.dp)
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
                    val key = if (latitude != null && longitude != null) {
                        "%.6f,%.6f".format(Locale.US, latitude, longitude)
                    } else {
                        null
                    }
                    if (key != renderedLocationKey) {
                        renderedLocationKey = key
                        view.map.clear()
                        view.map.uiSettings.isZoomControlsEnabled = false
                        if (latitude != null && longitude != null) {
                            val gcj = wgs84ToGcj02(latitude, longitude)
                            val point = LatLng(gcj.first, gcj.second)
                            view.map.addMarker(MarkerOptions().position(point).title("TBOX 车辆位置"))
                            view.map.moveCamera(CameraUpdateFactory.newLatLngZoom(point, 16f))
                        }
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
        if (latitude == null || longitude == null) {
            Text(
                text = if (refreshing) "正在查询车辆位置…" else "暂无车辆位置",
                color = if (darkMode) Color.White else Color(0xFF374151),
                modifier = Modifier.align(Alignment.Center),
                fontSize = 13.sp
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(24.dp)
                .pointerInput(refreshing) {
                    var distance = 0f
                    detectVerticalDragGestures(
                        onVerticalDrag = { _, amount ->
                            if (amount > 0f) distance += amount
                        },
                        onDragEnd = {
                            if (distance > 54f && !refreshing) onRefresh()
                            distance = 0f
                        },
                        onDragCancel = { distance = 0f }
                    )
                }
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .size(width = 42.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.Black.copy(alpha = 0.48f))
            )
        }
        if (!expanded) {
            Button(
                onClick = onRefresh,
                enabled = !refreshing,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                shape = RoundedCornerShape(18.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (refreshing) "查询中…" else "查询位置", fontSize = 12.sp)
            }
        }
        IconButton(
            onClick = { expanded = !expanded },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .size(46.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White)
        ) {
            Icon(
                imageVector = if (expanded) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                contentDescription = null,
                tint = Color.Black,
                modifier = Modifier.size(27.dp)
            )
        }
    }
}

/** All arguments needed by a vendor-owned vehicle page. */
