/**
 * 车辆控制页与路线加载覆盖层 UI。
 *
 * 边界：Compose/UI feature；业务通过容器/服务注入。
 */
package com.gtapp.gtmap

import com.gtapp.gtmap.ui.component.FullScreenPanel
import com.gtapp.gtmap.ui.component.HtmlCard
import com.gtapp.gtmap.ui.component.LeadingBadge
import com.gtapp.gtmap.ui.component.SectionTitle
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors
import android.location.Location
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.garage.ui.nightSurfaceBorder
import com.gtapp.gtmap.garage.ui.nightSurfaceShadow
import androidx.compose.ui.window.Dialog
import com.gtapp.gtmap.ota.OtaUpdateStage
import com.gtapp.gtmap.ota.OtaUpdateUiState
import com.gtapp.gtmap.device.tbox.connection.internal.TboxStatus
import com.gtapp.gtmap.device.tbox.connection.internal.TboxUiState
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockStatus
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockUiState
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockVehicleCatalog
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockVehicleTemplate
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockSettingDefinition
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockControlDefinition
import com.gtapp.gtmap.garage.vehicle.bikelock.BikeLockBrandPageArgs
import com.gtapp.gtmap.garage.vehicle.bikelock.BikeLockBrandScreen
import com.gtapp.gtmap.garage.vehicle.VehicleNameDialog
import com.gtapp.gtmap.garage.navigation.FormalGarageRoute
import com.gtapp.gtmap.device.instrument.connection.internal.PairingStatus
import com.gtapp.gtmap.device.instrument.connection.internal.PairingUiState
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import com.gtapp.gtmap.screencast.ScreencastStats
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.TransportMode
import com.gtapp.gtmap.update.AppUpdateStage
import com.gtapp.gtmap.update.AppUpdateCoordinator
import com.gtapp.gtmap.update.AppUpdateUiState
import com.gtapp.gtmap.vehicle.data.LegacyVehicleMigration
import com.gtapp.gtmap.vehicle.data.VehicleBindingService
import com.gtapp.gtmap.vehicle.data.VehicleBindingOutcome
import com.gtapp.gtmap.vehicle.data.VehicleBindingException
import com.gtapp.gtmap.vehicle.data.VehicleSyncCoordinator
import com.gtapp.gtmap.vehicle.data.VehicleDatabaseProvider
import com.gtapp.gtmap.vehicle.cloud.CloudVehicleRepository
import com.gtapp.gtmap.vehicle.cloud.CloudSyncState
import com.gtapp.gtmap.vehicle.domain.AddDeviceContext
import com.gtapp.gtmap.vehicle.runtime.AccountScopeResolver
import com.gtapp.gtmap.vehicle.runtime.VehicleSessionScope
import com.gtapp.gtmap.vehicle.runtime.VehicleDeviceActivationCoordinator
import com.gtapp.gtmap.device.tbox.connection.TboxModuleRuntimeAdapter
import com.gtapp.gtmap.device.bikelock.connection.BikeLockConnectionAdapter
import com.gtapp.gtmap.garage.navigation.FormalDeviceModules
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifier
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifierType
import com.gtapp.gtmap.device.tbox.pairing.TboxPairingAdapter
import com.gtapp.gtmap.vehicle.runtime.VehicleAction
import com.gtapp.gtmap.vehicle.runtime.VehicleCommandResult
import com.gtapp.gtmap.vehicle.runtime.VehicleRuntimeRouter
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmLockState
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmPowerState
import com.gtapp.gtmap.vehicle.runtime.bcm.BcmControlRuntimeBridge
import com.gtapp.gtmap.vehicle.ui.GarageViewModel
import com.gtapp.gtmap.garage.GarageScreenReplica
import com.gtapp.gtmap.garage.GarageVehicleUi
import com.gtapp.gtmap.garage.navigation.SystemCapabilityInspector
import com.gtapp.gtmap.garage.garageDisplayName
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ControlScreenReplica(
    modifier: Modifier = Modifier,
    showTopSystemInset: Boolean = true,
    darkMode: Boolean,
    previewImage: ImageBitmap?,
    sessionRunning: Boolean,
    sessionStats: ScreencastStats,
    rideNaviState: RideNaviUiState,
    selectedDestination: SearchResultItem?,
    statusText: String,
    routeOptions: List<RideRouteOption>,
    selectedRouteId: Int?,
    onSelectRoute: (Int) -> Unit,
    onStartNavigation: () -> Unit,
    onSimulateClick: () -> Unit,
    onEndNavigation: () -> Unit,
    onHideNavigationControl: () -> Unit,
    isThreeDimensionalView: Boolean,
    zoomLevel: Float,
    onSetThreeDimensionalView: (Boolean) -> Unit,
    onZoomChange: (Float) -> Unit,
    showAdvancedOptionsEntry: Boolean,
    onOpenAdvancedOptions: () -> Unit,
    showSimulateButton: Boolean,
    showGpsOverlay: Boolean,
    gpsOverlayText: String
) {
    val background = if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight
    val topCard = if (darkMode) Color(0xCC1E1E1E) else Color(0xCCFFFFFF)
    val bottomActionReserve = 96.dp +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val routeDistanceText = rideNaviState.routeDistanceKm?.let { distance ->
        "距离当前位置约 ${"%.1f".format(distance)} 公里"
    } ?: "距离当前位置约 -- 公里"
    val startRunning = rideNaviState.naviStarted && !rideNaviState.isSimulating

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // Keep header, preview and the fixed bottom action bar all
                // inside the visible area; only the middle card scrolls.
                .padding(bottom = bottomActionReserve)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (showTopSystemInset) Modifier.statusBarsPadding() else Modifier)
                    .background(topCard)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onHideNavigationControl
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF4B5563),
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "副屏导航控制",
                        color = if (darkMode) Color.White else Color(0xFF111827),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Text(
                        text = statusText,
                        color = if (startRunning) Color(0xFF10B981) else HtmlReplicaColors.Primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                if (showAdvancedOptionsEntry) {
                    SmallActionChip(
                        darkMode = darkMode,
                        label = "高级",
                        active = false,
                        onClick = onOpenAdvancedOptions
                    )
                } else {
                    Spacer(modifier = Modifier.width(74.dp))
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                HtmlCard(
                    darkMode = darkMode,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedDestination?.name ?: "未选择目的地",
                                color = if (darkMode) Color.White else Color(0xFF111827),
                                fontWeight = FontWeight.Bold,
                                fontSize = 19.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = routeDistanceText,
                                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        Icon(Icons.Default.Navigation, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(28.dp))
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 16.dp),
                        color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                    )
                    Text(
                        text = "路线偏好",
                        color = if (darkMode) Color.White else Color(0xFF1F2937),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        listOf(
                            RideRouteOptionKind.GoodRide,
                            RideRouteOptionKind.SmallRoad,
                            RideRouteOptionKind.AvoidSmallRoad
                        ).forEach { kind ->
                            val option = routeOptions.firstOrNull { it.kind == kind }
                            HtmlRouteCard(
                                darkMode = darkMode,
                                kind = kind,
                                option = option,
                                selected = option != null && option.routeId == selectedRouteId,
                                modifier = Modifier.weight(1f),
                                placeholderText = if (rideNaviState.routeReady) "暂无该路线" else "等待路线",
                                onClick = {
                                    option?.let { onSelectRoute(it.routeId) }
                                }
                            )
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 16.dp),
                        color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                    )
                    Text(
                        text = "视图控制",
                        color = if (darkMode) Color.White else Color(0xFF1F2937),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    ModeSegmentReplica(
                        darkMode = darkMode,
                        leftLabel = "2D",
                        rightLabel = "3D",
                        leftSelected = !isThreeDimensionalView,
                        onLeftClick = { onSetThreeDimensionalView(false) },
                        onRightClick = { onSetThreeDimensionalView(true) },
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    ZoomSliderReplica(
                        darkMode = darkMode,
                        zoomLevel = zoomLevel,
                        onZoomChange = onZoomChange,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }

            // The live preview stays fixed above the action bar and shows the
            // complete 800x480 frame; only the settings card above scrolls.
            PreviewWindowReplica(
                darkMode = darkMode,
                previewImage = previewImage,
                sessionRunning = sessionRunning,
                sessionStats = sessionStats,
                showGpsOverlay = showGpsOverlay,
                gpsOverlayText = gpsOverlayText,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(if (darkMode) Color(0xF21E1E1E) else Color(0xF2FFFFFF))
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onEndNavigation,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (darkMode) Color(0xFF3F1212) else Color(0xFFFEF2F2),
                    contentColor = Color(0xFFEF4444)
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.size(56.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PowerSettingsNew,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
            }

            AnimatedVisibility(visible = showSimulateButton) {
                Button(
                    onClick = onSimulateClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6),
                        contentColor = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF374151)
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .weight(1f)
                        .requiredHeight(56.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircle,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "模拟",
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }

            Button(
                onClick = onStartNavigation,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (startRunning) Color(0xFF10B981) else HtmlReplicaColors.Primary,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .weight(if (showSimulateButton) 1.4f else 1f)
                    .requiredHeight(56.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Navigation,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (startRunning) "导航推流中..." else "开始导航",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun HtmlRouteCard(
    darkMode: Boolean,
    kind: RideRouteOptionKind,
    option: RideRouteOption?,
    selected: Boolean,
    modifier: Modifier = Modifier,
    placeholderText: String,
    onClick: () -> Unit
) {
    val selectedContainer = if (darkMode) Color(0xFF0B214A) else Color(0xFFEFF6FF)
    val container = when {
        selected -> selectedContainer
        darkMode -> HtmlReplicaColors.CardDark
        else -> Color.White
    }
    val iconContainer = if (selected) {
        if (darkMode) Color(0xFF1F2937) else Color.White
    } else {
        if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6)
    }
    val iconTint = if (selected) HtmlReplicaColors.Primary else Color(0xFF6B7280)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(container)
            .nightSurfaceBorder(darkMode, RoundedCornerShape(22.dp))
            .clickable(enabled = option != null) { onClick() }
            .heightIn(min = 116.dp)
            .fillMaxHeight()
    ) {
        if (kind == RideRouteOptionKind.GoodRide) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(bottomStart = 8.dp, topEnd = 14.dp))
                    .background(HtmlReplicaColors.Primary)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "推荐",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 保持三张路线卡的内容基线一致；“推荐”角标悬浮在卡片上，不再挤压正文。
            Spacer(modifier = Modifier.height(16.dp))
            Icon(
                imageVector = when (kind) {
                    RideRouteOptionKind.GoodRide -> Icons.Default.TwoWheeler
                    RideRouteOptionKind.SmallRoad -> Icons.Default.AltRoute
                    RideRouteOptionKind.AvoidSmallRoad -> Icons.Default.Route
                },
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = when (kind) {
                    RideRouteOptionKind.GoodRide -> "推荐路线"
                    RideRouteOptionKind.SmallRoad -> "距离较短"
                    RideRouteOptionKind.AvoidSmallRoad -> "大路优先"
                },
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                text = when {
                    option == null -> placeholderText
                    kind == RideRouteOptionKind.SmallRoad -> "${option.timeMinutes}分钟 (较短)"
                    kind == RideRouteOptionKind.AvoidSmallRoad -> "${option.timeMinutes}分钟 (大路)"
                    else -> "${option.timeMinutes}分钟"
                },
                color = if (selected) HtmlReplicaColors.Primary else Color(0xFF6B7280),
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }

}

@Composable
internal fun RouteLoadingOverlay(darkMode: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (darkMode) Color(0xE6121212) else Color(0xE6FFFFFF)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Route, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(32.dp))
            Text(
                text = "正在规划多条路线...",
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}
