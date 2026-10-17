/**
 * 车库列表、车辆卡片、添加设备与抽屉 UI。
 *
 * 边界：车库 UI/导航；不承载设备协议。
 */
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.gtapp.gtmap.garage

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.gtapp.gtmap.garage.ui.nightSurfaceBorder
import com.gtapp.gtmap.garage.ui.nightSurfaceShadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import com.gtapp.gtmap.vehicle.domain.AddDeviceContext
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.QrCodeScanner

internal data class GarageVehicleUi(
    val id: String,
    val name: String,
    val modelLabel: String,
    val connectionLabel: String,
    val connected: Boolean,
    val bikeLockAddress: String? = null,
    val moduleTypes: Set<VehicleModuleType> = emptySet(),
)

internal fun garageDisplayName(rawName: String): String {
    val displayName = rawName.replaceFirst(Regex("^DEV-", RegexOption.IGNORE_CASE), "").trim()
    return displayName.ifBlank { rawName }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GarageScreenReplica(
    darkMode: Boolean,
    addDeviceOpen: Boolean,
    addDeviceContext: AddDeviceContext = AddDeviceContext.CreateVehicle,
    accountTitle: String,
    accountSubtitle: String,
    vehicles: List<GarageVehicleUi>,
    onOpenUserProfile: () -> Unit,
    onOpenPermissionManager: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenVehicle: (GarageVehicleUi) -> Unit,
    onRenameVehicle: (GarageVehicleUi) -> Unit,
    onDeleteVehicle: (GarageVehicleUi) -> Unit,
    onOpenAddDevice: () -> Unit,
    onCloseAddDevice: () -> Unit,
    onScanDeviceCode: () -> Unit,
    onSearchBluetooth: () -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    remoteThemeMode: RemoteThemeMode,
    remoteThemeEffectiveNight: Boolean,
    onSelectRemoteThemeMode: (RemoteThemeMode) -> Unit
) {
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var actionVehicle by remember { mutableStateOf<GarageVehicleUi?>(null) }
    // Page and card surfaces deliberately differ in tone. Cards stay clean
    // without relying on a shadow, in both themes.
    val background = if (darkMode) Color(0xFF111214) else Color(0xFFF2F4F7)
    val textColor = if (darkMode) Color.White else Color(0xFF111827)

    BackHandler(enabled = drawerOpen && !addDeviceOpen) { drawerOpen = false }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
    ) {
        val deviceFlowOffset by animateDpAsState(
            targetValue = if (addDeviceOpen) -maxWidth else 0.dp,
            animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing),
            label = "garageAddDeviceFlow"
        )
        // Match the reference drawer proportion: the panel occupies about 78%
        // of the viewport while the garage is pushed above it.
        val drawerWidth = maxWidth * 0.78f
        val contentOffset by animateDpAsState(
            targetValue = if (drawerOpen) drawerWidth else 0.dp,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            label = "garageContentOffset"
        )
        val drawerOffset by animateDpAsState(
            targetValue = if (drawerOpen) 0.dp else -drawerWidth,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            label = "garageDrawerOffset"
        )
        val pushedContentShape = RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset(x = maxWidth + deviceFlowOffset)
                .zIndex(0f)
        ) {
            AddDeviceScreen(
                darkMode = darkMode,
                context = addDeviceContext,
                backHandlerEnabled = addDeviceOpen,
                onBack = onCloseAddDevice,
                onScanCode = onScanDeviceCode,
                onSearchBluetooth = onSearchBluetooth
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset(x = deviceFlowOffset)
                .zIndex(20f)
                .graphicsLayer {
                    shape = RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp)
                    clip = true
                    shadowElevation = 0f
                }
                .background(background)
        ) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize()
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .offset(x = contentOffset)
                .zIndex(10f)
                .graphicsLayer {
                    shape = pushedContentShape
                    clip = true
                    shadowElevation = 0f
                }
                .background(background)
                .pointerInput(drawerOpen, addDeviceOpen) {
                    if (!addDeviceOpen) {
                        var dragDistance = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { _, amount -> dragDistance += amount },
                            onDragEnd = {
                                when {
                                    !drawerOpen && dragDistance > 72f -> drawerOpen = true
                                    drawerOpen && dragDistance < -72f -> drawerOpen = false
                                }
                                dragDistance = 0f
                            },
                            onDragCancel = { dragDistance = 0f }
                        )
                    }
                }
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { drawerOpen = true },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = "打开菜单",
                        tint = textColor,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Text(
                    text = "车库",
                    color = textColor,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }

            vehicles.forEach { vehicle ->
                GarageVehicleCard(
                    darkMode = darkMode,
                    vehicle = vehicle,
                    onClick = { onOpenVehicle(vehicle) },
                    onLongClick = { actionVehicle = vehicle }
                )
            }

            GarageAddVehicleCard(
                darkMode = darkMode,
                enabled = !addDeviceOpen,
                onClick = onOpenAddDevice
            )
        }
        }

        AnimatedVisibility(
            visible = drawerOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                // Keep the dim layer below the shifted garage. The garage's own
                // elevation supplies the visible edge shadow without darkening
                // its content.
                .zIndex(1f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset(x = contentOffset)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { drawerOpen = false }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(drawerWidth)
                .align(Alignment.CenterStart)
                .offset(x = drawerOffset)
                // The drawer is the bottom layer. The garage is pushed over it,
                // matching the reference interaction and preserving its shadow.
                .zIndex(0f)
        ) {
            GarageDrawer(
                darkMode = darkMode,
                accountTitle = accountTitle,
                accountSubtitle = accountSubtitle,
                onOpenUserProfile = {
                    drawerOpen = false
                    onOpenUserProfile()
                },
                onOpenPermissionManager = {
                    drawerOpen = false
                    onOpenPermissionManager()
                },
                onOpenSupport = {
                    drawerOpen = false
                    onOpenSupport()
                },
                remoteThemeMode = remoteThemeMode,
                remoteThemeEffectiveNight = remoteThemeEffectiveNight,
                onSelectRemoteThemeMode = onSelectRemoteThemeMode
            )
        }

        actionVehicle?.let { target ->
            GarageVehicleActionsSheet(
                darkMode = darkMode,
                vehicle = target,
                onDismiss = { actionVehicle = null },
                onRename = {
                    actionVehicle = null
                    onRenameVehicle(target)
                },
                onDelete = {
                    actionVehicle = null
                    onDeleteVehicle(target)
                },
            )
        }
        }
    }
}

