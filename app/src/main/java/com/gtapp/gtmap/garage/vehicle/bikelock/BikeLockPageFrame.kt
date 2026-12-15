/**
 * 厂商车锁页统一框架。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.gtapp.gtmap.garage.vehicle.bikelock

import com.gtapp.gtmap.ui.component.GtBottomSheet
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import android.graphics.BitmapFactory
import android.location.Location
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import kotlin.math.roundToInt

@Composable
internal fun BikeLockPageFrame(
    args: BikeLockBrandPageArgs,
    pageTitle: String,
    settingsAvailable: Boolean = true,
    /** 是否显示车辆图片左下角的“胎压/电压”小卡片（QT 等车型可关闭）。 */
    showTelemetry: Boolean = true,
    /** 打开“车辆设置”时是否自动查询主机设置（QT 会连发 3 条查询把命令队列占住，故关闭）。 */
    refreshHostSettingsOnSettingsOpen: Boolean = true,
    /** 是否显示通用的“主机设置”卡（防盗报警/断电/震动扫描等，QT 表里没有这些能力，故关闭）。 */
    showHostSettingsCard: Boolean = true,
    settingsContent: @Composable ColumnScope.() -> Unit = {},
    vehicleOverlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val background = if (args.darkMode) Color(0xFF111214) else Color(0xFFF2F4F7)
    val titleColor = if (args.darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    val context = LocalContext.current
    var showTrailHistory by remember { mutableStateOf(false) }
    var showGeofence by remember { mutableStateOf(false) }
    val brandLabel = args.vehicleBrand?.trim()?.uppercase().orEmpty()
    val customVehicleAsset = args.imageAsset?.trim()?.takeIf { it.startsWith("vehicle_models/") }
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
    val vehicleBitmap = remember(brandLabel, customVehicleAsset) {
        val assetPath = customVehicleAsset ?: when (brandLabel) {
            "DW" -> "vehicle_models/DW01.png"
            // QT01/QT02 暂时共用同一张厂商徽标（放在 assets，和 DW 一样的加载方式）。
            "QT" -> "vehicle_models/QT01.png"
            else -> null
        } ?: return@remember null
        runCatching {
            context.assets.open(assetPath).use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }.getOrNull()
    }
    var settingsPageOpen by rememberSaveable { mutableStateOf(false) }
    var tboxManagementOpen by rememberSaveable { mutableStateOf(false) }
    var instrumentManagementOpen by rememberSaveable { mutableStateOf(false) }
    var pendingUnbindTbox by remember { mutableStateOf(false) }
    var pendingUnbindInstrument by remember { mutableStateOf(false) }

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
    val showModuleBinding = !args.hasInstrumentModule || !args.hasTboxModule
    val showBikeLockBinding = !args.hasBikeLockModule && (args.hasInstrumentModule || args.hasTboxModule)

    @Composable
    fun VehicleImageBlock(
        modifier: Modifier = Modifier,
        imageOffset: androidx.compose.ui.unit.Dp = (-20).dp
    ) {
        Box(
            modifier = modifier
                .fillMaxWidth(
                    when {
                        customVehicleAsset != null -> 0.80f
                        brandLabel == "DW" -> 0.6075f
                        // QT 的徽标整体缩小约 30%（屏幕占比 70%）
                        brandLabel == "QT" -> 0.70f
                        else -> 1f
                    },
                )
                .aspectRatio(
                    if (vehicleBitmap != null) {
                        if (brandLabel == "DW" && customVehicleAsset == null) 2236f / 1920f
                        else vehicleBitmap.width.toFloat() / vehicleBitmap.height.toFloat()
                    } else {
                        16f / 7f
                    },
                )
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
            if (showTelemetry) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 10.dp, bottom = 10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (args.darkMode) Color(0xB3000000) else Color(0xD9FFFFFF))
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    VehicleTelemetryLine("胎压", args.telemetry.tirePressureLabel(), args.darkMode)
                    VehicleTelemetryLine("电压", args.telemetry.voltageLabel(), args.darkMode)
                }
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
        GtBottomSheet(
            darkMode = args.darkMode,
            onDismiss = { tboxManagementOpen = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("管理 4G/GPS 模块", fontSize = 21.sp, fontWeight = FontWeight.Bold)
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
                Text("状态查询", color = titleColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                TboxManagementRow("设备信息", args.onQueryTboxIdentity, "主机状态", args.onQueryTboxStatus)
                TboxManagementRow("主机设置", args.onQueryTboxSettings, "主机固件", args.onQueryTboxFirmware)
                TboxManagementRow("胎压数据", args.onQueryTpms, "震动等级", {
                    args.onQueryTboxField("queryShakeLevel")
                })
                TboxManagementRow("感应等级", {
                    args.onQueryTboxField("queryAutoSensingLevel")
                }, "报警状态", {
                    args.onQueryTboxField("queryAlarmState")
                })
                TboxManagementRow("离开锁车", {
                    args.onQueryTboxField("queryAutoLockState")
                }, "感应类型", {
                    args.onQueryTboxField("queryInductionType")
                })
                TboxManagementRow("震动扫描", {
                    args.onQueryTboxField("queryVibrationScanState")
                })
                Text("配对", color = titleColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                TboxManagementRow("配遥控器", {
                    args.onPairTbox("pairRemoteKey")
                }, "配 NFC 卡", {
                    args.onPairTbox("pairNfc")
                })
                TboxManagementRow("开始配对", {
                    args.onPairTbox("startPairing")
                }, "取消配对", {
                    args.onPairTbox("clearPairing")
                })
                TboxManagementRow("完成配对", {
                    args.onPairTbox("completePairing")
                })
                Button(
                    onClick = {
                        tboxManagementOpen = false
                        pendingUnbindTbox = true
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = BikeLockChoiceShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White
                    )
                ) {
                    Text("解绑 4G/GPS 模块", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (instrumentManagementOpen && args.hasInstrumentModule) {
        GtBottomSheet(
            darkMode = args.darkMode,
            onDismiss = { instrumentManagementOpen = false },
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
                        pendingUnbindInstrument = true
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

    if (pendingUnbindTbox) {
        GtBottomSheet(darkMode = args.darkMode, onDismiss = { pendingUnbindTbox = false }) {
            Text("解绑 4G/GPS 模块", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                text = if (!args.hasBikeLockModule && !args.hasInstrumentModule) {
                    "这是车辆容器内最后一个设备。解绑后车辆容器会被删除，是否继续？"
                } else {
                    "解绑后该模块将从当前车辆移除，是否继续？"
                },
                color = subtitleColor,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { pendingUnbindTbox = false },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (args.darkMode) Color(0xFF2A2D33) else Color(0xFFF3F4F6),
                        contentColor = if (args.darkMode) Color.White else Color(0xFF374151),
                    ),
                ) { Text("取消", fontWeight = FontWeight.SemiBold) }
                Button(
                    onClick = {
                        pendingUnbindTbox = false
                        args.onUnbindTbox()
                    },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White,
                    ),
                ) { Text("确认解绑", fontWeight = FontWeight.SemiBold) }
            }
        }
    }

    if (pendingUnbindInstrument) {
        GtBottomSheet(darkMode = args.darkMode, onDismiss = { pendingUnbindInstrument = false }) {
            Text("解绑投屏仪表", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                text = if (!args.hasBikeLockModule && !args.hasTboxModule) {
                    "这是车辆容器内最后一个设备。解绑后车辆容器会被删除，是否继续？"
                } else {
                    "解绑后该模块将从当前车辆移除，是否继续？"
                },
                color = subtitleColor,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { pendingUnbindInstrument = false },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (args.darkMode) Color(0xFF2A2D33) else Color(0xFFF3F4F6),
                        contentColor = if (args.darkMode) Color.White else Color(0xFF374151),
                    ),
                ) { Text("取消", fontWeight = FontWeight.SemiBold) }
                Button(
                    onClick = {
                        pendingUnbindInstrument = false
                        args.onUnbindInstrument()
                    },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White,
                    ),
                ) { Text("确认解绑", fontWeight = FontWeight.SemiBold) }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .nightSurfaceShadow(args.darkMode, BikeLockCardShape, lightElevation = 2.dp)
                    .clip(BikeLockCardShape)
                    .background(if (args.darkMode) HtmlReplicaColors.CardDark else Color.White)
                    .nightSurfaceBorder(args.darkMode, BikeLockCardShape)
                    .clickable { settingsPageOpen = true }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = null,
                    tint = HtmlReplicaColors.Primary,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = "车辆设置",
                    color = titleColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 16.dp, end = 12.dp),
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowRight,
                    contentDescription = null,
                    tint = subtitleColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (args.hasVehicleControlModule && args.showCommunicationLogs) {
            Column(modifier = bikeLockCardModifier(args.darkMode, padding = PaddingValues(16.dp)).height(210.dp)) {
                Text(if (args.isTbox) "4G/GPS 模块 通信日志" else "蓝牙通信日志", color = titleColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (args.communicationLogs.isEmpty()) {
                        Text(if (args.isTbox) "等待 4G/GPS 模块 通信…" else "等待蓝牙通信…", color = subtitleColor, fontSize = 11.sp)
                    } else {
                        args.communicationLogs.asReversed().forEach { log ->
                            Text(log, color = subtitleColor, fontSize = 10.sp, lineHeight = 14.sp)
                        }
                    }
                }
            }
        }

        if (args.hasTboxModule && !args.hasInstrumentModule) {
            Column(
                modifier = bikeLockCardModifier(args.darkMode),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    BikeLockSectionTitle("车辆定位", args.darkMode)
                }
                TboxLocationMap(
                    darkMode = args.darkMode,
                    latitude = args.tboxLatitude,
                    longitude = args.tboxLongitude,
                    userLocation = args.currentLocation,
                    lastUpdatedAt = args.tboxLocationUpdatedAt,
                    refreshing = args.tboxLocationRefreshing,
                    onRefreshLocation = args.onRefreshTboxLocation,
                )
                if (args.tboxDeviceId != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TboxMapQuickAction(
                            title = "历史轨迹",
                            subtitle = "14 天轨迹",
                            icon = Icons.Default.Map,
                            darkMode = args.darkMode,
                            selected = showTrailHistory,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showTrailHistory = !showTrailHistory
                                if (showTrailHistory) showGeofence = false
                            },
                        )
                        TboxMapQuickAction(
                            title = "电子围栏",
                            subtitle = "进出提醒",
                            icon = Icons.Default.Navigation,
                            darkMode = args.darkMode,
                            selected = showGeofence,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showGeofence = !showGeofence
                                if (showGeofence) showTrailHistory = false
                            },
                        )
                    }
                }
                if (showTrailHistory && args.tboxDeviceId != null) {
                    TrailHistoryScreen(
                        deviceId = args.tboxDeviceId,
                        darkMode = args.darkMode,
                    ) { showTrailHistory = false }
                }
                if (showGeofence && args.tboxDeviceId != null) {
                    GeofenceScreen(
                        deviceId = args.tboxDeviceId,
                        centerLat = args.tboxLatitude,
                        centerLon = args.tboxLongitude,
                        darkMode = args.darkMode,
                    ) { showGeofence = false }
                }
            }
        }
            if (showModuleBinding) {
                val moduleBindingLabel = when {
                    args.hasTboxModule && !args.hasInstrumentModule -> "扫码绑定仪表到当前车辆"
                    args.hasInstrumentModule && !args.hasTboxModule -> "扫码绑定 4G/GPS 模块到当前车辆"
                    else -> "扫码绑定 4G/GPS 模块或投屏仪表到当前车辆"
                }
                val moduleBindingTitle = when {
                    args.hasTboxModule && !args.hasInstrumentModule -> "绑定车辆仪表"
                    args.hasInstrumentModule && !args.hasTboxModule -> "绑定车辆 4G/GPS 模块"
                    else -> "绑定车辆设备"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(BikeLockCardShape)
                        .background(if (args.darkMode) HtmlReplicaColors.CardDark else Color.White)
                        .nightSurfaceBorder(args.darkMode, BikeLockCardShape)
                        .clickable(onClick = args.onBindVehicleModule)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(moduleBindingTitle, color = titleColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(moduleBindingLabel, color = subtitleColor, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                    Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = subtitleColor, modifier = Modifier.size(18.dp))
                }
            }
            if (showBikeLockBinding) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(BikeLockCardShape)
                        .background(if (args.darkMode) HtmlReplicaColors.CardDark else Color.White)
                        .nightSurfaceBorder(args.darkMode, BikeLockCardShape)
                        .clickable(onClick = args.onBindBikeLock)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Bluetooth, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("绑定蓝牙车锁", color = titleColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("搜索并绑定蓝牙车锁到当前车辆", color = subtitleColor, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                    Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = subtitleColor, modifier = Modifier.size(18.dp))
                }
            }
    }

    AnimatedVisibility(
        visible = settingsPageOpen,
        enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
        exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
        modifier = Modifier.fillMaxSize(),
    ) {
        BikeLockSettingsPage(
            args = args,
            brandLabel = brandLabel,
            settingsContent = settingsContent,
            refreshHostSettingsOnOpen = refreshHostSettingsOnSettingsOpen,
            showHostSettingsCard = showHostSettingsCard,
            hasInstrumentModule = args.hasInstrumentModule,
            hasTboxModule = args.hasTboxModule,
            onManageInstrument = { instrumentManagementOpen = true },
            onManageTbox = { tboxManagementOpen = true },
            onBack = { settingsPageOpen = false }
        )
    }
    }
}

