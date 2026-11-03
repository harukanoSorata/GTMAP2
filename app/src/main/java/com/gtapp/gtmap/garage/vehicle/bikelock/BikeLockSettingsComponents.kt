/**
 * 车锁设置页组件。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock
import com.gtapp.gtmap.ui.component.GtBottomSheet
import com.gtapp.gtmap.ui.component.GtDialog
import com.gtapp.gtmap.device.tbox.domain.TboxHostSettings
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors
import android.graphics.BitmapFactory
import android.location.Location
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.material3.HorizontalDivider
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
internal fun BikeLockStatusStrip(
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
            add(Triple(Icons.Default.SignalCellularAlt, if (args.tboxOnline) "4G/GPS 模块在线" else "4G/GPS 模块离线", args.tboxOnline))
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
internal fun BikeLockSettingsPage(
    args: BikeLockBrandPageArgs,
    brandLabel: String,
    settingsContent: @Composable ColumnScope.() -> Unit,
    hasInstrumentModule: Boolean,
    hasTboxModule: Boolean,
    onManageInstrument: () -> Unit,
    onManageTbox: () -> Unit,
    refreshHostSettingsOnOpen: Boolean = true,
    showHostSettingsCard: Boolean = true,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) {
        if (refreshHostSettingsOnOpen) args.onRefreshHostSettings()
    }
    val background = if (args.darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight
    val titleColor = if (args.darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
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
            Text(
                text = if (brandLabel.isBlank()) "车辆设置" else "车辆设置 $brandLabel",
                color = titleColor,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        if (showHostSettingsCard) {
            Column(
                modifier = bikeLockCardModifier(
                    args.darkMode,
                    padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                ),
            ) {
                HostSettingsCard(args)
            }
        }
        // 品牌专属设置（感应距离/自动锁车等）。此前这个参数从未被调用，
        // 导致所有厂商页传进来的设置项都不可见，用户以为"设置里的按钮用不了"。
        Column(
            modifier = bikeLockCardModifier(
                args.darkMode,
                padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            ),
        ) {
            settingsContent()
        }
        if (hasInstrumentModule) {
            BikeLockSettingsRow(Icons.Default.Cast, "投屏仪表管理", "管理当前车辆的仪表", args.darkMode, onManageInstrument)
            BikeLockSettingsRow(Icons.Default.Refresh, "投屏仪表重配", "重新配对并绑定当前车辆的仪表", args.darkMode, args.onBindInstrument)
        }
        if (hasTboxModule) {
            BikeLockSettingsRow(Icons.Default.SignalCellularAlt, "4G/GPS 模块 管理", "管理当前车辆的定位模块", args.darkMode, onManageTbox)
            BikeLockSettingsRow(Icons.Default.Refresh, "4G/GPS 模块 重配", "重新配对并绑定当前车辆的 4G/GPS 模块", args.darkMode, args.onBindTbox)
        }
    }
}

@Composable
private fun HostSettingsCard(args: BikeLockBrandPageArgs) {
    val titleColor = if (args.darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    val settings = args.hostSettings
    var pairingMethod by remember { mutableStateOf<String?>(null) }
    var pairingWaiting by remember { mutableStateOf(false) }
    var pairingMessage by remember { mutableStateOf("") }

    val updatedText = args.hostSettingsLastUpdatedAt
        ?.takeIf { it > 0L }
        ?.let {
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(it))
        }
        ?: "--"

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (args.hostSettingsLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = HtmlReplicaColors.Primary,
                strokeWidth = 2.dp,
            )
            Text(
                text = "正在查询车辆状态（最后更新时间：$updatedText）",
                color = subtitleColor,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
        } else {
            Text(
                text = if (args.hostSettingsLastUpdatedAt == null) {
                    "车辆状态尚未查询（最后更新时间：--）"
                } else {
                    "车辆状态已更新（最后更新时间：$updatedText）"
                },
                color = subtitleColor,
                fontSize = 12.sp,
            )
        }
    }

    val lastSetAt = args.hostSettingsLastSetAt.values.maxOrNull()
    Text(
        text = "最后设置时间：" + (
            lastSetAt?.let {
                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(it))
            } ?: "--"
            ),
        color = subtitleColor,
        fontSize = 12.sp,
        modifier = Modifier.padding(bottom = 8.dp),
    )

    if (settings == null) {
        Button(
            onClick = args.onRefreshHostSettings,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            shape = BikeLockButtonShape,
            colors = ButtonDefaults.buttonColors(containerColor = HtmlReplicaColors.Primary),
        ) {
            Text("查询车辆状态", fontWeight = FontWeight.Bold)
        }
        return
    }

    BikeLockSliderSection(
        args,
        "震动灵敏度",
        listOf("关闭", "低", "中", "高"),
        settings.shakeLevel.coerceIn(0, 3),
    ) { value -> args.onSetHostSetting(0x31, value) }
    BikeLockSettingDivider(args.darkMode)
    BikeLockSliderSection(
        args,
        "自动感应距离",
        listOf("超近", "近", "中", "远", "超远"),
        settings.autoSensingLevel.coerceIn(0, 4),
    ) { value -> args.onSetHostSetting(0x32, value) }
    BikeLockSettingDivider(args.darkMode)
    BikeLockChoiceSection(
        args,
        "防盗报警",
        listOf("关", "开"),
        if (settings.alarmEnabled) 1 else 0,
    ) { value -> args.onSetHostSetting(0x33, value) }
    BikeLockSettingDivider(args.darkMode)
    BikeLockChoiceSection(
        args,
        "自动设防时锁车",
        listOf("关", "开"),
        if (settings.autoLockEnabled) 1 else 0,
    ) { value -> args.onSetHostSetting(0x36, value) }
    BikeLockSettingDivider(args.darkMode)
    BikeLockChoiceSection(
        args,
        "离开自动断电",
        listOf("关", "开"),
        if (settings.leavePowerOff) 1 else 0,
    ) { value -> args.onSetHostSetting(0x37, value) }
    BikeLockSettingDivider(args.darkMode)
    BikeLockChoiceSection(
        args,
        "震动触发扫描",
        listOf("关", "开"),
        if (settings.vibrationScanEnabled) 1 else 0,
    ) { value -> args.onSetHostSetting(0x38, value) }
    BikeLockSettingDivider(args.darkMode)

    BikeLockPlainSettingRow(Icons.Default.Key, "配遥控器", args.darkMode) {
        pairingMethod = "pairRemoteKey"
        pairingWaiting = false
        pairingMessage = ""
    }
    BikeLockSettingDivider(args.darkMode)
    BikeLockPlainSettingRow(Icons.Default.CreditCard, "配 NFC 卡片", args.darkMode) {
        pairingMethod = "pairNfc"
        pairingWaiting = false
        pairingMessage = ""
    }

    pairingMethod?.let { method ->
        val methodTitle = if (method == "pairNfc") "配 NFC 卡片" else "配遥控器"
        GtDialog(
            darkMode = args.darkMode,
            onDismiss = { pairingMethod = null },
        ) {
            Text(methodTitle, color = titleColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (!pairingWaiting && pairingMessage.isBlank()) {
                Text(
                    text = if (method == "pairNfc") {
                        "点击开始后，请将 NFC 卡片贴近主机感应区域。"
                    } else {
                        "点击开始后，请按遥控器配对键。"
                    },
                    color = subtitleColor,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { pairingMethod = null },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = BikeLockButtonShape,
                    ) { Text("取消") }
                    Button(
                        onClick = {
                            pairingWaiting = true
                            args.onPairHostWithResult(method) { success ->
                                if (!success) {
                                    pairingWaiting = false
                                    pairingMessage = "设置失败：车型不支持"
                                } else {
                                    pairingMessage = "已进入配对模式，请完成用户操作。"
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = BikeLockButtonShape,
                        colors = ButtonDefaults.buttonColors(containerColor = HtmlReplicaColors.Primary),
                    ) { Text("开始配对", fontWeight = FontWeight.Bold) }
                }
            } else if (pairingWaiting || pairingMessage.startsWith("已进入配对模式")) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = HtmlReplicaColors.Primary,
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = pairingMessage.ifBlank { "等待用户操作…" },
                        color = subtitleColor,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            args.onPairHostWithResult("clearPairing") { }
                            pairingMethod = null
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = BikeLockButtonShape,
                    ) { Text("取消配对") }
                    Button(
                        onClick = {
                            args.onPairHostWithResult("completePairing") { }
                            pairingMethod = null
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = BikeLockButtonShape,
                        colors = ButtonDefaults.buttonColors(containerColor = HtmlReplicaColors.Primary),
                    ) { Text("完成配对", fontWeight = FontWeight.Bold) }
                }
            } else {
                Text(
                    text = pairingMessage,
                    color = Color(0xFFDC2626),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Button(
                    onClick = { pairingMethod = null },
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp).height(48.dp),
                    shape = BikeLockButtonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = HtmlReplicaColors.Primary),
                ) { Text("关闭", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun BikeLockPlainSettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    darkMode: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (darkMode) Color.White else Color(0xFF111827),
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            color = if (darkMode) Color.White else Color(0xFF111827),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).padding(start = 16.dp),
        )
        Icon(
            Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun BikeLockSettingDivider(darkMode: Boolean) {
    HorizontalDivider(
        color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6),
    )
}

@Composable
private fun LegacyHostSettingsCard(args: BikeLockBrandPageArgs) {
    var showBleNameDialog by remember { mutableStateOf(false) }
    var bleName by remember { mutableStateOf("") }
    var intervalKind by remember { mutableStateOf<Int?>(null) }
    var intervalText by remember { mutableStateOf("") }
    val titleColor = if (args.darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    val settings = args.hostSettings
    val isQuerying = args.hostSettingsLoading
    val updatedText = args.hostSettingsLastUpdatedAt
        ?.takeIf { it > 0L }
        ?.let {
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(it))
        }
        ?: "--"
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isQuerying) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = HtmlReplicaColors.Primary,
                strokeWidth = 2.dp,
            )
            Text(
                text = "正在查询车辆状态（最后更新时间：$updatedText）",
                color = subtitleColor,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
        } else {
            Text(
                text = if (args.hostSettingsLastUpdatedAt == null) {
                    "车辆状态尚未查询（最后更新时间：--）"
                } else {
                    "车辆状态已更新（最后更新时间：$updatedText）"
                },
                color = subtitleColor,
                fontSize = 12.sp,
            )
        }
    }
    if (settings == null) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("尚未读取主机设置", color = titleColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                "点击下方按钮通过蓝牙或 4G/GPS 模块 查询",
                color = subtitleColor,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 5.dp),
            )
            Button(
                onClick = args.onRefreshHostSettings,
                modifier = Modifier.padding(top = 14.dp),
                shape = BikeLockButtonShape,
                colors = ButtonDefaults.buttonColors(containerColor = HtmlReplicaColors.Primary),
            ) {
                Text("查询主机设置", fontWeight = FontWeight.SemiBold)
            }
        }
        return
    }

    BikeLockSliderSection(
        args,
        "震动灵敏度",
        listOf("关闭", "低", "中", "高"),
        settings.shakeLevel.coerceIn(0, 3),
    ) { value -> args.onSetHostSetting(0x31, value) }
    HostSettingLastSet(args, 0x31)
    BikeLockSliderSection(
        args,
        "自动感应距离",
        listOf("超近", "近", "中", "远", "超远"),
        settings.autoSensingLevel.coerceIn(0, 4),
    ) { value -> args.onSetHostSetting(0x32, value) }
    HostSettingLastSet(args, 0x32)
    BikeLockChoiceSection(
        args,
        "防盗报警",
        listOf("关", "开"),
        if (settings.alarmEnabled) 1 else 0,
    ) { value -> args.onSetHostSetting(0x33, value) }
    HostSettingLastSet(args, 0x33)
    BikeLockChoiceSection(
        args,
        "自动设防时锁车",
        listOf("关", "开"),
        if (settings.autoLockEnabled) 1 else 0,
    ) { value -> args.onSetHostSetting(0x36, value) }
    HostSettingLastSet(args, 0x36)
    BikeLockChoiceSection(
        args,
        "离开自动断电",
        listOf("关", "开"),
        if (settings.leavePowerOff) 1 else 0,
    ) { value -> args.onSetHostSetting(0x37, value) }
    HostSettingLastSet(args, 0x37)
    BikeLockChoiceSection(
        args,
        "震动触发扫描",
        listOf("关", "开"),
        if (settings.vibrationScanEnabled) 1 else 0,
    ) { value -> args.onSetHostSetting(0x38, value) }
    HostSettingLastSet(args, 0x38)
    Text(
        "配对",
        color = titleColor,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp),
    )
    BikeLockSettingsRow(
        Icons.Default.Key,
        "配遥控器",
        "让主机进入遥控器学码模式",
        args.darkMode,
    ) { args.onPairHost("pairRemoteKey") }
    BikeLockSettingsRow(
        Icons.Default.CreditCard,
        "配 NFC 卡片",
        "让主机进入 NFC 学码模式",
        args.darkMode,
    ) { args.onPairHost("pairNfc") }
    BikeLockSettingsRow(
        Icons.Default.Key,
        "开始配对流程",
        "启动主机的完整配对流程",
        args.darkMode,
    ) { args.onPairHost("startPairing") }
    BikeLockSettingsRow(
        Icons.Default.Close,
        "取消配对流程",
        "放弃当前未完成的配对",
        args.darkMode,
    ) { args.onPairHost("clearPairing") }
    BikeLockSettingsRow(
        Icons.Default.Key,
        "完成配对流程",
        "确认当前配对已完成",
        args.darkMode,
    ) { args.onPairHost("completePairing") }
    if (args.hasTboxModule) {
        Text(
            "车辆信息查询",
            color = titleColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 8.dp),
        )
        BikeLockSettingsRow(
            Icons.Default.SignalCellularAlt,
            "查询设备信息",
            "读取 4G/GPS 模块 身份",
            args.darkMode,
            args.onQueryTboxIdentity,
        )
        BikeLockSettingsRow(
            Icons.Default.Tune,
            "查询主机状态",
            "读取主机系统状态",
            args.darkMode,
            args.onQueryTboxStatus,
        )
        BikeLockSettingsRow(
            Icons.Default.Refresh,
            "查询主机设置",
            "重新读取主机设置",
            args.darkMode,
            args.onQueryTboxSettings,
        )
        BikeLockSettingsRow(
            Icons.Default.Settings,
            "查询主机固件",
            "读取主机固件版本",
            args.darkMode,
            args.onQueryTboxFirmware,
        )
        BikeLockSettingsRow(
            Icons.Default.Refresh,
            "查询胎压数据",
            "读取胎压模块数据",
            args.darkMode,
            args.onQueryTpms,
        )
        BikeLockSettingsRow(
            Icons.Default.Refresh,
            "同步胎压模块",
            "将当前胎压模块信息写回主机",
            args.darkMode,
            args.onSyncTpms,
        )
        Text(
            "系统/高级",
            color = titleColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 8.dp),
        )
        BikeLockSettingsRow(
            Icons.Default.Refresh,
            "同步主机时间",
            "使用车辆/网络时间同步主机",
            args.darkMode,
            args.onSyncTboxTime,
        )
        BikeLockSettingsRow(
            Icons.Default.PowerSettingsNew,
            "重启 4G/GPS 模块",
            "远程重启定位模块",
            args.darkMode,
            args.onRebootTbox,
        )
        BikeLockSettingsRow(
            Icons.Default.Settings,
            "定位上报间隔",
            "设置位置上报间隔",
            args.darkMode,
        ) {
            intervalText = ""
            intervalKind = 0
        }
        BikeLockSettingsRow(
            Icons.Default.Settings,
            "心跳间隔",
            "设置 MQTT 心跳间隔",
            args.darkMode,
        ) {
            intervalText = ""
            intervalKind = 1
        }
    }
    if (args.hasBikeLockModule) {
        Text(
            "蓝牙模组",
            color = titleColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 8.dp),
        )
        BikeLockSettingsRow(
            Icons.Default.Bluetooth,
            "蓝牙广播名",
            "自定义车锁蓝牙广播名称",
            args.darkMode,
        ) {
            bleName = ""
            showBleNameDialog = true
        }
    }

    if (showBleNameDialog) {
        GtDialog(darkMode = args.darkMode, onDismiss = { showBleNameDialog = false }) {
            Text("蓝牙广播名", color = titleColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                "名称最多 6 个字符，保存后蓝牙广播会重启。",
                color = subtitleColor,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
            OutlinedTextField(
                value = bleName,
                onValueChange = { bleName = it.take(6) },
                singleLine = true,
                label = { Text("广播名称") },
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { showBleNameDialog = false },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = BikeLockButtonShape,
                ) {
                    Text("取消")
                }
                Button(
                    onClick = {
                        val name = bleName.trim()
                        if (name.isNotEmpty()) {
                            args.onSetBleModuleName(name)
                            showBleNameDialog = false
                        }
                    },
                    enabled = bleName.trim().isNotEmpty(),
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = BikeLockButtonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = HtmlReplicaColors.Primary),
                ) {
                    Text("保存")
                }
            }
        }
    }

    intervalKind?.let { kind ->
        val isLocation = kind == 0
        val lower = if (isLocation) 10 else 60
        val upper = 1800
        val seconds = intervalText.toIntOrNull()
        GtDialog(darkMode = args.darkMode, onDismiss = { intervalKind = null }) {
            Text(
                if (isLocation) "定位上报间隔" else "心跳间隔",
                color = titleColor,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "请输入 $lower ~ $upper 秒。",
                color = subtitleColor,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
            OutlinedTextField(
                value = intervalText,
                onValueChange = { intervalText = it.filter(Char::isDigit).take(4) },
                singleLine = true,
                label = { Text("秒") },
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { intervalKind = null },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = BikeLockButtonShape,
                ) {
                    Text("取消")
                }
                Button(
                    onClick = {
                        val value = seconds
                        if (value != null && value in lower..upper) {
                            if (isLocation) {
                                args.onSetTboxLocationInterval(value)
                            } else {
                                args.onSetTboxHeartbeatInterval(value)
                            }
                            intervalKind = null
                        }
                    },
                    enabled = seconds != null && seconds in lower..upper,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = BikeLockButtonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = HtmlReplicaColors.Primary),
                ) {
                    Text("保存")
                }
            }
        }
    }
}

@Composable
private fun HostSettingLastSet(args: BikeLockBrandPageArgs, command: Int) {
    val at = args.hostSettingsLastSetAt[command]
    val text = if (at != null && at > 0L) {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(at))
    } else {
        "--"
    }
    Text(
        text = "最后设置时间：$text",
        color = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
        fontSize = 11.sp,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 3.dp),
    )
    val failure = args.hostSettingFailures[command]
    if (failure != null) {
        Text(
            text = failure,
            color = Color(0xFFDC2626),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 5.dp),
        )
    } else {
        Spacer(modifier = Modifier.height(5.dp))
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
internal fun TboxManagementButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(46.dp),
        shape = BikeLockChoiceShape,
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (args.darkMode) Color.White else Color(0xFF111827), modifier = Modifier.size(22.dp))
        Text(
            text = title,
            color = titleColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).padding(start = 16.dp, end = 12.dp),
        )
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
    onSelectFinished: ((Int) -> Unit)? = null,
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
                Text(title, color = titleColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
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
                onValueChangeFinished = { onSelectFinished?.invoke(safeSelected.coerceIn(0, options.lastIndex)) },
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
            )
            Row(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
                options.forEachIndexed { index, option ->
                    Text(
                        option,
                        color = if (index == safeSelected) HtmlReplicaColors.Primary else subtitleColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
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
    var confirm by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable { confirm = true }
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
    if (confirm) {
        GtBottomSheet(darkMode = args.darkMode, onDismiss = { confirm = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                val dialogTitle = when {
                    label.contains("遥控") -> "重新配置遥控器？"
                    label.contains("NFC", ignoreCase = true) -> "重新配置 NFC 卡片？"
                    else -> "$label？"
                }
                Text(dialogTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = if (label.contains("NFC", ignoreCase = true)) {
                        "重新配置会清除当前 NFC 卡片绑定，需要重新贴卡。确定继续吗？"
                    } else {
                        "重新配置会清除当前遥控器绑定，需要重新按键配对。确定继续吗？"
                    },
                    color = if (args.darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = { confirm = false },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (args.darkMode) Color(0xFF2A2D33) else Color(0xFFF3F4F6),
                            contentColor = if (args.darkMode) Color.White else Color(0xFF374151),
                        ),
                    ) { Text("取消", fontWeight = FontWeight.SemiBold) }
                    Button(
                        onClick = {
                            confirm = false
                            args.onSendCommand(command, value)
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = HtmlReplicaColors.Primary),
                    ) { Text("开始重配", fontWeight = FontWeight.SemiBold) }
                }
            }
        }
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
    /** 拖动结束（或点击档位）才回调；用于“只发一次 BLE 命令”，避免拖动时每帧写命令把队列堵死。 */
    onSelectFinished: ((Int) -> Unit)? = null,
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
        onSelect = onSelect,
        onSelectFinished = onSelectFinished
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

