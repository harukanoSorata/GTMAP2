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
import androidx.compose.material.icons.filled.DirectionsBike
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
import androidx.compose.ui.platform.LocalLifecycleOwner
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
internal fun AdvancedOptionsScreenReplica(
    darkMode: Boolean,
    sessionRunning: Boolean,
    castEnabled: Boolean,
    sessionStats: ScreencastStats,
    factoryDebugModeEnabled: Boolean,
    onFactoryDebugModeChange: (Boolean) -> Unit,
    bikeLockCommunicationLogsEnabled: Boolean,
    onBikeLockCommunicationLogsChange: (Boolean) -> Unit,
    devSimEnabled: Boolean,
    onDevSimEnabledChange: (Boolean) -> Unit,
    showGpsInfo: Boolean,
    onShowGpsInfoChange: (Boolean) -> Unit,
    castJpegQuality: Int,
    onCastJpegQualityChange: (Int) -> Unit,
    castResolutionPercent: Int,
    onCastResolutionPercentChange: (Int) -> Unit,
    castGrayscale: Boolean,
    onCastGrayscaleChange: (Boolean) -> Unit,
    castTransport: TransportMode,
    onCastTransportChange: (TransportMode) -> Unit,
    castRoiEnabled: Boolean,
    onCastRoiEnabledChange: (Boolean) -> Unit,
    castRoiBlockW: Int,
    castRoiBlockH: Int,
    onCastRoiBlockChange: (Int, Int) -> Unit,
    castPosterizeStep: Int,
    onCastPosterizeStepChange: (Int) -> Unit,
    castContrastPercent: Int,
    onCastContrastPercentChange: (Int) -> Unit,
    castSaturationPercent: Int,
    onCastSaturationPercentChange: (Int) -> Unit,
    castSharpenPercent: Int,
    onCastSharpenPercentChange: (Int) -> Unit,
    onBack: () -> Unit,
    onOpenStreamStatus: () -> Unit,
    pairingState: PairingUiState,
    otaUpdateState: OtaUpdateUiState,
    onSelectOtaFile: () -> Unit,
    onUploadOtaFile: () -> Unit
) {
    var showConnectionStatus by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showConnectionStatus) {
        showConnectionStatus = false
    }
    if (showConnectionStatus) {
        ConnectionStatusScreenReplica(
            darkMode = darkMode,
            pairingState = pairingState,
            onBack = { showConnectionStatus = false }
        )
        return
    }

    FullScreenPanel(
        darkMode = darkMode,
        title = "高级选项",
        titleColor = if (darkMode) Color(0xFFF87171) else Color(0xFFDC2626),
        onBack = onBack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            HtmlCard(darkMode = darkMode) {
                SectionTitle(text = "系统运行状态")
                ExpandableLikeRow(
                    darkMode = darkMode,
                    icon = Icons.Default.Wifi,
                    iconTint = Color(0xFF16A34A),
                    title = "联机状态",
                    subtitle = pairingStatusSummary(pairingState),
                    onClick = { showConnectionStatus = true }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 14.dp),
                    color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onOpenStreamStatus() }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LeadingBadge(darkMode = darkMode, icon = Icons.Default.Cast, tint = HtmlReplicaColors.Primary)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp)
                    ) {
                        Text(
                            text = "网络与推流诊断",
                            color = if (darkMode) Color.White else Color(0xFF111827),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = if (sessionRunning) {
                                "推流中 (数据传输活跃) - 点击查看详情"
                            } else if (castEnabled) {
                                "待命 (保持心跳) - 点击查看详情"
                            } else {
                                "未开启投屏 - 点击查看详情"
                            },
                            color = if (sessionRunning) Color(0xFF16A34A) else if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color(0xFF9CA3AF)
                    )
                }
            }

            OtaUpdateCardReplica(
                darkMode = darkMode,
                pairingState = pairingState,
                otaUpdateState = otaUpdateState,
                onSelectOtaFile = onSelectOtaFile,
                onUploadOtaFile = onUploadOtaFile
            )

            HtmlCard(darkMode = darkMode) {
                SectionTitle(text = "控制中心挂载功能")
                SwitchRowReplica(
                    darkMode = darkMode,
                    icon = Icons.Default.Tune,
                    iconTint = Color(0xFFDC2626),
                    title = "工厂调试模式",
                    subtitle = "显示配对调试明细，仅用于工厂和研发排查",
                    checked = factoryDebugModeEnabled,
                    onCheckedChange = onFactoryDebugModeChange
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 14.dp),
                    color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                )
                SwitchRowReplica(
                    darkMode = darkMode,
                    icon = Icons.Default.Description,
                    iconTint = HtmlReplicaColors.Primary,
                    title = "显示蓝牙通信日志",
                    subtitle = "在车控页面显示蓝牙收发记录",
                    checked = bikeLockCommunicationLogsEnabled,
                    onCheckedChange = onBikeLockCommunicationLogsChange
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 14.dp),
                    color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                )
                SwitchRowReplica(
                    darkMode = darkMode,
                    icon = Icons.Default.PlayCircle,
                    iconTint = HtmlReplicaColors.Primary,
                    title = "启用模拟导航",
                    subtitle = "控制界面底部将显示【模拟】按钮",
                    checked = devSimEnabled,
                    onCheckedChange = onDevSimEnabledChange
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 14.dp),
                    color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                )
                SwitchRowReplica(
                    darkMode = darkMode,
                    icon = Icons.Default.MyLocation,
                    iconTint = Color(0xFFEF4444),
                    title = "显示 GPS 信息",
                    subtitle = "悬浮显示经纬度等传感器数据层",
                    checked = showGpsInfo,
                    onCheckedChange = onShowGpsInfoChange
                )
            }

            HtmlCard(darkMode = darkMode) {
                SectionTitle(text = "投屏控制")
                if (SHOW_CAST_TRANSPORT_SETTINGS) {
                    // 封印入口：传输协议切换暂不开放给用户，底层固定走默认 UDP。
                    Text(
                        text = "传输协议",
                        color = if (darkMode) Color.White else Color(0xFF111827),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (castTransport == TransportMode.UDP) {
                            "UDP 37020，实时优先，默认链路"
                        } else {
                            "KCP 37021，可靠有序，可能补旧帧"
                        },
                        color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    ModeSegmentReplica(
                        darkMode = darkMode,
                        leftLabel = "UDP",
                        rightLabel = "KCP",
                        leftSelected = castTransport == TransportMode.UDP,
                        onLeftClick = { onCastTransportChange(TransportMode.UDP) },
                        onRightClick = { onCastTransportChange(TransportMode.KCP) },
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 14.dp),
                        color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                    )
                }
                if (SHOW_CAST_GRAYSCALE_SETTINGS) {
                    // 封印入口：灰度模式暂不开放给用户，默认关闭。
                    SwitchRowReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.Image,
                        iconTint = Color(0xFF6B7280),
                        title = "灰度模式",
                        subtitle = "强制黑白传输，大幅降低带宽",
                        checked = castGrayscale,
                        onCheckedChange = onCastGrayscaleChange
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 14.dp),
                        color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                    )
                }
                SliderSettingReplica(
                    darkMode = darkMode,
                    icon = Icons.Default.Image,
                    iconTint = HtmlReplicaColors.Primary,
                    title = "JPEG 画面压缩质量",
                    subtitle = "调整图像压缩率，平衡画质与传输延迟",
                    valueLabel = "${SettingsStore.normalizeCastJpegQuality(castJpegQuality)}%",
                    value = SettingsStore.normalizeCastJpegQuality(castJpegQuality).toFloat(),
                    valueRange = 0f..SettingsStore.MAX_CAST_JPEG_QUALITY.toFloat(),
                    onValueChange = {
                        onCastJpegQualityChange(SettingsStore.normalizeCastJpegQuality(it.roundToInt()))
                    }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 14.dp),
                    color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                )
                if (SHOW_CAST_RESOLUTION_SETTINGS) {
                    // 封印入口：编码分辨率暂不开放给用户，默认保持 800x480。
                    val encodeWidth = scaledCastDimension(ScreencastProtocol.TARGET_WIDTH, castResolutionPercent)
                    val encodeHeight = scaledCastDimension(ScreencastProtocol.TARGET_HEIGHT, castResolutionPercent)
                    SliderSettingReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.Image,
                        iconTint = Color(0xFF0EA5E9),
                        title = "编码分辨率",
                        subtitle = "投屏仪表会拉伸到800x480，低档位更偏帧率",
                        valueLabel = "$castResolutionPercent% · ${encodeWidth}x${encodeHeight}",
                        value = castResolutionPercent.toFloat(),
                        valueRange = 50f..100f,
                        onValueChange = {
                            onCastResolutionPercentChange(normalizeCastResolutionPercent(it.roundToInt()))
                        }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 14.dp),
                        color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                    )
                }
                if (SHOW_CAST_ROI_SETTINGS) {
                    // 封印入口：ROI 差分模式不再开放给用户，运行层固定走完整帧。
                    SwitchRowReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.GridView,
                        iconTint = Color(0xFF6366F1),
                        title = "差分模式 (ROI)",
                        subtitle = if (castTransport == TransportMode.KCP) {
                            "改变局部刷新颗粒度，越细致占用带宽越高"
                        } else {
                            "UDP 实时链路下发送局部变化块"
                        },
                        checked = castRoiEnabled,
                        onCheckedChange = onCastRoiEnabledChange
                    )
                    RoiPickerReplica(
                        darkMode = darkMode,
                        currentW = castRoiBlockW,
                        currentH = castRoiBlockH,
                        onSelect = onCastRoiBlockChange,
                        modifier = Modifier.padding(top = 16.dp)
                    )
                }
            }

            if (SHOW_CAST_PREPROCESS_SETTINGS) {
                // 封印入口：图像预处理参数默认全部为 0，界面暂不开放。
                HtmlCard(darkMode = darkMode) {
                    SectionTitle(text = "图像预处理参数")
                    SliderSettingReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.Tune,
                        iconTint = Color(0xFF8B5CF6),
                        title = "色调分离步长",
                        subtitle = "减少色彩层级以降低图像数据量",
                        valueLabel = castPosterizeStep.toString(),
                        value = castPosterizeStep.toFloat(),
                        valueRange = 0f..32f,
                        onValueChange = { onCastPosterizeStepChange(it.roundToInt().coerceIn(0, 32)) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 14.dp),
                        color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                    )
                    SliderSettingReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.Tune,
                        iconTint = Color(0xFFEC4899),
                        title = "对比度",
                        subtitle = "调整画面明暗对比，增强仪表盘可读性",
                        valueLabel = "$castContrastPercent%",
                        value = castContrastPercent.toFloat(),
                        valueRange = 0f..220f,
                        onValueChange = { onCastContrastPercentChange(it.roundToInt().coerceIn(0, 220)) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 14.dp),
                        color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                    )
                    SliderSettingReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.Tune,
                        iconTint = Color(0xFF14B8A6),
                        title = "饱和度",
                        subtitle = "调节色彩鲜艳度，适应不同光照环境",
                        valueLabel = "$castSaturationPercent%",
                        value = castSaturationPercent.toFloat(),
                        valueRange = 0f..180f,
                        onValueChange = { onCastSaturationPercentChange(it.roundToInt().coerceIn(0, 180)) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 14.dp),
                        color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                    )
                    SliderSettingReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.Tune,
                        iconTint = Color(0xFFDC2626),
                        title = "锐化",
                        subtitle = "增强图像边缘清晰度，弥补压缩损失",
                        valueLabel = "$castSharpenPercent%",
                        value = castSharpenPercent.toFloat(),
                        valueRange = 0f..100f,
                        onValueChange = { onCastSharpenPercentChange(it.roundToInt().coerceIn(0, 100)) }
                    )
                }
            }

            if (SHOW_EXPERIMENTAL_OPTIONS_CARD) {
                // 封印入口：高级选项下未实装功能暂不展示，避免用户误以为可用。
                ExperimentalOptionsCard(darkMode = darkMode)
            }
        }
    }
}