@Composable
internal fun GarageDrawer(
    darkMode: Boolean,
    accountTitle: String,
    accountSubtitle: String,
    onOpenUserProfile: () -> Unit,
    onOpenPermissionManager: () -> Unit,
    onOpenSupport: () -> Unit,
    remoteThemeMode: RemoteThemeMode,
    remoteThemeEffectiveNight: Boolean,
    onSelectRemoteThemeMode: (RemoteThemeMode) -> Unit
) {
    // Keep the drawer background identical to the garage root surface so the
    // pushed page's rounded corners cannot reveal a mismatched triangle.
    val panel = if (darkMode) GarageColors.SurfaceDark else GarageColors.SurfaceLight
    val text = if (darkMode) Color.White else Color(0xFF111827)
    val secondary = if (darkMode) GarageColors.SubtitleDark else GarageColors.SubtitleLight
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(panel)
    ) {
        val themeSpacer = ((maxHeight - 500.dp) * 0.8f).coerceAtLeast(96.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 26.dp)
                // Leave a little more breathing room above the account header so the
                // drawer content starts lower on tall and compact screens alike.
                .padding(top = 56.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)
        ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (darkMode) Color(0xFF4A4A4A) else Color(0xFFD1D1D1)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Person, contentDescription = null, tint = if (darkMode) Color(0xFFD0D0D0) else Color(0xFF777777), modifier = Modifier.size(46.dp))
            }
            Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                Text(accountTitle, color = text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = accountSubtitle,
                    color = secondary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        androidx.compose.material3.HorizontalDivider(
            modifier = Modifier.padding(top = 24.dp, bottom = 12.dp),
            color = if (darkMode) Color(0xFF374151) else Color(0xFFE5E7EB)
        )

        GarageDrawerRow(Icons.Default.Person, "账号资料", text, onOpenUserProfile, large = true)
        GarageDrawerRow(Icons.Default.Settings, "系统权限管理", text, onOpenPermissionManager, large = true)
        GarageDrawerRow(Icons.Default.Feedback, "联系在线客服", text, onOpenSupport, large = true)

        // Reserve the remaining viewport so the theme control stays at the
        // bottom on tall screens, while still allowing the drawer to scroll.
        Spacer(modifier = Modifier.height(themeSpacer))
        androidx.compose.material3.HorizontalDivider(
            modifier = Modifier.padding(top = 18.dp, bottom = 12.dp),
            color = if (darkMode) Color(0xFF4A4A4A) else Color(0xFFE5E5E5)
        )
        GarageThemeModeSection(
            remoteThemeMode = remoteThemeMode,
            remoteThemeEffectiveNight = remoteThemeEffectiveNight,
            textColor = text,
            secondary = secondary,
            onSelectRemoteThemeMode = onSelectRemoteThemeMode
        )
        }
    }
}

