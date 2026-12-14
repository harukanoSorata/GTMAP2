package com.gtapp.gtmap.garage.vehicle.bikelock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.CircleOptions
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.MarkerOptions
import com.gtapp.gtmap.device.tbox.connection.internal.GeofenceApi
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val alertTimeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

@Composable
internal fun GeofenceScreen(
    deviceId: String,
    centerLat: Double?,
    centerLon: Double?,
    darkMode: Boolean,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var fences by remember { mutableStateOf<List<GeofenceApi.Fence>>(emptyList()) }
    var alerts by remember { mutableStateOf<List<GeofenceApi.Alert>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("我的围栏") }
    var radiusText by remember { mutableStateOf("500") }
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

    fun reload() {
        scope.launch {
            loading = true
            error = null
            runCatching {
                withContext(Dispatchers.IO) {
                    Pair(GeofenceApi.list(context, deviceId), GeofenceApi.alerts(context, deviceId))
                }
            }.onSuccess { (loadedFences, loadedAlerts) ->
                fences = loadedFences
                alerts = loadedAlerts
            }.onFailure { error = it.message ?: "围栏加载失败" }
            loading = false
        }
    }

    LaunchedEffect(deviceId) { reload() }

    LaunchedEffect(fences, mapView) {
        val map = mapView?.map ?: return@LaunchedEffect
        map.clear()
        for (fence in fences) {
            val center = LatLng(fence.centerLat, fence.centerLon)
            map.addCircle(
                CircleOptions()
                    .center(center)
                    .radius(fence.radiusM.toDouble())
                    .strokeWidth(4f)
                    .strokeColor(if (fence.enabled) 0xFF2F6BFF.toInt() else 0xFF9AA3AF.toInt())
                    .fillColor(0x222F6BFF)
            )
            map.addMarker(MarkerOptions().position(center).title(fence.name))
        }
        if (centerLat != null && centerLon != null) {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(centerLat, centerLon), 14f))
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight,
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                    Text("电子围栏", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text("${fences.size} 个", fontSize = 12.sp, color = Color(0xFF7A8494))
                }

                AndroidView(
                    factory = { mapView ?: MapView(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(16.dp)),
                )

                if (loading) {
                    Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("围栏名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = radiusText,
                                onValueChange = { radiusText = it.filter { ch -> ch.isDigit() }.take(6) },
                                label = { Text("半径（米）") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Button(
                                enabled = centerLat != null && centerLon != null,
                                onClick = {
                                    val radius = radiusText.toIntOrNull() ?: 500
                                    val lat = centerLat ?: return@Button
                                    val lon = centerLon ?: return@Button
                                    scope.launch {
                                        runCatching {
                                            withContext(Dispatchers.IO) {
                                                GeofenceApi.create(
                                                    context, deviceId, name.ifBlank { "我的围栏" },
                                                    lat, lon, radius.coerceIn(50, 50000),
                                                )
                                            }
                                        }.onSuccess { reload() }
                                            .onFailure { error = it.message }
                                    }
                                },
                            ) { Text("以车辆位置创建") }
                        }
                        if (centerLat == null || centerLon == null) {
                            Text("车辆暂无有效定位，无法创建围栏", color = Color(0xFFE05252), fontSize = 12.sp)
                        }
                        error?.let { Text(it, color = Color(0xFFE05252), fontSize = 12.sp) }
                    }
                }

                Text(
                    "报警记录",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    fontWeight = FontWeight.Bold,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(fences, key = { it.id }) { fence ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (darkMode) HtmlReplicaColors.CardDark else Color.White,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(fence.name, fontWeight = FontWeight.Bold)
                                    Text(
                                        "半径 ${fence.radiusM}m · ${if (fence.enabled) "已启用" else "已停用"}",
                                        fontSize = 12.sp,
                                        color = Color(0xFF7A8494),
                                    )
                                }
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatching {
                                            withContext(Dispatchers.IO) { GeofenceApi.delete(context, deviceId, fence.id) }
                                        }.onSuccess { reload() }
                                            .onFailure { error = it.message }
                                    }
                                }) { Text("删除", color = Color(0xFFE05252)) }
                            }
                        }
                    }
                    items(alerts) { alert ->
                        Text(
                            "${alertTimeFormat.format(Date(alert.occurredAt))}  " +
                                if (alert.type == "exit") "离开围栏" else "进入围栏",
                            fontSize = 13.sp,
                            color = if (alert.type == "exit") Color(0xFFE05252) else Color(0xFF2F6BFF),
                        )
                    }
                }
            }
        }
    }
}