@Composable
internal fun ZoomSliderReplica(
    darkMode: Boolean,
    zoomLevel: Float,
    onZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val normalizedZoom = zoomLevel.coerceIn(RideNaviSession.MIN_NAVI_ZOOM, RideNaviSession.MAX_NAVI_ZOOM)
    SliderSettingReplica(
        darkMode = darkMode,
        icon = Icons.Default.Map,
        iconTint = HtmlReplicaColors.Primary,
        title = "视距",
        subtitle = "拖动调整副屏导航地图视距",
        valueLabel = String.format("%.1f", normalizedZoom),
        value = normalizedZoom,
        valueRange = RideNaviSession.MIN_NAVI_ZOOM..RideNaviSession.MAX_NAVI_ZOOM,
        steps = RIDE_NAVI_ZOOM_SLIDER_STEPS,
        onValueChange = { value ->
            onZoomChange(
                (value / RideNaviSession.NAVI_ZOOM_STEP).roundToInt() *
                    RideNaviSession.NAVI_ZOOM_STEP
            )
        },
        modifier = modifier
    )
}


private fun normalizeCastResolutionPercent(percent: Int): Int {
    // 只保留 50%~100% 的 10% 步进，避免任意尺寸带来 JPEG/ROI 边界问题。
    return ((percent.coerceIn(50, 100) + 5) / 10) * 10
}

