/**
 * 车锁/仪表导航页组合。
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
import androidx.compose.material3.TextButton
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

@Composable
internal fun BikeLockInstrumentOnlyPage(args: BikeLockBrandPageArgs) {
    // 仪表是车辆模块的一种。即使当前车辆没有蓝牙锁或 TBOX，
    // 也必须保留车辆设置入口；设置页会再按实际已绑定模块显示项目。
    BikeLockPageFrame(args, "车辆") { }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InstrumentNavigationCard(args: BikeLockBrandPageArgs) {
    val shape = RoundedCornerShape(18.dp)
    val titleColor = if (args.darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    val cardBg = if (args.darkMode) HtmlReplicaColors.CardDark else Color.White

    // 判断是否展示覆盖搜索层（处于搜索中、存在搜索结果、无结果提示或搜索报错）
    val isSearchingOrHasResults = args.instrumentSearching ||
            args.instrumentSearchResults.isNotEmpty() ||
            (args.instrumentSearchPerformed && args.instrumentSearchResults.isEmpty()) ||
            args.instrumentSearchError != null
    val instrumentOnly = args.hasInstrumentModule &&
        !args.hasBikeLockModule &&
        !args.hasTboxModule
    val mapCardHeight = if (instrumentOnly) 400.dp else if (args.hasTboxModule) 300.dp else 200.dp

    Column(
        modifier = bikeLockCardModifier(args.darkMode, padding = PaddingValues(12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (args.instrumentNavigationPlanned) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = args.onRequestInstrumentNavigation,
                    enabled = args.selectedInstrumentDestination != null && args.instrumentConnected,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HtmlReplicaColors.Primary,
                        disabledContainerColor = if (args.darkMode) HtmlReplicaColors.PanelDark else Color(0xFFE5E7EB),
                        disabledContentColor = if (args.darkMode) Color(0xFF6B7280) else Color(0xFF9CA3AF)
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp)
                ) {
                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(17.dp))
                    Text("继续", modifier = Modifier.padding(start = 5.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Button(
                    onClick = args.onCancelInstrumentNavigation,
                    modifier = Modifier.height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (args.darkMode) Color(0xFF3F1212) else Color(0xFFFEF2F2),
                        contentColor = Color(0xFFDC2626)
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp)
                ) {
                    Text("取消", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        } else {
            // 顶部操作行：搜索框与导航按钮并排放置。
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = args.onRequestInstrumentNavigation,
                    enabled = args.selectedInstrumentDestination != null && args.instrumentConnected,
                    modifier = Modifier.height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HtmlReplicaColors.Primary,
                        disabledContainerColor = if (args.darkMode) HtmlReplicaColors.PanelDark else Color(0xFFE5E7EB),
                        disabledContentColor = if (args.darkMode) Color(0xFF6B7280) else Color(0xFF9CA3AF)
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp)
                ) {
                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("确认", modifier = Modifier.padding(start = 4.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                InstrumentSearchField(
                    darkMode = args.darkMode,
                    value = args.instrumentSearchKeyword,
                    onValueChange = args.onInstrumentSearchKeywordChange,
                    subtitleColor = subtitleColor,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (args.hasTboxModule) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("4G/GPS 车辆定位", color = titleColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.weight(1f))
                TextButton(
                    onClick = args.onRefreshTboxLocation,
                    enabled = !args.tboxLocationRefreshing,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                    Text(
                        text = if (args.tboxLocationRefreshing) "查询中…" else "查询位置",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 3.dp),
                    )
                }
            }
        }

        // 主展示区域：底层为地图，搜索后搜索列表覆盖地图直到卡片底部
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(mapCardHeight)
                .clip(shape)
        ) {
            // 双模块容器：仪表卡片内嵌 4G/GPS 位置能力；纯仪表仍用仪表导航地图。
            if (args.hasTboxModule && args.hasInstrumentModule) {
                TboxLocationMap(
                    darkMode = args.darkMode,
                    latitude = args.tboxLatitude,
                    longitude = args.tboxLongitude,
                    userLocation = args.currentLocation,
                    lastUpdatedAt = args.tboxLocationUpdatedAt,
                    refreshing = args.tboxLocationRefreshing,
                )
            } else {
                InstrumentNavigationMap(
                    location = args.currentLocation,
                    hasLocationPermission = args.hasLocationPermission,
                    darkMode = args.darkMode,
                )
            }

            // 搜索激活时覆盖地图
            if (isSearchingOrHasResults) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(cardBg)
                ) {
                    when {
                        args.instrumentSearching -> {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.Center).size(28.dp),
                                color = HtmlReplicaColors.Primary,
                                strokeWidth = 3.dp
                            )
                        }
                        args.instrumentSearchError != null -> {
                            Text(
                                text = args.instrumentSearchError,
                                color = Color(0xFFDC2626),
                                fontSize = 12.sp,
                                modifier = Modifier.align(Alignment.Center).padding(16.dp)
                            )
                        }
                        args.instrumentSearchPerformed && args.instrumentSearchResults.isEmpty() -> {
                            Text(
                                text = "没有找到结果",
                                color = subtitleColor,
                                fontSize = 13.sp,
                                modifier = Modifier.align(Alignment.Center).padding(16.dp)
                            )
                        }
                        args.instrumentSearchResults.isNotEmpty() -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                items(
                                    items = args.instrumentSearchResults,
                                    key = { it.address.ifBlank { "${it.name}:${it.lat}:${it.lng}" } },
                                ) { item ->
                                    val isSelected = item == args.selectedInstrumentDestination
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (isSelected) {
                                                    if (args.darkMode) Color(0xFF1E293B) else Color(0xFFEFF6FF)
                                                } else Color.Transparent
                                            )
                                            .clickable { args.onSelectInstrumentResult(item) }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                item.name,
                                                color = if (isSelected) HtmlReplicaColors.Primary else titleColor,
                                                fontSize = 13.sp,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                item.address,
                                                color = subtitleColor,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (isSelected) {
                                            Icon(
                                                Icons.Default.Navigation,
                                                contentDescription = null,
                                                tint = HtmlReplicaColors.Primary,
                                                modifier = Modifier.size(18.dp)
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
    }
}

@Composable
private fun InstrumentSearchField(
    darkMode: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
    subtitleColor: Color,
    modifier: Modifier = Modifier
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(
            color = if (darkMode) Color.White else Color(0xFF111827),
            fontSize = 14.sp
        ),
        modifier = modifier,
        decorationBox = { input ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (darkMode) HtmlReplicaColors.PanelDark else Color(0xFFF7F8FA))
                    .nightSurfaceBorder(darkMode, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    tint = subtitleColor,
                    modifier = Modifier.size(19.dp)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                ) {
                    if (value.isBlank()) {
                        Text(
                            "搜索地点、道路或地标",
                            color = subtitleColor,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    input()
                }
                if (value.isNotEmpty()) {
                    IconButton(
                        onClick = { onValueChange("") },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "清空",
                            tint = subtitleColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun InstrumentNavigationMap(
    location: Location?,
    hasLocationPermission: Boolean,
    darkMode: Boolean,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // Defer AMap creation until after the first frame; entering a vehicle container
    // must not block the main thread on map initialization.
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var configured by remember { mutableStateOf(false) }
    var centeredLocationKey by remember { mutableStateOf<String?>(null) }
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
            runCatching { view.onPause() }
            runCatching { view.onDestroy() }
        }
    }
    mapView?.let { map ->
        AndroidView(
            factory = { map },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                view.map.apply {
                    if (!configured) {
                        AmapBrandingController.hideAuthorizedLogo(uiSettings, view, "vehicle_instrument_navigation_card")
                        uiSettings.isZoomControlsEnabled = false
                        uiSettings.isScrollGesturesEnabled = false
                        uiSettings.isZoomGesturesEnabled = false
                        uiSettings.isRotateGesturesEnabled = false
                        uiSettings.isTiltGesturesEnabled = false
                        mapType = if (darkMode) 3 else AMap.MAP_TYPE_NORMAL
                        myLocationStyle = MyLocationStyle().apply {
                            myLocationType(MyLocationStyle.LOCATION_TYPE_LOCATION_ROTATE_NO_CENTER)
                        }
                        runCatching {
                            isMyLocationEnabled = hasLocationPermission
                            setOnMyLocationChangeListener { freshLocation ->
                                val key = "%.6f,%.6f".format(Locale.US, freshLocation.latitude, freshLocation.longitude)
                                if (key != centeredLocationKey) {
                                    moveCamera(
                                        CameraUpdateFactory.newLatLngZoom(
                                            LatLng(freshLocation.latitude, freshLocation.longitude),
                                            16.5f
                                        )
                                    )
                                    centeredLocationKey = key
                                }
                            }
                        }
                        configured = true
                    }
                    mapType = if (darkMode) 3 else AMap.MAP_TYPE_NORMAL
                    if (hasLocationPermission) {
                        runCatching { isMyLocationEnabled = true }
                    }
                    location?.let {
                        val key = "%.6f,%.6f".format(Locale.US, it.latitude, it.longitude)
                        if (key != centeredLocationKey) {
                            moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.latitude, it.longitude), 16.5f))
                            centeredLocationKey = key
                        }
                    }
                }
            }
        )
    } ?: Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            modifier = Modifier.size(22.dp),
            color = HtmlReplicaColors.Primary,
            strokeWidth = 2.dp,
        )
    }
}

