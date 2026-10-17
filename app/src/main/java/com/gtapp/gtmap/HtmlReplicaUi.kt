/**
 * 旧 HTML 复刻页面的共享 Compose UI 组件。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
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

internal data class AddDeviceBaseline(
    val instrumentIds: Set<String>,
    val bikeLockAddresses: Set<String>,
    val tboxIds: Set<String>,
    val instrumentReady: Boolean
)
enum class RemoteDisplayModeSelection {
    Dashboard,
    Stream,
    Settings,
    Ota,
}
internal data class ArrowListItem(
    val label: String,
    val onClick: (() -> Unit)? = null
)

// 封印：显示模式切换只保留底层遥控能力，不在 APP 界面提供用户入口。
internal const val SHOW_DISPLAY_MODE_SETTINGS = false
// 封印：投屏调试参数暂不开放给用户，避免误操作影响副屏稳定性。
internal const val SHOW_CAST_TRANSPORT_SETTINGS = false
internal const val SHOW_CAST_GRAYSCALE_SETTINGS = false
internal const val SHOW_CAST_RESOLUTION_SETTINGS = false
internal const val SHOW_CAST_ROI_SETTINGS = false
internal const val SHOW_CAST_PREPROCESS_SETTINGS = false
internal const val SHOW_EXPERIMENTAL_OPTIONS_CARD = false

// 临时隐藏“避开限行”占位设置，待功能实装后再恢复入口。
internal const val SHOW_AVOID_RESTRICTION_SETTINGS = false

internal const val USER_AGREEMENT_TEXT = """GTMAP 用户协议

生效日期：2026-06-01

欢迎使用 GTMAP。本协议用于说明你与 GTMAP 之间关于应用使用、设备连接、导航辅助和副屏投屏功能的基本约定。使用本应用即表示你已阅读并同意本协议。

1. 服务内容

GTMAP 提供地图浏览、地点搜索、路线规划、骑行导航辅助、投屏仪表配对、蓝牙配网、手机热点连接、屏幕投送、设备状态查看和相关设置管理功能。

部分功能依赖手机系统能力、第三方地图服务、蓝牙、定位、相机、通知、网络、热点和前台服务。不同手机品牌、系统版本和省电策略可能影响功能表现。

2. 使用要求

你应确保在合法、安全的环境下使用本应用。骑行或驾驶过程中，请遵守交通法规，不要因操作手机或副屏设备影响安全。

你需要保证连接的投屏仪表、二维码、固件和网络环境来自可信来源。因连接未知设备、刷入未知固件或修改高级参数造成的异常，需由操作者自行承担风险。

3. 权限与系统开关

为了完成设备配对、导航和投屏，本应用可能请求相机、定位、蓝牙连接、附近设备、通知和网络相关权限。

如果你拒绝或关闭相关权限，部分功能可能无法使用。例如：

- 关闭相机权限后，无法扫描设备二维码。
- 关闭蓝牙或蓝牙连接权限后，无法向设备下发配网信息。
- 关闭定位权限或定位服务后，地图定位、路线规划或部分热点配网能力可能受限。
- 关闭通知权限后，后台投屏和前台服务稳定性可能受影响。

4. 高级选项与工厂调试

高级选项、工厂调试模式、投屏参数、传输协议和 OTA 上传可能影响设备稳定性。请仅在理解相关风险或工作人员指导下使用。

5. 第三方服务

本应用可能使用高德地图及系统级蓝牙、Wi-Fi、定位、通知、媒体投影等能力。第三方服务可能根据其自身规则处理必要数据，并受其服务条款和隐私规则约束。

6. 免责声明

本应用提供导航辅助和设备连接能力，不承诺在所有道路、网络、手机 ROM、蓝牙环境、投屏仪表固件版本下完全无误或持续可用。

因网络异常、卫星定位漂移、手机省电策略、系统权限限制、第三方服务异常、设备固件问题或用户操作不当造成的中断、延迟、连接失败或显示异常，本应用将在合理范围内提供提示和恢复能力，但不承担超出法律规定范围的责任。

7. 协议更新

我们可能根据功能变化、系统要求或合规要求更新本协议。更新后将在应用内展示新的文本。继续使用本应用表示你接受更新后的协议。

8. 联系与反馈

如你对本协议或应用功能有疑问，可通过应用内意见反馈或项目维护渠道联系我们。"""

internal const val PRIVACY_POLICY_TEXT = """GTMAP 隐私政策

生效日期：2026-06-01

GTMAP 尊重并保护用户隐私。本政策说明应用在提供地图导航、副屏配对和投屏功能时可能涉及的数据类型、使用目的和保护方式。

1. 我们可能处理的信息

为实现应用功能，GTMAP 可能在本机处理以下信息：

- 位置信息：用于地图定位、路线规划、导航状态和副屏导航显示。
- 相机画面：仅用于扫描投屏仪表二维码，不会用于拍照存储。
- 蓝牙设备信息：用于通过 BLE 连接投屏仪表，并写入配网信息。
- 附近设备和网络信息：用于创建手机本地热点、发现投屏仪表、记录设备 IP、端口、MAC 和设备标识。
- 屏幕内容：在你主动开启投屏或副屏导航时，用于编码并发送到已连接设备。
- 设备运行状态：包括配网阶段、投屏状态、帧率、码率、延迟、错误信息和高级调试信息。

2. 信息使用目的

上述信息仅用于：

- 完成设备二维码扫描和蓝牙配网。
- 创建或复用手机本地热点并等待投屏仪表接入。
- 显示设备连接状态和已配对设备。
- 提供地图定位、路线规划和骑行导航辅助。
- 将导航画面或投屏画面发送到已连接副屏设备。
- 诊断连接失败、权限缺失、蓝牙关闭、定位关闭或网络异常。

3. 本地存储

应用可能在本机保存已配对设备信息、投屏参数、导航显示设置、高级选项开关、权限请求记录和用户偏好。

这些信息用于提升下次连接速度和恢复上次设置。卸载应用或清除应用数据通常会删除这些本地记录。

4. 第三方 SDK 与系统服务

应用使用高德地图相关能力提供地图、定位、路线和导航服务。高德地图 SDK 可能按照其隐私规则处理必要信息。

应用还会调用 Android 系统提供的相机、蓝牙、Wi-Fi、定位、通知、媒体投影和前台服务能力。不同手机厂商 ROM 可能展示不同授权界面。

5. 权限说明

- 相机权限：用于扫描设备二维码。
- 定位权限：用于地图定位、路线规划，以及部分安卓版本上的热点配网要求。
- 蓝牙连接权限：用于连接投屏仪表并写入配网信息。
- 附近设备权限：用于发现和连接附近设备。
- 通知权限：用于前台服务和后台投屏提示。
- 网络权限：用于地图服务、局域网发现和投屏传输。

你可以在系统设置中关闭权限。关闭后，相关功能可能无法正常使用。

6. 数据共享

除实现地图导航、系统能力调用、设备连接和法律法规要求外，GTMAP 不会主动向无关第三方出售或共享你的个人信息。

当你开启投屏时，屏幕内容会发送给已连接的副屏设备。请确保设备处于可信环境。

7. 安全保护

应用会尽量减少不必要的数据处理，并优先在本机保存配置和状态。调试信息默认隐藏，仅在你主动开启工厂调试模式时显示。

8. 未成年人保护

未成年人使用本应用应获得监护人同意，并在安全环境下使用导航和设备连接功能。

9. 政策更新

我们可能根据功能变化、系统要求或合规要求更新本政策。更新后的内容将在应用内展示。

10. 联系与反馈

如你对隐私政策或数据处理有疑问，可通过应用内意见反馈或项目维护渠道联系我们。"""

@Composable
internal fun SmallActionChip(
    darkMode: Boolean,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (active) HtmlReplicaColors.Primary else if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6)
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) Color.White else if (darkMode) Color(0xFFD1D5DB) else Color(0xFF4B5563),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}


internal fun settingsAccountTitle(accountState: LocalAccountState): String {
    return if (accountState.loggedIn && accountState.username.isNotBlank()) {
        accountState.username
    } else {
        "未登录"
    }
}

internal fun settingsAccountSubtitle(accountState: LocalAccountState): String {
    return if (accountState.loggedIn && accountState.phone.isNotBlank()) {
        "${maskLocalAccountPhone(accountState.phone)} · 查看账号资料"
    } else {
        "登录或注册账号"
    }
}

internal fun maskLocalAccountPhone(phone: String): String {
    return if (phone.length == 11) {
        "${phone.take(3)}****${phone.takeLast(4)}"
    } else {
        phone.ifBlank { "未设置" }
    }
}

@Composable
internal fun InstrumentRoutePlanningDialog(
    darkMode: Boolean,
    onCancel: () -> Unit
) {
    Dialog(onDismissRequest = {}) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
                .nightSurfaceBorder(darkMode, RoundedCornerShape(20.dp))
                .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(
                color = HtmlReplicaColors.Primary,
                strokeWidth = 3.dp,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = "正在规划路线中",
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                modifier = Modifier.padding(top = 14.dp)
            )
            Text(
                text = "路线规划完成后将自动打开副屏导航控制",
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                textAlign = TextAlign.Center,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
            Button(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp).height(44.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (darkMode) Color(0xFF3F1212) else Color(0xFFFEF2F2),
                    contentColor = Color(0xFFDC2626)
                )
            ) {
                Text("取消", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}

@Composable
internal fun DottedPatternBackdrop(
    darkMode: Boolean,
    dotAlpha: Float,
    spacing: androidx.compose.ui.unit.Dp
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val gap = spacing.toPx()
        val radius = 1.dp.toPx()
        val dotColor = if (darkMode) {
            Color.Black.copy(alpha = dotAlpha)
        } else {
            Color.Black.copy(alpha = dotAlpha)
        }
        var y = gap / 2f
        while (y < size.height) {
            var x = gap / 2f
            while (x < size.width) {
                drawCircle(color = dotColor, radius = radius, center = Offset(x, y))
                x += gap
            }
            y += gap
        }
    }
}

@Composable
internal fun SlideInOverlay(
    visible: Boolean,
    darkMode: Boolean,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
        exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight)
        ) {
            content()
        }
    }
}

@Composable internal fun CenterModal(
    darkMode: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (darkMode) Color(0xB2000000) else Color(0x99000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
        ) {
            content()
        }
    }
}

@Composable
internal fun ModeSegmentReplica(
    darkMode: Boolean,
    leftLabel: String,
    rightLabel: String,
    leftSelected: Boolean,
    onLeftClick: () -> Unit,
    onRightClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6))
            .padding(4.dp)
    ) {
        SegmentButtonReplica(
            darkMode = darkMode,
            selected = leftSelected,
            label = leftLabel,
            modifier = Modifier.weight(1f),
            onClick = onLeftClick
        )
        SegmentButtonReplica(
            darkMode = darkMode,
            selected = !leftSelected,
            label = rightLabel,
            modifier = Modifier.weight(1f),
            onClick = onRightClick
        )
    }
}

@Composable
internal fun RowScope.SegmentButtonReplica(
    darkMode: Boolean,
    selected: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) {
                    if (darkMode) Color(0xFF4B5563) else Color.White
                } else {
                    Color.Transparent
                }
            )
            .clickable { onClick() }
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) {
                if (darkMode) Color.White else Color(0xFF111827)
            } else {
                if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
            },
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}


internal fun pairingStatusSummary(pairingState: PairingUiState): String {
    return when (pairingState.status) {
        PairingStatus.DeviceReady -> pairingState.discoveredIp?.let { "已连接 ($it)" } ?: "已连接"
        PairingStatus.Error -> "异常"
        PairingStatus.Idle -> "未连接"
        PairingStatus.StartingHotspot -> "正在创建热点"
        PairingStatus.ConnectingBluetooth -> "正在连接 BLE"
        PairingStatus.DiscoveringBluetoothService -> "正在发现 BLE 服务"
        PairingStatus.ProvisioningDevice -> "正在下发配网"
        PairingStatus.BluetoothHandover -> "正在交接到 Wi-Fi"
        PairingStatus.WaitingForDevice -> "等待设备接入"
        PairingStatus.LinkUnstable -> "连接不稳定"
        PairingStatus.AutoReconnecting -> "自动重连中"
        else -> "连接中"
    }
}

internal fun pairingDetailRows(pairingState: PairingUiState): List<Pair<String, String>> {
    fun valueOrPending(value: String?): String = value?.takeIf { it.isNotBlank() } ?: "未获取"
    return buildList {
        add("当前阶段" to valueOrPending(pairingState.phaseDetail ?: pairingStatusSummary(pairingState)))
        pairingState.deviceStatusText?.takeIf { it.isNotBlank() }?.let {
            add("设备状态" to it)
        }
        add("投屏仪表固件版本" to valueOrPending(pairingState.deviceFirmwareVersion))
        add("投屏仪表构建号" to (pairingState.deviceFirmwareBuild?.toString() ?: "未获取"))
        add("投屏仪表显示模式" to valueOrPending(deviceDisplayModeText(pairingState.deviceDisplayMode)))
        add("投屏仪表屏幕亮度" to (pairingState.deviceBrightness?.toString() ?: "未获取"))
        add("投屏仪表主题状态" to deviceThemeStatusText(pairingState))
        pairingState.errorDetail?.takeIf { it.isNotBlank() }?.let {
            add("错误原因" to it)
        }
        add("热点名称" to valueOrPending(pairingState.hotspotSsid))
        add("热点密码" to valueOrPending(pairingState.hotspotPassword))
        add("设备标识" to valueOrPending(pairingState.deviceId))
        add("蓝牙地址" to valueOrPending(pairingState.bleMac))
        add("Wi-Fi 地址" to valueOrPending(pairingState.wifiMac))
        val endpoint = pairingState.discoveredIp?.let { "$it:${pairingState.discoveredPort}" }
        add("设备地址" to valueOrPending(endpoint))
    }
}

internal fun deviceDisplayModeText(value: String?): String? {
    val mode = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return when (mode.lowercase()) {
        "dashboard", "cluster" -> "仪表模式"
        "stream", "cast", "screencast" -> "投屏模式"
        "ota" -> "OTA模式"
        "settings", "setting" -> "设置模式"
        else -> mode
    }
}

internal fun deviceThemeStatusText(pairingState: PairingUiState): String {
    val status = pairingState.remoteThemeStatus
    if (status.lastUpdatedAtMillis == 0L) {
        return "未获取"
    }
    val themeText = when (status.theme) {
        RemoteThemeMode.Day -> "白天"
        RemoteThemeMode.Night -> "黑夜"
        RemoteThemeMode.Auto -> "自动"
    }
    val effectiveText = if (status.effectiveNight) "黑夜" else "白天"
    return if (status.theme == RemoteThemeMode.Auto) {
        "$themeText（当前$effectiveText）"
    } else {
        themeText
    }
}

internal fun garageAccountSubtitle(accountState: LocalAccountState): String {
    return if (accountState.loggedIn && accountState.phone.isNotBlank()) {
        maskLocalAccountPhone(accountState.phone)
    } else {
        "登录或注册账号"
    }
}

internal fun String.brandFromProfile(): String? =
    trim().takeIf { it.isNotEmpty() }?.takeWhile { it.isLetter() }?.takeIf { it.isNotEmpty() }

internal fun String.modelCodeFromProfile(): String? = when {
    equals("DW01A", ignoreCase = true) -> "DW01"
    isNotBlank() -> trim()
    else -> null
}

internal fun tboxActionForBikeLockCommand(command: Int, value: Int): String? = when (command) {
    0x21 -> if (value == 0) "lock" else "unlock"
    0x24 -> "powerOn"
    0x23 -> "powerOff"
    0x22 -> "openTrunk"
    0x25 -> "openFuel"
    0x26 -> "openSeat"
    0x27 -> "washMode"
    0x28 -> "openDoor"
    else -> null
}

internal fun buildPreviewGpsOverlay(location: Location?): String {
    location ?: return "LAT: --\nLON: --\nALT: --\nSPD: --"
    val speedKmh = location.speed * 3.6f
    return buildString {
        append("LAT: ").append(String.format(Locale.US, "%.4f", location.latitude))
        append("\nLON: ").append(String.format(Locale.US, "%.4f", location.longitude))
        append("\nALT: ").append(String.format(Locale.US, "%.1f", location.altitude)).append("m")
        append("\nSPD: ").append(String.format(Locale.US, "%.0f", speedKmh)).append("km/h")
    }
}

internal fun buildStreamPoint(
    running: Boolean,
    stats: ScreencastStats
): StreamPoint {
    return if (running) {
        StreamPoint(
            kbps = stats.kbps.coerceAtLeast(0f),
            fps = stats.fps.coerceAtLeast(0f),
            last = stats.avgCopyMs.coerceAtLeast(0f),
            enc = stats.avgEncodeMs.coerceAtLeast(0f),
            send = stats.avgSendMs.coerceAtLeast(0f),
            total = stats.avgTotalMs.coerceAtLeast(0f),
            errors = if (stats.lastError != null) 1 else stats.sendFails
        )
    } else {
        StreamPoint(
            kbps = 5f + Random.nextFloat() * 10f,
            fps = 0.8f + Random.nextFloat() * 0.4f,
            last = 2f + Random.nextFloat() * 1.5f,
            enc = 1f + Random.nextFloat() * 0.6f,
            send = 1f + Random.nextFloat() * 1.1f,
            total = 4f + Random.nextFloat() * 2.4f,
            errors = 0L
        )
    }
}