private fun scaledCastDimension(base: Int, percent: Int): Int {
    // ESP32S3 面板固定 800x480；低分辨率只改变 APP 侧 JPEG 编码尺寸。
    val raw = (base * normalizeCastResolutionPercent(percent)) / 100
    return ((raw + 7) / 8) * 8
}

@Composable
private fun DisabledSwitchReplica(darkMode: Boolean) {
    Box(modifier = Modifier.scale(0.95f)) {
        Switch(
            checked = false,
            onCheckedChange = {},
            enabled = false,
            colors = SwitchDefaults.colors(
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = if (darkMode) Color(0xFF374151) else Color(0xFFE5E7EB)
            )
        )
    }
}

@Composable
private fun SwitchRowReplica(
    darkMode: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(
                    text = title,
                    color = if (darkMode) Color.White else Color(0xFF111827),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = subtitle,
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = HtmlReplicaColors.Primary
            )
        )
    }
}

@Composable
private fun SliderSettingReplica(
    darkMode: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    steps: Int = 0,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.padding(start = 10.dp)) {
                    Text(
                        text = title,
                        color = if (darkMode) Color.White else Color(0xFF111827),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = subtitle,
                        color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (darkMode) Color(0xFF0B214A) else Color(0xFFEFF6FF))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = valueLabel,
                    color = HtmlReplicaColors.Primary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = HtmlReplicaColors.Primary,
                activeTrackColor = HtmlReplicaColors.Primary,
                inactiveTrackColor = if (darkMode) Color(0xFF374151) else Color(0xFFD1D5DB)
            ),
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