@Composable
private fun GarageThemeModeSection(
    remoteThemeMode: RemoteThemeMode,
    remoteThemeEffectiveNight: Boolean,
    textColor: Color,
    secondary: Color,
    onSelectRemoteThemeMode: (RemoteThemeMode) -> Unit
) {
    val darkMode = remoteThemeEffectiveNight
    val track = if (darkMode) Color(0xFF3A3A3A) else Color(0xFFF0F2F5)
    val selectedBackground = if (darkMode) Color(0xFF666666) else Color.White
    val currentLabel = when (remoteThemeMode) {
        RemoteThemeMode.Day -> "白天"
        RemoteThemeMode.Night -> "黑夜"
        RemoteThemeMode.Auto -> if (remoteThemeEffectiveNight) "黑夜" else "白天"
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Brightness6,
                contentDescription = null,
                tint = secondary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "主题模式",
                color = textColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 7.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = currentLabel,
                color = secondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(track)
                .padding(3.dp)
        ) {
            listOf(
                RemoteThemeMode.Day to "白天",
                RemoteThemeMode.Night to "黑夜",
                RemoteThemeMode.Auto to "自动"
            ).forEach { (mode, label) ->
                val selected = remoteThemeMode == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) selectedBackground else Color.Transparent)
                        .clickable {
                            onSelectRemoteThemeMode(mode)
                        }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) textColor else secondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun GarageDrawerSectionTitle(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(bottom = 5.dp)
    )
}

@Composable
private fun GarageDrawerRow(
    icon: ImageVector,
    title: String,
    secondary: Color,
    onClick: () -> Unit,
    trailing: String? = null,
    large: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (large) 72.dp else 56.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(vertical = if (large) 10.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = secondary, modifier = Modifier.size(if (large) 29.dp else 23.dp))
        Text(
            text = title,
            color = secondary,
            fontSize = if (large) 21.sp else 16.sp,
            fontWeight = if (large) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(start = if (large) 20.dp else 14.dp)
        )
        if (trailing != null) {
            Text(trailing, color = secondary, fontSize = 12.sp, modifier = Modifier.padding(end = 5.dp))
        }
        if (!large) {
            Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = secondary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun GarageDrawerToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    textColor: Color,
    secondary: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = secondary, modifier = Modifier.size(29.dp))
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(title, color = textColor, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = GarageColors.Primary,
                uncheckedThumbColor = secondary,
                uncheckedTrackColor = if (secondary == GarageColors.SubtitleDark) Color(0xFF374151) else Color(0xFFE5E7EB)
            )
        )
    }
}

@Composable
internal fun GarageVehicleActionsSheet(
    darkMode: Boolean,
    vehicle: GarageVehicleUi,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
        ) {
            Text(
                text = vehicle.name,
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 14.dp)
            )
            Text(
                text = "修改名称",
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontSize = 17.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onRename)
                    .padding(vertical = 14.dp)
            )
            Text(
                text = "彻底删除车辆",
                color = Color(0xFFD64545),
                fontSize = 17.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onDelete)
                    .padding(vertical = 14.dp)
            )
        }
    }
}