@Composable
private fun VehicleTelemetryLine(label: String, value: String, darkMode: Boolean) {
    Text(
        text = "$label：$value",
        color = if (darkMode) Color.White else Color(0xFF111827),
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
    )
}

@Composable
private fun TboxManagementRow(
    leftLabel: String,
    leftAction: () -> Unit,
    rightLabel: String? = null,
    rightAction: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TboxManagementButton(
            label = leftLabel,
            onClick = leftAction,
            modifier = Modifier.weight(1f),
        )
        if (rightLabel != null && rightAction != null) {
            TboxManagementButton(
                label = rightLabel,
                onClick = rightAction,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun TboxMapQuickAction(
    title: String,
    subtitle: String,
    icon: ImageVector,
    darkMode: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val titleColor = if (darkMode) Color(0xFFE8EAED) else Color(0xFF111827)
    val subtitleColor = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) HtmlReplicaColors.Primary.copy(alpha = 0.12f)
                else if (darkMode) Color(0xFF24272E) else Color(0xFFF5F7FA)
            )
            .then(
                if (selected) {
                    Modifier
                } else {
                    Modifier.nightSurfaceBorder(darkMode, RoundedCornerShape(14.dp))
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(HtmlReplicaColors.Primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = HtmlReplicaColors.Primary,
                modifier = Modifier.size(19.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 9.dp),
        ) {
            Text(title, color = titleColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(
                subtitle,
                color = subtitleColor,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = subtitleColor,
            modifier = Modifier.size(16.dp),
        )
    }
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