private const val RIDE_NAVI_ZOOM_SLIDER_STEPS = 63

@Composable
private fun RoiPickerReplica(
    darkMode: Boolean,
    currentW: Int,
    currentH: Int,
    onSelect: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = "当前块大小：${currentW}x${currentH}",
            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
            fontSize = 12.sp
        )
        val options = listOf(
            16 to 16,
            32 to 16,
            48 to 32,
            64 to 32,
            64 to 64,
            96 to 64
        )
        options.chunked(3).forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { (w, h) ->
                    val selected = currentW == w && currentH == h
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (selected) {
                                    if (darkMode) Color(0xFF0B214A) else Color(0xFFEFF6FF)
                                } else {
                                    if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6)
                                }
                            )
                            .clickable { onSelect(w, h) }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${w}x${h}",
                            color = if (selected) HtmlReplicaColors.Primary else if (darkMode) Color(0xFFD1D5DB) else Color(0xFF374151),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExperimentalOptionsCard(darkMode: Boolean) {
    HtmlCard(darkMode = darkMode) {
        listOf(
            "干扰抵抗" to "在复杂无线环境下自动降低帧率并动态增加前向纠错 (FEC) 冗余包",
            "画面降噪" to "使用算法平滑图像噪点，可能会轻微增加设备发热与编码延迟",
            "强制关键帧心跳同步" to "在丢包严重时强制同步全量画面，防止出现长时间的局部花屏",
            "运动矢量的可变刷新率" to "根据画面动态变化幅度自动调整传输帧率，降低功耗节省电量",
            "KCP 协议动态防拥塞" to "使用基于 UDP 的 KCP 协议替换 TCP，有效降低弱网传输延迟"
        ).forEachIndexed { index, (title, subtitle) ->
            DisabledFeatureRowReplica(
                darkMode = darkMode,
                title = title,
                subtitle = subtitle
            )
            if (index != 4) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 14.dp),
                    color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 14.dp),
            color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
        )
        SwitchRowReplica(
            darkMode = darkMode,
            icon = Icons.Default.Speed,
            iconTint = Color(0xFFDC2626),
            title = "发送端超频功能",
            subtitle = "伪装成游戏为部分性能不足的机型临时解除温度与频率限制以获得可用体验",
            checked = false,
            onCheckedChange = {}
        )
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 14.dp),
            color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
        )
        SwitchRowReplica(
            darkMode = darkMode,
            icon = Icons.Default.Cast,
            iconTint = Color(0xFFEAB308),
            title = "强制兼容模式",
            subtitle = "强制开启投屏，利用手机原生录制功能捕获画面并传输",
            checked = false,
            onCheckedChange = {}
        )
    }
}

@Composable
private fun DisabledFeatureRowReplica(
    darkMode: Boolean,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "$title  未实装",
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        DisabledSwitchReplica(darkMode = darkMode)
    }
}