@Composable
internal fun GarageVehicleCard(
    darkMode: Boolean,
    vehicle: GarageVehicleUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val card = if (darkMode) GarageColors.CardDark else Color.White
    val text = if (darkMode) Color.White else Color(0xFF111827)
    val secondary = if (darkMode) GarageColors.SubtitleDark else GarageColors.SubtitleLight
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 112.dp)
            .nightSurfaceShadow(darkMode, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(card)
            .nightSurfaceBorder(darkMode, RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 20.dp, vertical = 28.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = vehicle.name,
                    color = text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (vehicle.modelLabel.isNotBlank()) {
                    Text(
                        text = "（${vehicle.modelLabel}）",
                        color = GarageColors.Primary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }
            Text(
                text = vehicle.connectionLabel,
                color = if (vehicle.connected) GarageColors.Primary else secondary,
                fontSize = 16.sp,
                modifier = Modifier.padding(top = 9.dp)
            )
        }
        Icon(
            imageVector = Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = secondary,
            modifier = Modifier.size(28.dp)
        )
    }
}

@Composable
internal fun GarageAddVehicleCard(
    darkMode: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val card = if (darkMode) GarageColors.CardDark else Color.White
    val text = if (darkMode) Color.White else Color(0xFF111827)
    val secondary = if (darkMode) GarageColors.SubtitleDark else GarageColors.SubtitleLight
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 112.dp)
            .nightSurfaceShadow(darkMode, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(card)
            .nightSurfaceBorder(darkMode, RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 28.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            tint = GarageColors.Primary,
            modifier = Modifier.size(38.dp)
        )
        Text(
            text = "点击此处开始绑定车辆",
            color = text,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp)
        )
        Icon(
            imageVector = Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = secondary,
            modifier = Modifier.size(28.dp)
        )
    }
}

/** Shared visual tokens for the formal garage flow. */
internal object GarageColors {
    val Primary = Color(0xFF0066FF)
    val PrimaryDark = Color(0xFF0052CC)
    val SurfaceLight = Color(0xFFF2F4F7)
    val SurfaceDark = Color(0xFF111214)
    val CardLight = Color(0xFFFFFFFF)
    val CardDark = Color(0xFF202226)
    val PanelLight = Color(0xFFFFFFFF)
    val PanelDark = Color(0xFF1A1C20)
    val BorderLight = Color(0xFFE5E7EB)
    val BorderDark = Color(0x3DFFFFFF)
    val SubtitleLight = Color(0xFF6B7280)
    val SubtitleDark = Color(0xFF9CA3AF)
}

@Composable
internal fun AddDeviceScreen(
    darkMode: Boolean,
    context: AddDeviceContext = AddDeviceContext.CreateVehicle,
    backHandlerEnabled: Boolean = true,
    onBack: () -> Unit,
    onScanCode: () -> Unit,
    onSearchBluetooth: () -> Unit
) {
    BackHandler(enabled = backHandlerEnabled, onBack = onBack)
    val background = if (darkMode) Color(0xFF111214) else Color(0xFFF2F4F7)
    val titleColor = if (darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (darkMode) Color(0xFFA3A3A3) else Color(0xFF6B7280)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回车库",
                    tint = titleColor,
                    modifier = Modifier.size(27.dp)
                )
            }
            Text(
                text = "添加新设备",
                color = titleColor,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        Text(
            text = "选择您身边的方式配对附近的智能硬件",
            color = subtitleColor,
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 24.dp)
        )

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            AddDeviceOptionCard(
                darkMode = darkMode,
                icon = Icons.Default.QrCodeScanner,
                title = "扫码连接",
                description = "扫描投屏仪表或 TBOX 设备码，完成设备绑定。",
                onClick = onScanCode
            )
            AddDeviceOptionCard(
                darkMode = darkMode,
                icon = Icons.Default.Bluetooth,
                title = "蓝牙搜索",
                description = "开启系统蓝牙，搜索并配对附近的蓝牙车锁。",
                onClick = onSearchBluetooth
            )
        }
    }
}

@Composable
private fun AddDeviceOptionCard(
    darkMode: Boolean,
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    val cardColor = if (darkMode) Color(0xFF202226) else Color.White
    val titleColor = if (darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (darkMode) Color(0xFFA3A3A3) else Color(0xFF6B7280)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 112.dp)
            .nightSurfaceShadow(darkMode, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(cardColor)
            .nightSurfaceBorder(darkMode, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = GarageColors.Primary,
            modifier = Modifier.size(30.dp)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp, end = 12.dp)
        ) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = description,
                color = subtitleColor,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 5.dp)
            )
        }
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = subtitleColor,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
