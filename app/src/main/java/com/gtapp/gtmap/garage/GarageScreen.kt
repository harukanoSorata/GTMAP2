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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GarageVehicleActionsSheet(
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
private fun GarageVehicleCard(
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
private fun GarageAddVehicleCard(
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

