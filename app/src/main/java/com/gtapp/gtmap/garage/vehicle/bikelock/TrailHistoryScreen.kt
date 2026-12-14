package com.gtapp.gtmap.garage.vehicle.bikelock

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.LatLngBounds
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.PolylineOptions
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors
import com.gtapp.gtmap.device.tbox.connection.internal.TrailApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val trailTimeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

@Composable
internal fun TrailHistoryScreen(
    deviceId: String,
    darkMode: Boolean,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var trails by remember { mutableStateOf<List<TrailApi.TrailSummary>>(emptyList()) }
    var selected by remember { mutableStateOf<TrailApi.TrailDetail?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        val view = MapView(context).apply { onCreate(null) }
        mapView = view
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.onDestroy()
            mapView = null
        }
    }

    LaunchedEffect(deviceId) {
        loading = true
        error = null
        runCatching { withContext(Dispatchers.IO) { TrailApi.list(context, deviceId) } }
            .onSuccess { trails = it }
            .onFailure { error = it.message ?: "轨迹加载失败" }
        loading = false
    }

    LaunchedEffect(selected, mapView) {
        val map = mapView?.map ?: return@LaunchedEffect
        val points = selected?.points ?: return@LaunchedEffect
        map.clear()
        if (points.isEmpty()) return@LaunchedEffect
        val builder = LatLngBounds.Builder()
        val line = PolylineOptions()
        points.forEach { point ->
            val latLng = LatLng(point.lat, point.lon)
            line.add(latLng)
            builder.include(latLng)
        }
        line.width(14f).color(0xFF2F6BFF.toInt())
        map.addPolyline(line)
        map.addMarker(
            MarkerOptions()
                .position(LatLng(points.first().lat, points.first().lon))
                .title("起点")
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)),
        )
        map.addMarker(
            MarkerOptions()
                .position(LatLng(points.last().lat, points.last().lon))
                .title("终点")
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)),
        )
        map.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 100))
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight),
            color = if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                    Text("历史轨迹（14 天）", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${trails.size} 段",
                        fontSize = 12.sp,
                        color = if (darkMode) Color(0xFFB8C0CC) else Color(0xFF7A8494),
                    )
                }

                if (selected != null) {
                    AndroidView(
                        factory = { mapView ?: MapView(context) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                            .padding(horizontal = 12.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                }

                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(error ?: "加载失败", color = Color(0xFFE05252))
                    }
                    trails.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("最近 14 天暂无轨迹", color = Color(0xFF7A8494))
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(trails, key = { it.id }) { trail ->
                            val isSelected = selected?.summary?.id == trail.id
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        if (isSelected) {
                                            selected = null
                                        } else {
                                            scope.launch {
                                                runCatching { withContext(Dispatchers.IO) { TrailApi.detail(context, trail.id) } }
                                                    .onSuccess { selected = it }
                                                    .onFailure { error = it.message ?: "轨迹加载失败" }
                                            }
                                        }
                                    },
                                color = when {
                                    isSelected -> if (darkMode) Color(0xFF23314A) else Color(0xFFEAF1FF)
                                    darkMode -> HtmlReplicaColors.CardDark
                                    else -> Color.White
                                },
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(
                                        trailTimeFormat.format(Date(trail.startedAt)) +
                                            " → " + trailTimeFormat.format(Date(trail.endedAt)),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "里程 %.1f km · %d 个点".format(trail.distanceM / 1000.0, trail.pointCount),
                                        fontSize = 12.sp,
                                        color = if (darkMode) Color(0xFFB8C0CC) else Color(0xFF7A8494),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
