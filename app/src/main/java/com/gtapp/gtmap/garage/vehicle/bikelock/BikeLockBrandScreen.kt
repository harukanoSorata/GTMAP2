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
import androidx.compose.ui.platform.LocalLifecycleOwner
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
import com.gtapp.gtmap.HtmlReplicaColors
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
import kotlin.math.roundToInt

private val BikeLockCardShape = RoundedCornerShape(18.dp)
private val BikeLockButtonShape = RoundedCornerShape(18.dp)
private val BikeLockChoiceShape = RoundedCornerShape(18.dp)

private fun bikeLockCardModifier(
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
private fun TboxLocationMap(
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
    val mapView = remember { MapView(context).apply { onCreate(null) } }
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (expanded) 520.dp else 190.dp)
            .clip(RoundedCornerShape(18.dp))
    ) {
        AndroidView(
            factory = {
                mapView.apply {
                    setOnTouchListener { view, event ->
                        when (event.actionMasked) {
                            android.view.MotionEvent.ACTION_DOWN,
                            android.view.MotionEvent.ACTION_MOVE,
                            android.view.MotionEvent.ACTION_POINTER_DOWN ->
                                view.parent?.requestDisallowInterceptTouchEvent(true)
                            android.view.MotionEvent.ACTION_UP,
                            android.view.MotionEvent.ACTION_CANCEL ->
                                view.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        false
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                view.map.clear()
                view.map.uiSettings.isZoomControlsEnabled = false
                if (latitude != null && longitude != null) {
                    val gcj = wgs84ToGcj02(latitude, longitude)
                    val point = LatLng(gcj.first, gcj.second)
                    view.map.addMarker(MarkerOptions().position(point).title("TBOX 车辆位置"))
                    view.map.moveCamera(CameraUpdateFactory.newLatLngZoom(point, 16f))
                }
                view.map.mapType = if (darkMode) 3 else 1
            }
        )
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
internal data class BikeLockBrandPageArgs(
    val darkMode: Boolean,
    val vehicleName: String,
    val isTbox: Boolean = false,
    val vehicleModelCode: String?,
    val vehicleBrand: String?,
    val vehicleVersion: Int?,
    val hostsUpVersion: Int?,
    val identityRefreshing: Boolean,
    val poweredOn: Boolean?,
    val doorsLocked: Boolean?,
    val tailgateOpen: Boolean?,
    val vehicleStateRefreshing: Boolean,
    val communicationLogs: List<String>,
    val showCommunicationLogs: Boolean,
    val tailgateCooldownRemaining: Int,
    val imageAsset: String?,
    val connectionStatus: String? = null,
    /** Presence and live transport state are kept separate from BCM state. */
    val hasBikeLockModule: Boolean = false,
    val bluetoothConnected: Boolean = false,
    val bluetoothConnecting: Boolean = false,
    val tboxOnline: Boolean = false,
    val hasInstrumentModule: Boolean = false,
    val instrumentConnected: Boolean = false,
    val instrumentConnecting: Boolean = false,
    val currentLocation: Location? = null,
    val hasLocationPermission: Boolean = false,
    val onRefreshIdentity: () -> Unit,
    val tboxLatitude: Double? = null,
    val tboxLongitude: Double? = null,
    val tboxLocationRefreshing: Boolean = false,
    val onRefreshTboxLocation: () -> Unit = {},
    val hasTboxModule: Boolean = false,
    val tboxSerial: String? = null,
    val tboxHostProductCode: String? = null,
    val tboxHostModelCode: String? = null,
    val tboxHostVersion: String? = null,
    val onBindTbox: () -> Unit = {},
    val onUnbindTbox: () -> Unit = {},
    val onQueryTboxIdentity: () -> Unit = {},
    val onQueryTboxStatus: () -> Unit = {},
    val onQueryTboxSettings: () -> Unit = {},
    val onQueryTboxFirmware: () -> Unit = {},
    val onQueryTpms: () -> Unit = {},
    val instrumentDeviceId: String? = null,
    val onBindInstrument: () -> Unit = {},
    /** Starts Bluetooth lock discovery and attaches the selected lock to this vehicle. */
    val onBindBikeLock: () -> Unit = {},
    /** Scans a code and attaches the detected module to this existing vehicle. */
    val onBindVehicleModule: () -> Unit = {},
    val instrumentSearchKeyword: String = "",
    val instrumentSearchResults: List<SearchResultItem> = emptyList(),
    val instrumentSearching: Boolean = false,
    val instrumentSearchError: String? = null,
    val instrumentSearchPerformed: Boolean = false,
    val selectedInstrumentDestination: SearchResultItem? = null,
    val instrumentNavigationPlanned: Boolean = false,
    val onInstrumentSearchKeywordChange: (String) -> Unit = {},
    val onSelectInstrumentResult: (SearchResultItem) -> Unit = {},
    val onRequestInstrumentNavigation: () -> Unit = {},
    val onCancelInstrumentNavigation: () -> Unit = {},
    val onUnbindInstrument: () -> Unit = {},
    val hasVehicleControlModule: Boolean = true,
    val onSendCommand: (command: Int, value: Int) -> Unit,
    val onSendSetting: (settingId: String, command: Int, value: Int) -> Unit,
    val onOpenSettings: () -> Unit,
    val onBack: () -> Unit = {},
    val hideBottomNavigation: Boolean = false
)

internal data class BikeLockCommandSpec(val command: Int, val value: Int)

/**
 * Dispatches to a real vendor page. There is deliberately no template-driven control fallback
 * here: an unknown identity gets an explicit unsupported page instead of guessed commands.
 */
@Composable
internal fun BikeLockBrandScreen(args: BikeLockBrandPageArgs) {
    if (!args.hasVehicleControlModule) {
        BikeLockInstrumentOnlyPage(args)
        return
    }
    when (args.vehicleBrand?.trim()?.uppercase()) {
        "DW" -> DwBikeLockPage(args)
        "TN" -> TnBikeLockPage(args)
        "ZD" -> ZdBikeLockPage(args)
        "KY" -> KyBikeLockPage(args)
        "GT" -> GtBikeLockPage(args)
        "QT" -> QtBikeLockPage(args)
        "WS" -> WsBikeLockPage(args)
        "TY" -> TyBikeLockPage(args)
        "CF" -> CfBikeLockPage(args)
        "BN" -> BnBikeLockPage(args)
        else -> BikeLockUnsupportedPage(args)
    }
}

@Composable
private fun BikeLockInstrumentOnlyPage(args: BikeLockBrandPageArgs) {
    // 仪表是车辆模块的一种。即使当前车辆没有蓝牙锁或 TBOX，
    // 也必须保留车辆设置入口；设置页会再按实际已绑定模块显示项目。
    BikeLockPageFrame(args, "车辆") { }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InstrumentNavigationCard(args: BikeLockBrandPageArgs) {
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
    val mapCardHeight = if (instrumentOnly) 400.dp else 200.dp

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

        // 主展示区域：底层为地图，搜索后搜索列表覆盖地图直到卡片底部
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(mapCardHeight)
                .clip(shape)
        ) {
            // 底层常规地图
            InstrumentNavigationMap(
                location = args.currentLocation,
                hasLocationPermission = args.hasLocationPermission
            )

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
                                items(args.instrumentSearchResults) { item ->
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
    hasLocationPermission: Boolean
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember { MapView(context).apply { onCreate(null) } }
    var configured by remember { mutableStateOf(false) }
    var centeredLocationKey by remember { mutableStateOf<String?>(null) }
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }
    AndroidView(
        factory = { mapView },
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
                    mapType = AMap.MAP_TYPE_NORMAL
                    myLocationStyle = MyLocationStyle().apply {
                        myLocationType(MyLocationStyle.LOCATION_TYPE_LOCATION_ROTATE_NO_CENTER)
                    }
                    runCatching {
                        isMyLocationEnabled = hasLocationPermission
                        setOnMyLocationChangeListener { freshLocation ->
                            val key = "%.6f,%.6f".format(freshLocation.latitude, freshLocation.longitude)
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
                if (hasLocationPermission) {
                    runCatching { isMyLocationEnabled = true }
                }
                location?.let {
                    val key = "%.6f,%.6f".format(it.latitude, it.longitude)
                    if (key != centeredLocationKey) {
                        moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.latitude, it.longitude), 16.5f))
                        centeredLocationKey = key
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BikeLockPageFrame(
    args: BikeLockBrandPageArgs,
    pageTitle: String,
    settingsAvailable: Boolean = true,
    settingsContent: @Composable ColumnScope.() -> Unit = {},
    vehicleOverlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val background = if (args.darkMode) Color(0xFF111214) else Color(0xFFF2F4F7)
    val titleColor = if (args.darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    val context = LocalContext.current
    val brandLabel = args.vehicleBrand?.trim()?.uppercase().orEmpty()
    val imageId = remember(args.imageAsset, brandLabel) {
        val requested = args.imageAsset?.lowercase()
        sequenceOf(
            requested,
            when (brandLabel) {
                "DW" -> "dw01_1"
                "BN" -> "bncar"
                "GT" -> "gt17_1"
                "TN", "TY", "QT", "CF", "ZD" -> "tn"
                "KY" -> "ky"
                "WS" -> "ws"
                else -> null
            },
            "test_car"
        ).filterNotNull().map { name ->
            context.resources.getIdentifier(name, "drawable", context.packageName)
        }.firstOrNull { it != 0 } ?: 0
    }
    val vehicleBitmap = remember(brandLabel) {
        val assetPath = when (brandLabel) {
            "DW" -> "vehicle_models/DW01.png"
            else -> null
        } ?: return@remember null
        runCatching {
            context.assets.open(assetPath).use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }.getOrNull()
    }
    var settingsPageOpen by rememberSaveable { mutableStateOf(false) }
    var tboxManagementOpen by rememberSaveable { mutableStateOf(false) }
    var instrumentManagementOpen by rememberSaveable { mutableStateOf(false) }

    val dwEntrance = brandLabel == "DW"
    var playEntrance by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { playEntrance = true }
    val statusAlpha by animateFloatAsState(
        targetValue = if (playEntrance) 1f else 0f,
        animationSpec = tween(450, easing = FastOutSlowInEasing),
        label = "dwStatusAlpha"
    )
    val statusOffsetY by animateDpAsState(
        targetValue = if (playEntrance) 0.dp else (-14).dp,
        animationSpec = tween(450, easing = FastOutSlowInEasing),
        label = "dwStatusOffsetY"
    )
    val vehicleAlpha by animateFloatAsState(
        targetValue = if (playEntrance) 1f else 0f,
        animationSpec = tween(520, delayMillis = 90, easing = FastOutSlowInEasing),
        label = "dwVehicleAlpha"
    )
    val vehicleOffsetX by animateDpAsState(
        targetValue = if (playEntrance) 0.dp else 88.dp,
        animationSpec = tween(520, delayMillis = 90, easing = FastOutSlowInEasing),
        label = "dwVehicleOffsetX"
    )
    val controlAlpha by animateFloatAsState(
        targetValue = if (playEntrance) 1f else 0f,
        animationSpec = tween(480, delayMillis = 180, easing = FastOutSlowInEasing),
        label = "dwControlAlpha"
    )
    val controlOffsetY by animateDpAsState(
        targetValue = if (playEntrance) 0.dp else 22.dp,
        animationSpec = tween(480, delayMillis = 180, easing = FastOutSlowInEasing),
        label = "dwControlOffsetY"
    )

    val hasVehicleImage = args.hasVehicleControlModule && (vehicleBitmap != null || imageId != 0)

    @Composable
    fun VehicleImageBlock(
        modifier: Modifier = Modifier,
        imageOffset: androidx.compose.ui.unit.Dp = (-20).dp
    ) {
        Box(
            modifier = modifier
                .fillMaxWidth(if (vehicleBitmap != null) 0.6075f else 1f)
                .aspectRatio(if (vehicleBitmap != null) 2236f / 1920f else 16f / 7f)
                .offset(y = imageOffset)
                .zIndex(if (brandLabel == "DW") 0.2f else -1f)
        ) {
            if (vehicleBitmap != null) {
                Image(
                    bitmap = vehicleBitmap,
                    contentDescription = "${args.vehicleName} 车辆图片",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Image(
                    painter = painterResource(imageId),
                    contentDescription = "${args.vehicleName} 车辆图片",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            vehicleOverlay()
        }
    }

    @Composable
    fun VehicleControlBlock(modifier: Modifier = Modifier) {
        Column(
            modifier = bikeLockCardModifier(
                darkMode = args.darkMode,
                padding = if (brandLabel == "DW") {
                    PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp)
                } else {
                    PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                }
            ).then(modifier).zIndex(1f)
        ) {
            content()
        }
    }

    if (tboxManagementOpen && args.hasTboxModule) {
        ModalBottomSheet(
            onDismissRequest = { tboxManagementOpen = false },
            containerColor = if (args.darkMode) HtmlReplicaColors.CardDark else Color.White,
            contentColor = titleColor
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("管理 TBOX", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = args.tboxSerial?.let { "序列号：$it" } ?: "已绑定到当前车辆",
                    color = subtitleColor,
                    fontSize = 13.sp
                )
                listOfNotNull(
                    args.tboxHostProductCode?.takeIf { it.isNotBlank() }?.let { "产品代号：$it" },
                    args.tboxHostModelCode?.takeIf { it.isNotBlank() }?.let { "设备型号：$it" },
                    args.tboxHostVersion?.takeIf { it.isNotBlank() }?.let { "主机版本：$it" },
                ).takeIf { it.isNotEmpty() }?.let { lines ->
                    Text(
                        text = lines.joinToString("\n"),
                        color = subtitleColor,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
                TboxManagementButton("查询设备信息", args.onQueryTboxIdentity)
                TboxManagementButton("查询主机状态", args.onQueryTboxStatus)
                TboxManagementButton("查询主机设置", args.onQueryTboxSettings)
                TboxManagementButton("查询主机固件", args.onQueryTboxFirmware)
                TboxManagementButton("查询胎压数据", args.onQueryTpms)
                Button(
                    onClick = {
                        tboxManagementOpen = false
                        args.onUnbindTbox()
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = BikeLockChoiceShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White
                    )
                ) {
                    Text("解绑 TBOX", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (instrumentManagementOpen && args.hasInstrumentModule) {
        ModalBottomSheet(
            onDismissRequest = { instrumentManagementOpen = false },
            containerColor = if (args.darkMode) HtmlReplicaColors.CardDark else Color.White,
            contentColor = titleColor
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("管理投屏仪表", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = args.instrumentDeviceId?.let { "设备编号：$it" } ?: "已绑定到当前车辆",
                    color = subtitleColor,
                    fontSize = 13.sp
                )
                Button(
                    onClick = {
                        instrumentManagementOpen = false
                        args.onUnbindInstrument()
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = BikeLockChoiceShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White
                    )
                ) {
                    Text("解绑投屏仪表", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (settingsPageOpen) {
        BikeLockSettingsPage(
            args = args,
            brandLabel = brandLabel,
            settingsContent = settingsContent,
            hasInstrumentModule = args.hasInstrumentModule,
            hasTboxModule = args.hasTboxModule,
            onManageInstrument = { instrumentManagementOpen = true },
            onManageTbox = { tboxManagementOpen = true },
            onBack = { settingsPageOpen = false }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = if (args.hideBottomNavigation) 24.dp else 96.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = args.onBack, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回车库",
                    tint = titleColor,
                    modifier = Modifier.size(27.dp)
                )
            }
            Text(
                text = args.vehicleName,
                color = titleColor,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        BikeLockStatusStrip(
            args = args,
            titleColor = titleColor,
            subtitleColor = subtitleColor,
            modifier = if (dwEntrance) Modifier.alpha(statusAlpha).offset(y = statusOffsetY) else Modifier
        )

        // 仪表独占车辆没有车控卡片，导航卡片直接跟在状态栏后面。
        if (args.hasInstrumentModule && !args.hasVehicleControlModule) {
            InstrumentNavigationCard(args)
        }

        Spacer(modifier = Modifier.height(if (brandLabel == "DW") 0.dp else 8.dp))

        if (brandLabel == "DW" && hasVehicleImage) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                VehicleImageBlock(
                    modifier = Modifier
                        .align(Alignment.End)
                        .graphicsLayer {
                            alpha = if (dwEntrance) vehicleAlpha else 1f
                            translationX = if (dwEntrance) vehicleOffsetX.toPx() else 0f
                            translationY = (-20).dp.toPx()
                        },
                    imageOffset = 0.dp
                )
                VehicleControlBlock(
                    modifier = if (dwEntrance) {
                        Modifier.alpha(controlAlpha).offset(y = controlOffsetY)
                    } else Modifier
                )
            }
        } else {
            if (hasVehicleImage) {
                VehicleImageBlock(Modifier.align(Alignment.End))
            }
            if (args.hasVehicleControlModule) {
                VehicleControlBlock()
            }
        }

        // 混合绑定车辆的仪表卡片放在车辆图片和车控卡片之后。
        if (args.hasInstrumentModule && args.hasVehicleControlModule) {
            InstrumentNavigationCard(args)
        }

        if (settingsAvailable) {
            Button(
                onClick = { settingsPageOpen = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = BikeLockChoiceShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (args.darkMode) HtmlReplicaColors.PanelDark else Color.White,
                    contentColor = if (args.darkMode) Color(0xFFE5E7EB) else Color(0xFF1F2937)
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Settings, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("车辆设置", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = Color(0xFF9CA3AF), modifier = Modifier.size(18.dp))
                }
            }
        }

        if (args.hasVehicleControlModule && args.showCommunicationLogs) {
            Column(modifier = bikeLockCardModifier(args.darkMode, padding = PaddingValues(16.dp)).height(210.dp)) {
                Text(if (args.isTbox) "TBOX 通信日志" else "蓝牙通信日志", color = titleColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (args.communicationLogs.isEmpty()) {
                        Text(if (args.isTbox) "等待 TBOX 通信…" else "等待蓝牙通信…", color = subtitleColor, fontSize = 11.sp)
                    } else {
                        args.communicationLogs.asReversed().forEach { log ->
                            Text(log, color = subtitleColor, fontSize = 10.sp, lineHeight = 14.sp)
                        }
                    }
                }
            }
        }

        if (!args.hasInstrumentModule || !args.hasTboxModule) {
            val moduleBindingLabel = when {
                args.hasTboxModule && !args.hasInstrumentModule -> "扫码绑定仪表到当前车辆"
                args.hasInstrumentModule && !args.hasTboxModule -> "扫码绑定TBOX到当前车辆"
                else -> "扫码绑定TBOX或投屏仪表到当前车辆"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(BikeLockCardShape)
                    .background(if (args.darkMode) HtmlReplicaColors.CardDark else Color.White)
                    .nightSurfaceBorder(args.darkMode, BikeLockCardShape)
                    .clickable(onClick = args.onBindVehicleModule)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(22.dp))
                Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("绑定车辆设备", color = titleColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        moduleBindingLabel,
                        color = subtitleColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = subtitleColor, modifier = Modifier.size(20.dp))
            }
        }

        if (!args.hasBikeLockModule && (args.hasInstrumentModule || args.hasTboxModule)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(BikeLockCardShape)
                    .background(if (args.darkMode) HtmlReplicaColors.CardDark else Color.White)
                    .nightSurfaceBorder(args.darkMode, BikeLockCardShape)
                    .clickable(onClick = args.onBindBikeLock)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Bluetooth, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(22.dp))
                Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("绑定蓝牙车锁", color = titleColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "搜索并绑定蓝牙车锁到当前车辆",
                        color = subtitleColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = subtitleColor, modifier = Modifier.size(20.dp))
            }
        }

        if (args.hasTboxModule) {
            Column(
                modifier = bikeLockCardModifier(args.darkMode),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                BikeLockSectionTitle("车辆定位", args.darkMode)
                TboxLocationMap(
                    darkMode = args.darkMode,
                    latitude = args.tboxLatitude,
                    longitude = args.tboxLongitude,
                    refreshing = args.tboxLocationRefreshing,
                    onRefresh = args.onRefreshTboxLocation
                )
            }
        }
    }
}

@Composable
private fun BikeLockStatusStrip(
    args: BikeLockBrandPageArgs,
    titleColor: Color,
    subtitleColor: Color,
    modifier: Modifier = Modifier,
) {
    val items = buildList {
        if (args.hasBikeLockModule) {
            add(
                Triple(
                    Icons.Default.Bluetooth,
                    when {
                        args.bluetoothConnected -> "蓝牙在线"
                        args.bluetoothConnecting -> "蓝牙连接中"
                        else -> "蓝牙离线"
                    },
                    args.bluetoothConnected || args.bluetoothConnecting
                )
            )
        }
        if (args.hasVehicleControlModule) {
            add(Triple(Icons.Default.PowerSettingsNew, if (args.poweredOn == true) "车辆上电" else "车辆断电", args.poweredOn == true))
        }
        if (args.hasTboxModule) {
            add(Triple(Icons.Default.SignalCellularAlt, if (args.tboxOnline) "TBOX在线" else "TBOX离线", args.tboxOnline))
        }
        if (args.hasVehicleControlModule) {
            add(
                Triple(
                    if (args.doorsLocked == true) Icons.Default.Lock else Icons.Default.LockOpen,
                    if (args.doorsLocked == true) "车门闭锁" else "车门解锁",
                    args.doorsLocked == false
                )
            )
        }
        if (args.hasInstrumentModule) {
            add(
                Triple(
                    Icons.Default.Cast,
                    when {
                        args.instrumentConnected -> "仪表在线"
                        args.instrumentConnecting -> "仪表连接中"
                        else -> "仪表离线"
                    },
                    args.instrumentConnected || args.instrumentConnecting
                )
            )
        }
    }
    if (items.isEmpty()) return

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (icon, label, active) ->
            Row(
                modifier = Modifier,
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active) HtmlReplicaColors.Primary else subtitleColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = label,
                    color = if (active) titleColor else subtitleColor,
                    fontSize = 10.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(start = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun BikeLockSettingsPage(
    args: BikeLockBrandPageArgs,
    brandLabel: String,
    settingsContent: @Composable ColumnScope.() -> Unit,
    hasInstrumentModule: Boolean,
    hasTboxModule: Boolean,
    onManageInstrument: () -> Unit,
    onManageTbox: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val background = if (args.darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight
    val titleColor = if (args.darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回车控",
                    tint = titleColor,
                    modifier = Modifier.size(27.dp)
                )
            }
            Column(modifier = Modifier.padding(start = 4.dp)) {
                Text("车辆设置", color = titleColor, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "${args.vehicleName}${if (brandLabel.isNotBlank()) "（$brandLabel）" else ""}",
                    color = subtitleColor,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            settingsContent()
        }
        if (hasInstrumentModule) {
            BikeLockSettingsRow(Icons.Default.Cast, "投屏仪表管理", "管理当前车辆的仪表", args.darkMode, onManageInstrument)
            BikeLockSettingsRow(Icons.Default.Refresh, "投屏仪表重配", "重新配对并绑定当前车辆的仪表", args.darkMode, args.onBindInstrument)
        }
        if (hasTboxModule) {
            BikeLockSettingsRow(Icons.Default.SignalCellularAlt, "TBOX 管理", "管理当前车辆的定位模块", args.darkMode, onManageTbox)
            BikeLockSettingsRow(Icons.Default.Refresh, "TBOX 重配", "重新配对并绑定当前车辆的 TBOX", args.darkMode, args.onBindTbox)
        }
    }
}

@Composable
private fun BikeLockSettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    darkMode: Boolean,
    onClick: () -> Unit
) {
    val titleColor = if (darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (darkMode) Color.White else Color(0xFF111827), modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)) {
            Text(title, color = titleColor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = subtitleColor, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
        }
        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = subtitleColor, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun TboxManagementButton(
    label: String,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(46.dp),
        shape = BikeLockChoiceShape,
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BikeLockToggleSection(
    args: BikeLockBrandPageArgs,
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val titleColor = if (args.darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (args.darkMode) Color.White else Color(0xFF111827), modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)) {
            Text(title, color = titleColor, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = subtitleColor, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = HtmlReplicaColors.Primary)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BikeLockSettingsSlider(
    args: BikeLockBrandPageArgs,
    icon: ImageVector,
    title: String,
    subtitle: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    val titleColor = if (args.darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    val safeSelected = selected.coerceIn(0, options.lastIndex)
    val interactionSource = remember { MutableInteractionSource() }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(icon, contentDescription = null, tint = if (args.darkMode) Color.White else Color(0xFF111827), modifier = Modifier.size(22.dp))
            Column(modifier = Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)) {
                Text(title, color = titleColor, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = subtitleColor, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (args.darkMode) Color(0xFF0B214A) else Color(0xFFEFF6FF))
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Text(options[safeSelected], color = HtmlReplicaColors.Primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(modifier = Modifier.padding(start = 36.dp, end = 4.dp, bottom = 10.dp)) {
            Slider(
                value = safeSelected.toFloat(),
                onValueChange = { onSelect(it.roundToInt().coerceIn(0, options.lastIndex)) },
                valueRange = 0f..options.lastIndex.toFloat(),
                steps = (options.size - 2).coerceAtLeast(0),
                interactionSource = interactionSource,
                colors = SliderDefaults.colors(
                    thumbColor = HtmlReplicaColors.Primary,
                    activeTrackColor = HtmlReplicaColors.Primary,
                    inactiveTrackColor = if (args.darkMode) HtmlReplicaColors.BorderDark else Color(0xFFD1D5DB)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
                thumb = {
                    SliderDefaults.Thumb(
                        interactionSource = interactionSource,
                        colors = SliderDefaults.colors(thumbColor = HtmlReplicaColors.Primary),
                        thumbSize = DpSize(16.dp, 16.dp)
                    )
                },
                track = { sliderState ->
                    Box(modifier = Modifier.graphicsLayer { scaleY = 0.28f }) {
                        SliderDefaults.Track(
                            sliderState = sliderState,
                            colors = SliderDefaults.colors(
                                activeTrackColor = HtmlReplicaColors.Primary,
                                inactiveTrackColor = if (args.darkMode) HtmlReplicaColors.BorderDark else Color(0xFFD1D5DB)
                            )
                        )
                    }
                }
            )
            Row(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
                options.forEachIndexed { index, option ->
                    Text(
                        option,
                        color = if (index == safeSelected) HtmlReplicaColors.Primary else subtitleColor,
                        fontSize = 11.sp,
                        fontWeight = if (index == safeSelected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
internal fun BikeLockSectionTitle(text: String, darkMode: Boolean) {
    Text(
        text = text,
        color = if (darkMode) Color.White else Color(0xFF111827),
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
internal fun BikeLockReconfigurationRow(
    args: BikeLockBrandPageArgs,
    label: String,
    command: Int,
    value: Int,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val titleColor = if (args.darkMode) Color.White else Color(0xFF111827)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable { args.onSendCommand(command, value) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (args.darkMode) Color.White else Color(0xFF111827), modifier = Modifier.size(22.dp))
        Text(
            text = label,
            color = titleColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)
        )
        Icon(
            Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
internal fun BikeLockActionButton(
    args: BikeLockBrandPageArgs,
    label: String,
    command: Int,
    value: Int,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    prominent: Boolean = false
) {
    val darkMode = args.darkMode
    val tailgateCoolingDown = command == 0x22 && args.tailgateCooldownRemaining > 0
    val shownLabel = if (tailgateCoolingDown) {
        "尾门已开启请注意（${args.tailgateCooldownRemaining}）"
    } else label
    Button(
        onClick = { args.onSendCommand(command, value) },
        enabled = !tailgateCoolingDown,
        modifier = modifier
            .heightIn(min = 58.dp)
            .nightSurfaceBorder(darkMode, BikeLockButtonShape),
        shape = BikeLockButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (darkMode) HtmlReplicaColors.PanelDark else Color.White,
            contentColor = if (darkMode) Color.White else Color(0xFF111827)
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp), tint = HtmlReplicaColors.Primary)
            Spacer(modifier = Modifier.width(10.dp))
            Text(shownLabel, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun BikeLockPowerStateButton(
    args: BikeLockBrandPageArgs,
    powerOn: BikeLockCommandSpec = BikeLockCommandSpec(0x24, 1),
    powerOff: BikeLockCommandSpec = BikeLockCommandSpec(0x23, 1),
    modifier: Modifier = Modifier
) {
    val state = args.poweredOn
    val accent = when (state) {
        true -> Color(0xFF16A34A)
        false -> Color(0xFFDC2626)
        null -> HtmlReplicaColors.Primary
    }
    val label = when (state) {
        true -> "当前车辆已上电"
        false -> "当前车辆已下电"
        null -> if (args.vehicleStateRefreshing) "正在查询上下电状态" else "上下电状态未知"
    }
    BikeLockStateButton(
        label = label,
        icon = Icons.Default.PowerSettingsNew,
        accent = accent,
        modifier = modifier,
        darkMode = args.darkMode,
        onClick = {
            val target = if (state == true) powerOff else powerOn
            args.onSendCommand(target.command, target.value)
        }
    )
}

@Composable
internal fun BikeLockDoorStateButton(
    args: BikeLockBrandPageArgs,
    unlock: BikeLockCommandSpec = BikeLockCommandSpec(0x21, 1),
    lock: BikeLockCommandSpec = BikeLockCommandSpec(0x21, 0),
    modifier: Modifier = Modifier
) {
    val locked = args.doorsLocked
    val accent = when (locked) {
        true -> HtmlReplicaColors.Primary
        false -> Color(0xFF16A34A)
        null -> HtmlReplicaColors.Primary
    }
    val label = when (locked) {
        true -> "当前车辆已闭锁"
        false -> "当前车辆已解锁"
        null -> if (args.vehicleStateRefreshing) "正在查询车门状态" else "车门状态未知"
    }
    BikeLockStateButton(
        label = label,
        icon = Icons.Default.Lock,
        accent = accent,
        modifier = modifier,
        darkMode = args.darkMode,
        onClick = {
            val target = if (locked == false) lock else unlock
            args.onSendCommand(target.command, target.value)
        }
    )
}

@Composable
private fun BikeLockStateButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier,
    darkMode: Boolean,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .nightSurfaceBorder(darkMode, BikeLockButtonShape),
        shape = BikeLockButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (darkMode) HtmlReplicaColors.PanelDark else Color.White,
            contentColor = if (darkMode) Color.White else Color(0xFF111827)
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
internal fun BikeLockSliderSection(
    args: BikeLockBrandPageArgs,
    title: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    if (options.size < 2) return
    BikeLockSettingsSlider(
        args = args,
        icon = bikeLockSettingIcon(title),
        title = title,
        subtitle = bikeLockSettingSubtitle(title),
        options = options,
        selected = selected,
        onSelect = onSelect
    )
}

@Composable
internal fun BikeLockChoiceSection(
    args: BikeLockBrandPageArgs,
    title: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    if (options.size == 2 && options.first() in setOf("关", "关闭") && options.last() == "开") {
        BikeLockToggleSection(
            args = args,
            icon = bikeLockSettingIcon(title),
            title = title,
            subtitle = bikeLockSettingSubtitle(title),
            checked = selected > 0,
            onCheckedChange = { onSelect(if (it) 1 else 0) }
        )
    } else {
        BikeLockSettingsSlider(
            args = args,
            icon = bikeLockSettingIcon(title),
            title = title,
            subtitle = bikeLockSettingSubtitle(title),
            options = options,
            selected = selected,
            onSelect = onSelect
        )
    }
}

private fun bikeLockSettingIcon(title: String): ImageVector = when {
    title.contains("蓝牙") || title.contains("距离") || title.contains("感应") -> Icons.Default.Bluetooth
    title.contains("锁") || title.contains("设防") -> Icons.Default.Lock
    title.contains("上电") || title.contains("断电") -> Icons.Default.PowerSettingsNew
    else -> Icons.Default.Tune
}

private fun bikeLockSettingSubtitle(title: String): String = when {
    title.contains("灵敏度") -> "调整车辆防盗震动触发等级"
    title.contains("距离") || title.contains("感应") -> "调整车辆自动感应范围"
    title.contains("震动") && title.contains("上电") -> "检测到震动后自动上电"
    title.contains("断电") -> "离开感应范围后自动断电"
    title.contains("设防") || title.contains("锁车") || title.contains("自动锁") -> "自动控制车辆闭锁状态"
    else -> "调整当前车辆设置"
}

@Composable
internal fun BikeLockUnsupportedPage(args: BikeLockBrandPageArgs) {
    BikeLockPageFrame(args, "暂不支持的车辆型号", settingsAvailable = false) {
        BikeLockSectionTitle("暂不支持", args.darkMode)
        Text(
            text = "已连接到车辆，但当前厂商或版本没有独立控制页面。请先刷新设备代号。",
            color = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
            fontSize = 13.sp
        )
        Button(
            onClick = args.onRefreshIdentity,
            modifier = Modifier.fillMaxWidth(),
            shape = BikeLockButtonShape,
            colors = ButtonDefaults.buttonColors(containerColor = HtmlReplicaColors.Primary),
        ) {
            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("重新查询设备代号", fontWeight = FontWeight.Bold)
        }
    }
}

internal fun BikeLockBrandPageArgs.commandIcon(id: String): ImageVector = when {
    id.contains("power", ignoreCase = true) || id.contains("blackout", ignoreCase = true) -> Icons.Default.PowerSettingsNew
    id.contains("door", ignoreCase = true) || id.contains("lock", ignoreCase = true) -> Icons.Default.Lock
    id.contains("key", ignoreCase = true) || id.contains("nfc", ignoreCase = true) -> Icons.Default.Key
    else -> Icons.Default.Tune
}
