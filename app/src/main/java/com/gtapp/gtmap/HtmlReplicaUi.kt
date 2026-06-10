package com.gtapp.gtmap

import android.location.Location
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Link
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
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
import com.gtapp.gtmap.ota.OtaUpdateStage
import com.gtapp.gtmap.ota.OtaUpdateUiState
import com.gtapp.gtmap.pairing.PairingStatus
import com.gtapp.gtmap.pairing.PairingUiState
import com.gtapp.gtmap.pairing.RememberedPairingDevice
import com.gtapp.gtmap.pairing.RemoteThemeMode
import com.gtapp.gtmap.screencast.ScreencastStats
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.TransportMode
import com.gtapp.gtmap.update.AppUpdateStage
import com.gtapp.gtmap.update.AppUpdateUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.delay

private enum class HtmlReplicaTab {
    Home,
    Settings
}

enum class RemoteDisplayModeSelection {
    Dashboard,
    Stream,
    Settings,
    Ota,
}

private data class StreamPoint(
    val kbps: Float = 0f,
    val fps: Float = 0f,
    val last: Float = 0f,
    val enc: Float = 0f,
    val send: Float = 0f,
    val total: Float = 0f,
    val errors: Long = 0L
)

private data class ArrowListItem(
    val label: String,
    val onClick: (() -> Unit)? = null
)

private enum class SavedPlaceCategory {
    Home,
    Company,
    Frequent
}

private enum class LegalDocumentType(
    val title: String,
    val body: String
) {
    UserAgreement("用户协议", USER_AGREEMENT_TEXT),
    PrivacyPolicy("隐私协议", PRIVACY_POLICY_TEXT)
}

private object HtmlReplicaColors {
    val Primary = Color(0xFF0066FF)
    val PrimaryDark = Color(0xFF0052CC)
    val SurfaceLight = Color(0xFFF3F4F6)
    val SurfaceDark = Color(0xFF121212)
    val CardLight = Color(0xFFFFFFFF)
    val CardDark = Color(0xFF1E1E1E)
    val PanelLight = Color(0xFFF9FAFB)
    val PanelDark = Color(0xFF191919)
    val BorderLight = Color(0xFFE5E7EB)
    val BorderDark = Color(0xFF2A2A2A)
    val SubtitleLight = Color(0xFF6B7280)
    val SubtitleDark = Color(0xFF9CA3AF)
}

// 封印：显示模式切换只保留底层遥控能力，不在 APP 界面提供用户入口。
private const val SHOW_DISPLAY_MODE_SETTINGS = false
// 封印：投屏调试参数暂不开放给用户，避免误操作影响副屏稳定性。
private const val SHOW_CAST_TRANSPORT_SETTINGS = false
private const val SHOW_CAST_GRAYSCALE_SETTINGS = false
private const val SHOW_CAST_RESOLUTION_SETTINGS = false
private const val SHOW_CAST_ROI_SETTINGS = false
private const val SHOW_CAST_PREPROCESS_SETTINGS = false
private const val SHOW_EXPERIMENTAL_OPTIONS_CARD = false

// 临时隐藏“避开限行”占位设置，待功能实装后再恢复入口。
private const val SHOW_AVOID_RESTRICTION_SETTINGS = false

private const val USER_AGREEMENT_TEXT = """GTMAP 用户协议

生效日期：2026-06-01

欢迎使用 GTMAP。本协议用于说明你与 GTMAP 之间关于应用使用、设备连接、导航辅助和副屏投屏功能的基本约定。使用本应用即表示你已阅读并同意本协议。

1. 服务内容

GTMAP 提供地图浏览、地点搜索、路线规划、骑行导航辅助、ESP32 副屏设备配对、蓝牙配网、手机热点连接、屏幕投送、设备状态查看和相关设置管理功能。

部分功能依赖手机系统能力、第三方地图服务、蓝牙、定位、相机、通知、网络、热点和前台服务。不同手机品牌、系统版本和省电策略可能影响功能表现。

2. 使用要求

你应确保在合法、安全的环境下使用本应用。骑行或驾驶过程中，请遵守交通法规，不要因操作手机或副屏设备影响安全。

你需要保证连接的 ESP32 副屏设备、二维码、固件和网络环境来自可信来源。因连接未知设备、刷入未知固件或修改高级参数造成的异常，需由操作者自行承担风险。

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

本应用提供导航辅助和设备连接能力，不承诺在所有道路、网络、手机 ROM、蓝牙环境、ESP32 固件版本下完全无误或持续可用。

因网络异常、卫星定位漂移、手机省电策略、系统权限限制、第三方服务异常、设备固件问题或用户操作不当造成的中断、延迟、连接失败或显示异常，本应用将在合理范围内提供提示和恢复能力，但不承担超出法律规定范围的责任。

7. 协议更新

我们可能根据功能变化、系统要求或合规要求更新本协议。更新后将在应用内展示新的文本。继续使用本应用表示你接受更新后的协议。

8. 联系与反馈

如你对本协议或应用功能有疑问，可通过应用内意见反馈或项目维护渠道联系我们。"""

private const val PRIVACY_POLICY_TEXT = """GTMAP 隐私政策

生效日期：2026-06-01

GTMAP 尊重并保护用户隐私。本政策说明应用在提供地图导航、副屏配对和投屏功能时可能涉及的数据类型、使用目的和保护方式。

1. 我们可能处理的信息

为实现应用功能，GTMAP 可能在本机处理以下信息：

- 位置信息：用于地图定位、路线规划、导航状态和副屏导航显示。
- 相机画面：仅用于扫描 ESP32 设备二维码，不会用于拍照存储。
- 蓝牙设备信息：用于通过 BLE 连接 ESP32，并向设备写入配网信息。
- 附近设备和网络信息：用于创建手机本地热点、发现 ESP32、记录设备 IP、端口、MAC 和设备标识。
- 屏幕内容：在你主动开启投屏或副屏导航时，用于编码并发送到已连接设备。
- 设备运行状态：包括配网阶段、投屏状态、帧率、码率、延迟、错误信息和高级调试信息。

2. 信息使用目的

上述信息仅用于：

- 完成设备二维码扫描和蓝牙配网。
- 创建或复用手机本地热点并等待 ESP32 接入。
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
- 蓝牙连接权限：用于连接 ESP32 并写入配网信息。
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
fun GtHtmlReplicaApp(
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    mapContent: @Composable BoxScope.() -> Unit,
    showPhoneNavigationControl: Boolean,
    previewImage: ImageBitmap?,
    rideNaviState: RideNaviUiState,
    statusText: String,
    routeOptions: List<RideRouteOption>,
    selectedRouteId: Int?,
    searchKeyword: String,
    onSearchKeywordChange: (String) -> Unit,
    searchResults: List<SearchResultItem>,
    searching: Boolean,
    searchError: String?,
    searchPerformed: Boolean,
    selectedDestination: SearchResultItem?,
    onSelectResult: (SearchResultItem) -> Unit,
    onRequestNavigation: () -> Boolean,
    homePlace: SearchResultItem?,
    companyPlaces: List<SearchResultItem>,
    frequentPlaces: List<SearchResultItem>,
    onSaveHomePlace: (SearchResultItem) -> Unit,
    onRemoveHomePlace: () -> Unit,
    onAddCompanyPlace: (SearchResultItem) -> Unit,
    onRemoveCompanyPlace: (SearchResultItem) -> Unit,
    onAddFrequentPlace: (SearchResultItem) -> Unit,
    onRemoveFrequentPlace: (SearchResultItem) -> Unit,
    onSearchSavedPlace: (String, (List<SearchResultItem>) -> Unit, (String) -> Unit) -> Unit,
    onNavigateToSavedPlace: (SearchResultItem) -> Boolean,
    onSelectRoute: (Int) -> Unit,
    onStartNavigation: () -> Unit,
    onSimulateClick: () -> Unit,
    onEndNavigation: () -> Unit,
    navigationSessionAvailable: Boolean,
    onHidePhoneNavigationControl: () -> Unit,
    onReenterPhoneNavigationControl: () -> Unit,
    isThreeDimensionalView: Boolean,
    zoomLevel: Float,
    onSetThreeDimensionalView: (Boolean) -> Unit,
    onZoomChange: (Float) -> Unit,
    lastLocation: Location?,
    showGpsInfo: Boolean,
    onShowGpsInfoChange: (Boolean) -> Unit,
    pairingState: PairingUiState,
    onStartPairingClick: () -> Unit,
    permissionItems: List<ManagedPermissionUiItem>,
    onEnablePermission: (ManagedPermissionType) -> Unit,
    onDisablePermission: (ManagedPermissionType) -> Unit,
    otaUpdateState: OtaUpdateUiState,
    onSelectOtaFile: () -> Unit,
    onUploadOtaFile: () -> Unit,
    advancedOptionsUnlocked: Boolean,
    onUnlockAdvancedOptions: () -> Unit,
    streamModeSelected: Boolean,
    remoteDisplayModeSelection: RemoteDisplayModeSelection,
    remoteThemeMode: RemoteThemeMode,
    remoteThemeEffectiveNight: Boolean,
    onSelectRemoteThemeMode: (RemoteThemeMode) -> Unit,
    onSelectStreamMode: () -> Unit,
    onSelectDashboardMode: () -> Unit,
    onSelectSettingsMode: () -> Unit,
    onSelectOtaMode: () -> Unit,
    castEnabled: Boolean,
    sessionRunning: Boolean,
    sessionStats: ScreencastStats,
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
    appUpdateState: AppUpdateUiState,
    onInstallAppUpdate: () -> Unit,
    appPromptState: AppPromptState?,
    onDismissAppPrompt: () -> Unit,
    onShowPrompt: (AppPromptState) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableStateOf(HtmlReplicaTab.Home) }
    var searchPanelOpen by rememberSaveable { mutableStateOf(false) }
    var showUserProfile by rememberSaveable { mutableStateOf(false) }
    var localAccountState by remember { mutableStateOf(SettingsStore.getLocalAccountState(context)) }
    var activeSavedPlaceCategory by remember { mutableStateOf<SavedPlaceCategory?>(null) }
    var showPermissionManager by rememberSaveable { mutableStateOf(false) }
    var showAdvancedPanel by rememberSaveable { mutableStateOf(false) }
    var showStreamStatus by rememberSaveable { mutableStateOf(false) }
    var showLoginModal by rememberSaveable { mutableStateOf(false) }
    var showAdvancedWarning by rememberSaveable { mutableStateOf(false) }
    var activeLegalDocument by rememberSaveable { mutableStateOf<LegalDocumentType?>(null) }
    var advancedWarningChecked by rememberSaveable { mutableStateOf(false) }
    var advancedCountdown by rememberSaveable { mutableIntStateOf(8) }
    var regionTapCount by rememberSaveable { mutableIntStateOf(0) }
    // 工厂调试模式只控制调试信息显隐，不参与设备配对业务流程。
    var factoryDebugModeEnabled by rememberSaveable { mutableStateOf(false) }
    var devSimEnabled by rememberSaveable { mutableStateOf(false) }
    var routeLoadingVisible by remember { mutableStateOf(false) }
    var routeLoadingStartAt by remember { mutableStateOf(0L) }
    val navigationEnabled = pairingState.status == PairingStatus.DeviceReady

    val hasLocalBackTarget =
        appPromptState != null ||
            showAdvancedWarning ||
            showLoginModal ||
            showStreamStatus ||
            showAdvancedPanel ||
            showPermissionManager ||
            activeLegalDocument != null ||
            activeSavedPlaceCategory != null ||
            showUserProfile ||
            showPhoneNavigationControl ||
            searchPanelOpen ||
            selectedTab != HtmlReplicaTab.Home

    BackHandler(enabled = hasLocalBackTarget) {
        // 手机系统返回键按当前可见层级逐级收起，保持和左上角返回按钮一致的页面语义。
        when {
            appPromptState != null -> onDismissAppPrompt()
            showAdvancedWarning -> showAdvancedWarning = false
            showLoginModal -> showLoginModal = false
            showStreamStatus -> showStreamStatus = false
            showAdvancedPanel -> showAdvancedPanel = false
            showPermissionManager -> showPermissionManager = false
            activeLegalDocument != null -> activeLegalDocument = null
            activeSavedPlaceCategory != null -> activeSavedPlaceCategory = null
            showUserProfile -> showUserProfile = false
            showPhoneNavigationControl -> onHidePhoneNavigationControl()
            searchPanelOpen -> {
                searchPanelOpen = false
                onSearchKeywordChange("")
            }
            selectedTab != HtmlReplicaTab.Home -> selectedTab = HtmlReplicaTab.Home
        }
    }

    val liveStats by rememberUpdatedState(sessionStats)
    val liveRunning by rememberUpdatedState(sessionRunning)
    val streamHistory = remember {
        mutableStateListOf<StreamPoint>().apply {
            repeat(40) { add(StreamPoint()) }
        }
    }

    LaunchedEffect(showPhoneNavigationControl) {
        if (!showPhoneNavigationControl) {
            selectedTab = HtmlReplicaTab.Home
        }
        if (showPhoneNavigationControl) {
            searchPanelOpen = false
            activeSavedPlaceCategory = null
            val elapsed = System.currentTimeMillis() - routeLoadingStartAt
            val remaining = (1200L - elapsed).coerceAtLeast(0L)
            delay(remaining)
            routeLoadingVisible = false
        }
    }

    LaunchedEffect(rideNaviState.routeStatus, rideNaviState.destination) {
        if (rideNaviState.destination == null ||
            rideNaviState.routeStatus == RideNaviRouteStatus.Ready ||
            rideNaviState.routeStatus == RideNaviRouteStatus.Navigating ||
            rideNaviState.routeStatus == RideNaviRouteStatus.Failed
        ) {
            routeLoadingVisible = false
        }
    }

    LaunchedEffect(regionTapCount) {
        if (regionTapCount <= 0) {
            return@LaunchedEffect
        }
        delay(1000L)
        regionTapCount = 0
    }

    LaunchedEffect(showAdvancedWarning) {
        if (!showAdvancedWarning) {
            return@LaunchedEffect
        }
        advancedCountdown = 8
        while (showAdvancedWarning && advancedCountdown > 0) {
            delay(1000L)
            advancedCountdown -= 1
        }
    }

    LaunchedEffect(showStreamStatus) {
        if (!showStreamStatus) {
            return@LaunchedEffect
        }
        while (true) {
            delay(500L)
            if (streamHistory.isNotEmpty()) {
                streamHistory.removeAt(0)
            }
            streamHistory += buildStreamPoint(
                running = liveRunning,
                stats = liveStats
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight)
    ) {
        when (selectedTab) {
            HtmlReplicaTab.Home -> {
                HomeScreenReplica(
                    darkMode = darkMode,
                    mapContent = mapContent,
                    searchPanelOpen = searchPanelOpen,
                    onOpenSearch = {
                        if (navigationEnabled) {
                            searchPanelOpen = true
                        } else {
                            onShowPrompt(
                                AppPromptState(
                                    title = "请先连接设备",
                                    message = context.getString(R.string.cast_mode_requires_device),
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "去设置",
                                    dismissLabel = "稍后",
                                    onConfirm = { selectedTab = HtmlReplicaTab.Settings }
                                )
                            )
                        }
                    },
                    onCloseSearch = {
                        searchPanelOpen = false
                        onSearchKeywordChange("")
                    },
                    searchKeyword = searchKeyword,
                    onSearchKeywordChange = onSearchKeywordChange,
                    searchResults = searchResults,
                    searching = searching,
                    searchError = searchError,
                    searchPerformed = searchPerformed,
                    selectedDestination = selectedDestination,
                    onSelectResult = onSelectResult,
                    onRequestNavigation = {
                        if (navigationEnabled) {
                            routeLoadingStartAt = System.currentTimeMillis()
                            routeLoadingVisible = true
                            if (!onRequestNavigation()) {
                                routeLoadingVisible = false
                            }
                        } else {
                            searchPanelOpen = false
                            routeLoadingVisible = false
                            onShowPrompt(
                                AppPromptState(
                                    title = "请先连接设备",
                                    message = context.getString(R.string.cast_mode_requires_device),
                                    tone = AppPromptTone.Warning,
                                    confirmLabel = "去设置",
                                    dismissLabel = "稍后",
                                    onConfirm = { selectedTab = HtmlReplicaTab.Settings }
                                )
                            )
                        }
                    },
                    homePlace = homePlace,
                    companyPlaces = companyPlaces,
                    frequentPlaces = frequentPlaces,
                    onOpenHome = { activeSavedPlaceCategory = SavedPlaceCategory.Home },
                    onOpenCompany = { activeSavedPlaceCategory = SavedPlaceCategory.Company },
                    onOpenFrequent = { activeSavedPlaceCategory = SavedPlaceCategory.Frequent },
                    navigationSessionAvailable = navigationSessionAvailable,
                    onReenterNavigation = onReenterPhoneNavigationControl,
                    pairingState = pairingState,
                    showBottomNav = !showPhoneNavigationControl && !searchPanelOpen
                )
            }

            HtmlReplicaTab.Settings -> {
                SettingsScreenReplica(
                    darkMode = darkMode,
                    onDarkModeChange = onDarkModeChange,
                    pairingState = pairingState,
                    onStartPairingClick = onStartPairingClick,
                    streamModeSelected = streamModeSelected,
                    remoteDisplayModeSelection = remoteDisplayModeSelection,
                    remoteThemeMode = remoteThemeMode,
                    remoteThemeEffectiveNight = remoteThemeEffectiveNight,
                    onSelectRemoteThemeMode = onSelectRemoteThemeMode,
                    onSelectStreamMode = onSelectStreamMode,
                    onSelectDashboardMode = onSelectDashboardMode,
                    onSelectSettingsMode = onSelectSettingsMode,
                    onSelectOtaMode = onSelectOtaMode,
                    accountState = localAccountState,
                    onOpenUserProfile = { showUserProfile = true },
                    appUpdateState = appUpdateState,
                    onInstallAppUpdate = onInstallAppUpdate,
                    showPairingDebugDetails = factoryDebugModeEnabled,
                    advancedUnlocked = advancedOptionsUnlocked,
                    onOpenAdvancedOptions = { showAdvancedPanel = true }
                )
            }
        }

        AnimatedVisibility(
            visible = !showPhoneNavigationControl && !searchPanelOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            HtmlBottomBar(
                darkMode = darkMode,
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it }
            )
        }

        AnimatedVisibility(
            visible = showPhoneNavigationControl,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            ControlScreenReplica(
                darkMode = darkMode,
                previewImage = previewImage,
                rideNaviState = rideNaviState,
                selectedDestination = selectedDestination,
                statusText = statusText,
                routeOptions = routeOptions,
                selectedRouteId = selectedRouteId,
                onSelectRoute = onSelectRoute,
                onStartNavigation = onStartNavigation,
                onSimulateClick = onSimulateClick,
                onEndNavigation = onEndNavigation,
                onHideNavigationControl = onHidePhoneNavigationControl,
                isThreeDimensionalView = isThreeDimensionalView,
                zoomLevel = zoomLevel,
                onSetThreeDimensionalView = onSetThreeDimensionalView,
                onZoomChange = onZoomChange,
                showAdvancedOptionsEntry = advancedOptionsUnlocked,
                onOpenAdvancedOptions = { showAdvancedPanel = true },
                showSimulateButton = devSimEnabled,
                showGpsOverlay = showGpsInfo,
                gpsOverlayText = buildPreviewGpsOverlay(lastLocation)
            )
        }

        SlideInOverlay(
            visible = showUserProfile,
            darkMode = darkMode
        ) {
            UserProfileScreenReplica(
                darkMode = darkMode,
                onBack = { showUserProfile = false },
                accountState = localAccountState,
                onOpenLogin = { showLoginModal = true },
                onLogout = {
                    localAccountState = SettingsStore.logoutLocalAccount(context)
                },
                onOpenPermissionManager = { showPermissionManager = true },
                onOpenLegalDocument = { activeLegalDocument = it },
                onRegionClicked = {
                        regionTapCount += 1
                        if (regionTapCount >= 8) {
                            regionTapCount = 0
                            if (advancedOptionsUnlocked) {
                                showAdvancedPanel = true
                            } else {
                                advancedWarningChecked = false
                            showAdvancedWarning = true
                        }
                    }
                }
            )
        }

        SlideInOverlay(
            visible = activeSavedPlaceCategory != null,
            darkMode = darkMode
        ) {
            SavedPlacesScreenReplica(
                darkMode = darkMode,
                category = activeSavedPlaceCategory ?: SavedPlaceCategory.Home,
                homePlace = homePlace,
                companyPlaces = companyPlaces,
                frequentPlaces = frequentPlaces,
                onBack = { activeSavedPlaceCategory = null },
                onSaveHomePlace = onSaveHomePlace,
                onRemoveHomePlace = onRemoveHomePlace,
                onAddCompanyPlace = onAddCompanyPlace,
                onRemoveCompanyPlace = onRemoveCompanyPlace,
                onAddFrequentPlace = onAddFrequentPlace,
                onRemoveFrequentPlace = onRemoveFrequentPlace,
                onSearchPlace = onSearchSavedPlace,
                onNavigateToSavedPlace = { destination ->
                    if (navigationEnabled) {
                        activeSavedPlaceCategory = null
                        routeLoadingStartAt = System.currentTimeMillis()
                        routeLoadingVisible = true
                        if (!onNavigateToSavedPlace(destination)) {
                            routeLoadingVisible = false
                        }
                    } else {
                        onShowPrompt(
                            AppPromptState(
                                title = "请先连接设备",
                                message = context.getString(R.string.cast_mode_requires_device),
                                tone = AppPromptTone.Warning,
                                confirmLabel = "去设置",
                                dismissLabel = "稍后",
                                onConfirm = {
                                    activeSavedPlaceCategory = null
                                    selectedTab = HtmlReplicaTab.Settings
                                }
                            )
                        )
                    }
                }
            )
        }

        SlideInOverlay(
            visible = activeLegalDocument != null,
            darkMode = darkMode
        ) {
            LegalDocumentScreenReplica(
                darkMode = darkMode,
                document = activeLegalDocument ?: LegalDocumentType.UserAgreement,
                onBack = { activeLegalDocument = null }
            )
        }

        SlideInOverlay(
            visible = showPermissionManager,
            darkMode = darkMode
        ) {
            PermissionManagerScreenReplica(
                darkMode = darkMode,
                items = permissionItems,
                onBack = { showPermissionManager = false },
                onEnablePermission = onEnablePermission,
                onDisablePermission = onDisablePermission
            )
        }

        SlideInOverlay(
            visible = showAdvancedPanel,
            darkMode = darkMode
        ) {
            AdvancedOptionsScreenReplica(
                darkMode = darkMode,
                sessionRunning = sessionRunning,
                castEnabled = castEnabled,
                sessionStats = sessionStats,
                factoryDebugModeEnabled = factoryDebugModeEnabled,
                onFactoryDebugModeChange = { factoryDebugModeEnabled = it },
                devSimEnabled = devSimEnabled,
                onDevSimEnabledChange = { devSimEnabled = it },
                showGpsInfo = showGpsInfo,
                onShowGpsInfoChange = onShowGpsInfoChange,
                castJpegQuality = castJpegQuality,
                onCastJpegQualityChange = onCastJpegQualityChange,
                castResolutionPercent = castResolutionPercent,
                onCastResolutionPercentChange = onCastResolutionPercentChange,
                castGrayscale = castGrayscale,
                onCastGrayscaleChange = onCastGrayscaleChange,
                castTransport = castTransport,
                onCastTransportChange = onCastTransportChange,
                castRoiEnabled = castRoiEnabled,
                onCastRoiEnabledChange = onCastRoiEnabledChange,
                castRoiBlockW = castRoiBlockW,
                castRoiBlockH = castRoiBlockH,
                onCastRoiBlockChange = onCastRoiBlockChange,
                castPosterizeStep = castPosterizeStep,
                onCastPosterizeStepChange = onCastPosterizeStepChange,
                castContrastPercent = castContrastPercent,
                onCastContrastPercentChange = onCastContrastPercentChange,
                castSaturationPercent = castSaturationPercent,
                onCastSaturationPercentChange = onCastSaturationPercentChange,
                castSharpenPercent = castSharpenPercent,
                onCastSharpenPercentChange = onCastSharpenPercentChange,
                onBack = { showAdvancedPanel = false },
                onOpenStreamStatus = { showStreamStatus = true },
                pairingState = pairingState,
                otaUpdateState = otaUpdateState,
                onSelectOtaFile = onSelectOtaFile,
                onUploadOtaFile = onUploadOtaFile
            )
        }

        SlideInOverlay(
            visible = showStreamStatus,
            darkMode = darkMode
        ) {
            StreamStatusScreenReplica(
                darkMode = darkMode,
                sessionRunning = sessionRunning,
                sessionStats = sessionStats,
                streamHistory = streamHistory.toList(),
                onBack = { showStreamStatus = false }
            )
        }

        if (routeLoadingVisible) {
            RouteLoadingOverlay(darkMode = darkMode)
        }

        if (showLoginModal) {
            CenterModal(
                darkMode = darkMode,
                onDismiss = { showLoginModal = false }
            ) {
                LoginModalReplica(
                    darkMode = darkMode,
                    initialPhone = localAccountState.phone,
                    onClose = { showLoginModal = false },
                    onLogin = { phone, password ->
                        val result = SettingsStore.loginLocalAccount(context, phone, password)
                        localAccountState = result.account
                        if (result.success) {
                            showLoginModal = false
                            null
                        } else {
                            result.message
                        }
                    },
                    onRegister = { phone, password, confirmPassword ->
                        if (password != confirmPassword) {
                            "两次输入的密码不一致"
                        } else {
                            val result = SettingsStore.registerLocalAccount(context, phone, password)
                            localAccountState = result.account
                            if (result.success) {
                                showLoginModal = false
                                null
                            } else {
                                result.message
                            }
                        }
                    }
                )
            }
        }

        if (showAdvancedWarning) {
            CenterModal(
                darkMode = darkMode,
                onDismiss = { showAdvancedWarning = false }
            ) {
                AdvancedWarningModalReplica(
                    darkMode = darkMode,
                    countdown = advancedCountdown,
                    checked = advancedWarningChecked,
                    onCheckedChange = { advancedWarningChecked = it },
                    onCancel = { showAdvancedWarning = false },
                    onConfirm = {
                        onUnlockAdvancedOptions()
                        showAdvancedWarning = false
                        showAdvancedPanel = true
                    }
                )
            }
        }

        AppPromptHost(
            state = appPromptState,
            darkMode = darkMode,
            onClear = onDismissAppPrompt
        )
    }
}

@Composable
private fun HomeScreenReplica(
    darkMode: Boolean,
    mapContent: @Composable BoxScope.() -> Unit,
    searchPanelOpen: Boolean,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    searchKeyword: String,
    onSearchKeywordChange: (String) -> Unit,
    searchResults: List<SearchResultItem>,
    searching: Boolean,
    searchError: String?,
    searchPerformed: Boolean,
    selectedDestination: SearchResultItem?,
    onSelectResult: (SearchResultItem) -> Unit,
    onRequestNavigation: () -> Unit,
    homePlace: SearchResultItem?,
    companyPlaces: List<SearchResultItem>,
    frequentPlaces: List<SearchResultItem>,
    onOpenHome: () -> Unit,
    onOpenCompany: () -> Unit,
    onOpenFrequent: () -> Unit,
    navigationSessionAvailable: Boolean,
    onReenterNavigation: () -> Unit,
    pairingState: PairingUiState,
    showBottomNav: Boolean
) {
    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            mapContent()
            if (!searchPanelOpen) {
                TopSearchBarReplica(
                    darkMode = darkMode,
                    onOpenSearch = onOpenSearch
                )
            }
        }

        AnimatedVisibility(
            visible = !searchPanelOpen,
            enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            IdlePanelReplica(
                darkMode = darkMode,
                homePlace = homePlace,
                companyPlaces = companyPlaces,
                frequentPlaces = frequentPlaces,
                onOpenHome = onOpenHome,
                onOpenCompany = onOpenCompany,
                onOpenFrequent = onOpenFrequent,
                navigationSessionAvailable = navigationSessionAvailable,
                onReenterNavigation = onReenterNavigation,
                pairingState = pairingState,
                showBottomNav = showBottomNav
            )
        }

        AnimatedVisibility(
            visible = searchPanelOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            SearchPanelReplica(
                darkMode = darkMode,
                searchKeyword = searchKeyword,
                onSearchKeywordChange = onSearchKeywordChange,
                searchResults = searchResults,
                searching = searching,
                searchError = searchError,
                searchPerformed = searchPerformed,
                selectedDestination = selectedDestination,
                onSelectResult = onSelectResult,
                onRequestNavigation = onRequestNavigation,
                onClose = onCloseSearch
            )
        }
    }
}

@Composable
private fun TopSearchBarReplica(
    darkMode: Boolean,
    onOpenSearch: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (darkMode) 0.dp else 12.dp,
                    shape = RoundedCornerShape(24.dp)
                )
                .clip(RoundedCornerShape(24.dp))
                .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
                .border(
                    width = 1.dp,
                    color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6),
                    shape = RoundedCornerShape(24.dp)
                )
                .clickable { onOpenSearch() }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = Color(0xFF9CA3AF),
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "搜地点、找路线",
                color = Color(0xFF9CA3AF),
                fontSize = 16.sp,
                modifier = Modifier.padding(start = 12.dp)
            )
        }
    }
}

@Composable
private fun IdlePanelReplica(
    darkMode: Boolean,
    homePlace: SearchResultItem?,
    companyPlaces: List<SearchResultItem>,
    frequentPlaces: List<SearchResultItem>,
    onOpenHome: () -> Unit,
    onOpenCompany: () -> Unit,
    onOpenFrequent: () -> Unit,
    navigationSessionAvailable: Boolean,
    onReenterNavigation: () -> Unit,
    pairingState: PairingUiState,
    showBottomNav: Boolean
) {
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val connected = pairingState.status == PairingStatus.DeviceReady
    val cardColor = if (darkMode) HtmlReplicaColors.PanelDark else HtmlReplicaColors.PanelLight
    val borderColor = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
    val panelOffset = if (showBottomNav) 82.dp + bottomInset else 0.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = panelOffset)
            .shadow(
                elevation = if (darkMode) 0.dp else 18.dp,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            )
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(cardColor)
            .border(
                width = 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            )
            .padding(bottom = 20.dp)
    ) {
        Box(
            modifier = Modifier
                .padding(top = 12.dp)
                .align(Alignment.CenterHorizontally)
                .size(width = 48.dp, height = 6.dp)
                .clip(CircleShape)
                .background(if (darkMode) Color(0xFF374151) else Color(0xFFD1D5DB))
        )
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "您要去哪里？",
                        color = if (darkMode) Color.White else Color(0xFF111827),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Text(
                        text = if (connected) "设备已连接，等待指令" else "设备未连接，等待配对",
                        color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (darkMode) Color(0xFF0B214A) else Color(0xFFEFF6FF))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Navigation,
                            contentDescription = null,
                            tint = HtmlReplicaColors.Primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (connected) "待命" else "未连接",
                            color = HtmlReplicaColors.Primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                    AnimatedVisibility(visible = navigationSessionAvailable) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (darkMode) Color(0xFF1F2937) else Color.White)
                                .border(
                                    width = 1.dp,
                                    color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFE5E7EB),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onReenterNavigation() }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cast,
                                contentDescription = null,
                                tint = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF374151),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "重新进入",
                                color = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF374151),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.HomeShortcutCard(
    darkMode: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    background: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .shadow(
                elevation = if (darkMode) 0.dp else 2.dp,
                shape = RoundedCornerShape(18.dp)
            )
            .clip(RoundedCornerShape(18.dp))
            .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
            .border(
                width = 1.dp,
                color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6),
                shape = RoundedCornerShape(18.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(background)
                .padding(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = title,
            color = if (darkMode) Color(0xFFE5E7EB) else Color(0xFF1F2937),
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 8.dp)
        )
        Text(
            text = subtitle,
            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp, start = 8.dp, end = 8.dp)
        )
    }
}

@Composable
private fun SearchPanelReplica(
    darkMode: Boolean,
    searchKeyword: String,
    onSearchKeywordChange: (String) -> Unit,
    searchResults: List<SearchResultItem>,
    searching: Boolean,
    searchError: String?,
    searchPerformed: Boolean,
    selectedDestination: SearchResultItem?,
    onSelectResult: (SearchResultItem) -> Unit,
    onRequestNavigation: () -> Unit,
    onClose: () -> Unit
) {
    val background = if (darkMode) HtmlReplicaColors.SurfaceDark else Color.White
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.ArrowBack,
                    contentDescription = null,
                    tint = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF4B5563)
                )
            }
            SearchInputReplica(
                darkMode = darkMode,
                value = searchKeyword,
                onValueChange = onSearchKeywordChange,
                modifier = Modifier.weight(1f)
            )
            val navEnabled = selectedDestination != null
            Button(
                onClick = onRequestNavigation,
                enabled = navEnabled,
                colors = ButtonDefaults.buttonColors(
                    containerColor = HtmlReplicaColors.Primary,
                    disabledContainerColor = Color(0xFFBFDBFE),
                    contentColor = Color.White,
                    disabledContentColor = Color.White
                ),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier.padding(start = 12.dp)
            ) {
                Text(text = "导航", fontWeight = FontWeight.Bold)
            }
        }

        when {
            searching -> {
                SearchStateReplica(
                    darkMode = darkMode,
                    title = "正在搜索...",
                    subtitle = "请稍候，马上为你整理候选地点"
                )
            }

            searchError != null -> {
                SearchStateReplica(
                    darkMode = darkMode,
                    title = "搜索失败",
                    subtitle = searchError
                )
            }

            searchPerformed && searchResults.isEmpty() -> {
                SearchStateReplica(
                    darkMode = darkMode,
                    title = "没有找到结果",
                    subtitle = "试试更完整的地点名称或附近地标"
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    items(searchResults) { item ->
                        SearchResultItemReplica(
                            darkMode = darkMode,
                            item = item,
                            selected = item == selectedDestination,
                            onClick = { onSelectResult(item) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchInputReplica(
    darkMode: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(
            color = if (darkMode) Color.White else Color(0xFF111827),
            fontSize = 14.sp,
            lineHeight = 20.sp
        ),
        cursorBrush = SolidColor(if (darkMode) Color(0xFFE5E7EB) else Color(0xFF111827)),
        modifier = modifier,
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6))
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = Color(0xFF9CA3AF),
                    modifier = Modifier.size(18.dp)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 10.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (value.isBlank()) {
                        Text(
                            text = "输入目的地",
                            color = Color(0xFF9CA3AF),
                            fontSize = 14.sp
                        )
                    }
                    innerTextField()
                }
                if (value.isNotBlank()) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        tint = Color(0xFF9CA3AF),
                        modifier = Modifier
                            .size(16.dp)
                            .clickable {
                                onValueChange("")
                            }
                    )
                }
            }
        }
    )
}

@Composable
private fun SearchResultItemReplica(
    darkMode: Boolean,
    item: SearchResultItem,
    selected: Boolean,
    onClick: () -> Unit
) {
    val selectedBackground = if (selected) {
        if (darkMode) Color(0x220066FF) else Color(0xFFEFF6FF)
    } else {
        Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(selectedBackground)
            .clickable { onClick() }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(
                    if (selected) {
                        if (darkMode) Color(0xFF0B214A) else Color(0xFFEFF6FF)
                    } else if (darkMode) {
                        Color(0xFF1F2937)
                    } else {
                        Color(0xFFF3F4F6)
                    }
                )
                .padding(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Place,
                contentDescription = null,
                tint = if (selected) HtmlReplicaColors.Primary else Color(0xFF6B7280),
                modifier = Modifier.size(20.dp)
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 4.dp)
        ) {
            Text(
                text = item.name,
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = item.address,
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
            HorizontalDivider(
                modifier = Modifier.padding(top = 12.dp),
                color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
            )
        }
    }
}

@Composable
private fun SavedPlaceItemReplica(
    darkMode: Boolean,
    item: SearchResultItem,
    navLabel: String,
    onNavigate: () -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6))
                .padding(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Place,
                contentDescription = null,
                tint = HtmlReplicaColors.Primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 12.dp)
        ) {
            Text(
                text = item.name,
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.address.ifBlank { "无详细地址" },
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        SmallActionChip(
            darkMode = darkMode,
            label = navLabel,
            active = true,
            onClick = onNavigate
        )
        SmallActionChip(
            darkMode = darkMode,
            label = "删除",
            active = false,
            modifier = Modifier.padding(start = 8.dp),
            onClick = onRemove
        )
    }
}

@Composable
private fun SmallActionChip(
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

@Composable
private fun CompactStateReplica(
    darkMode: Boolean,
    title: String,
    subtitle: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.Map,
            contentDescription = null,
            tint = Color(0xFF9CA3AF),
            modifier = Modifier.size(32.dp)
        )
        Text(
            text = title,
            color = if (darkMode) Color.White else Color(0xFF1F2937),
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            modifier = Modifier.padding(top = 14.dp)
        )
        Text(
            text = subtitle,
            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun SearchStateReplica(
    darkMode: Boolean,
    title: String,
    subtitle: String
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Map,
            contentDescription = null,
            tint = Color(0xFF9CA3AF),
            modifier = Modifier.size(42.dp)
        )
        Text(
            text = title,
            color = if (darkMode) Color.White else Color(0xFF1F2937),
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            modifier = Modifier.padding(top = 16.dp)
        )
        Text(
            text = subtitle,
            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun ControlScreenReplica(
    darkMode: Boolean,
    previewImage: ImageBitmap?,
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
    val routeDistanceText = rideNaviState.routeDistanceKm?.let { distance ->
        "距离当前位置约 ${"%.1f".format(distance)} 公里"
    } ?: "距离当前位置约 -- 公里"
    val startRunning = rideNaviState.naviStarted && !rideNaviState.isSimulating

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .background(topCard)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onHideNavigationControl) {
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
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 116.dp)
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
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (darkMode) Color(0xFF0B214A) else Color(0xFFEFF6FF))
                                .padding(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Navigation,
                                contentDescription = null,
                                tint = HtmlReplicaColors.Primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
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

                PreviewWindowReplica(
                    darkMode = darkMode,
                    previewImage = previewImage,
                    showGpsOverlay = showGpsOverlay,
                    gpsOverlayText = gpsOverlayText,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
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
    val border = if (selected) HtmlReplicaColors.Primary else Color.Transparent
    val iconContainer = if (selected) {
        if (darkMode) Color(0xFF1F2937) else Color.White
    } else {
        if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6)
    }
    val iconTint = if (selected) HtmlReplicaColors.Primary else Color(0xFF6B7280)
    Box(
        modifier = modifier
            .shadow(
                elevation = if (darkMode) 0.dp else 2.dp,
                shape = RoundedCornerShape(22.dp)
            )
            .clip(RoundedCornerShape(22.dp))
            .background(container)
            .border(2.dp, border, RoundedCornerShape(22.dp))
            .clickable(enabled = option != null) { onClick() }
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
            Spacer(modifier = Modifier.height(if (kind == RideRouteOptionKind.GoodRide) 8.dp else 16.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(iconContainer)
                    .padding(8.dp)
            ) {
                Icon(
                    imageVector = when (kind) {
                        RideRouteOptionKind.GoodRide -> Icons.Default.DirectionsBike
                        RideRouteOptionKind.SmallRoad -> Icons.Default.AltRoute
                        RideRouteOptionKind.AvoidSmallRoad -> Icons.Default.Route
                    },
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = when (kind) {
                    RideRouteOptionKind.GoodRide -> "好骑车"
                    RideRouteOptionKind.SmallRoad -> "有小路"
                    RideRouteOptionKind.AvoidSmallRoad -> "避开小路"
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

private fun SavedPlaceCategory.screenTitle(): String {
    return when (this) {
        SavedPlaceCategory.Home -> "设置家"
        SavedPlaceCategory.Company -> "设置公司"
        SavedPlaceCategory.Frequent -> "常去地点"
    }
}

private fun SavedPlaceCategory.icon() =
    when (this) {
        SavedPlaceCategory.Home -> Icons.Default.Home
        SavedPlaceCategory.Company -> Icons.Default.Business
        SavedPlaceCategory.Frequent -> Icons.Default.Star
    }

private fun SavedPlaceCategory.tint(): Color {
    return when (this) {
        SavedPlaceCategory.Home -> Color(0xFFF97316)
        SavedPlaceCategory.Company -> HtmlReplicaColors.Primary
        SavedPlaceCategory.Frequent -> Color(0xFF8B5CF6)
    }
}

private fun SavedPlaceCategory.headerTitle(
    count: Int,
    homePlace: SearchResultItem?
): String {
    return when (this) {
        SavedPlaceCategory.Home -> homePlace?.name ?: "还没有设置家的地点"
        SavedPlaceCategory.Company -> "已保存 $count 个公司地点"
        SavedPlaceCategory.Frequent -> "已保存 $count 个常去地点"
    }
}

private fun SavedPlaceCategory.headerSubtitle(): String {
    return when (this) {
        SavedPlaceCategory.Home -> "保存后可以直接从这里发起导航，重新搜索会替换当前家的地点。"
        SavedPlaceCategory.Company -> "公司地点支持保存多个，适合不同办公点、仓库或站点。"
        SavedPlaceCategory.Frequent -> "把常跑的地点收进列表，后面直接点就能开始导航。"
    }
}

private fun SavedPlaceCategory.emptyTitle(): String {
    return when (this) {
        SavedPlaceCategory.Home -> "还没有设置家的地点"
        SavedPlaceCategory.Company -> "公司地点列表还是空的"
        SavedPlaceCategory.Frequent -> "常去地点列表还是空的"
    }
}

private fun SavedPlaceCategory.emptySubtitle(): String {
    return when (this) {
        SavedPlaceCategory.Home -> "下面搜索一个地点，点一下就能把它设成家。"
        SavedPlaceCategory.Company -> "下面搜索地点，点一下就会加入公司列表。"
        SavedPlaceCategory.Frequent -> "下面搜索地点，点一下就会加入常去地点列表。"
    }
}

private fun SavedPlaceCategory.searchTitle(): String {
    return when (this) {
        SavedPlaceCategory.Home -> "搜索并设置家"
        SavedPlaceCategory.Company -> "搜索并加入公司列表"
        SavedPlaceCategory.Frequent -> "搜索并加入常去地点"
    }
}

private fun SavedPlaceCategory.searchSubtitle(): String {
    return when (this) {
        SavedPlaceCategory.Home -> "点搜索结果会直接替换当前家的地点。"
        SavedPlaceCategory.Company -> "点搜索结果会直接加入公司地点列表。"
        SavedPlaceCategory.Frequent -> "点搜索结果会直接加入常去地点列表。"
    }
}

@Composable
private fun PreviewWindowReplica(
    darkMode: Boolean,
    previewImage: ImageBitmap?,
    showGpsOverlay: Boolean,
    gpsOverlayText: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(164.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(if (darkMode) Color(0xFF1F2937) else Color(0xFFE5E7EB))
            .border(
                width = 1.dp,
                color = if (darkMode) Color(0xFF374151) else Color(0xFFF3F4F6),
                shape = RoundedCornerShape(28.dp)
            )
    ) {
        DottedPatternBackdrop(
            darkMode = darkMode,
            dotAlpha = 0.14f,
            spacing = 15.dp
        )
        if (previewImage != null) {
            Image(
                bitmap = previewImage,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.Cast,
                        contentDescription = null,
                        tint = Color(0xFF6B7280),
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "画面投屏就绪",
                        color = Color(0xFF6B7280),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.8.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
        if (showGpsOverlay) {
            Text(
                text = gpsOverlayText,
                color = Color(0xFF4ADE80),
                fontSize = 10.sp,
                lineHeight = 12.sp,
                modifier = Modifier
                    .padding(12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xB3000000))
                    .border(1.dp, Color(0x66416641), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun SettingsScreenReplica(
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    pairingState: PairingUiState,
    onStartPairingClick: () -> Unit,
    streamModeSelected: Boolean,
    remoteDisplayModeSelection: RemoteDisplayModeSelection,
    remoteThemeMode: RemoteThemeMode,
    remoteThemeEffectiveNight: Boolean,
    onSelectRemoteThemeMode: (RemoteThemeMode) -> Unit,
    onSelectStreamMode: () -> Unit,
    onSelectDashboardMode: () -> Unit,
    onSelectSettingsMode: () -> Unit,
    onSelectOtaMode: () -> Unit,
    accountState: LocalAccountState,
    onOpenUserProfile: () -> Unit,
    appUpdateState: AppUpdateUiState,
    onInstallAppUpdate: () -> Unit,
    showPairingDebugDetails: Boolean,
    advancedUnlocked: Boolean,
    onOpenAdvancedOptions: () -> Unit
) {
    val bg = if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 96.dp)
    ) {
        Text(
            text = "设置",
            color = if (darkMode) Color.White else Color(0xFF111827),
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 24.dp)
        )

        if (appUpdateState.cardVisible) {
            AppUpdateCardReplica(
                darkMode = darkMode,
                state = appUpdateState,
                onClick = onInstallAppUpdate,
                modifier = Modifier.padding(bottom = 16.dp)
            )
        }

        SettingsEntryCard(
            darkMode = darkMode,
            leading = Icons.Default.Person,
            leadingTint = HtmlReplicaColors.Primary,
            title = settingsAccountTitle(accountState),
            subtitle = settingsAccountSubtitle(accountState),
            onClick = onOpenUserProfile
        )

        if (advancedUnlocked) {
            SettingsEntryCard(
                darkMode = darkMode,
                leading = Icons.Default.Tune,
                leadingTint = Color(0xFFF97316),
                title = "高级选项",
                subtitle = "已解锁，推流与诊断控制",
                onClick = onOpenAdvancedOptions,
                modifier = Modifier.padding(top = 18.dp),
                compact = true
            )
        }

        HtmlCard(
            darkMode = darkMode,
            modifier = Modifier.padding(top = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LeadingBadge(darkMode = darkMode, icon = Icons.Default.Link, tint = HtmlReplicaColors.Primary)
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text(
                        text = "设备配对与连接",
                        color = if (darkMode) Color.White else Color(0xFF111827),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    if (showPairingDebugDetails) {
                        // 配网状态摘要属于调试辅助信息，普通模式只保留添加设备入口。
                        Text(
                            text = "状态: ${pairingStatusSummary(pairingState)}",
                            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .padding(top = 16.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (darkMode) Color(0xFF1A1A1A) else Color(0xFFF9FAFB))
                    .padding(12.dp)
            ) {
                Button(
                    onClick = onStartPairingClick,
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HtmlReplicaColors.Primary,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = null
                    )
                    Text(
                        text = "扫描二维码添加新设备",
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
            PairingPhaseDetailsReplica(
                darkMode = darkMode,
                pairingState = pairingState,
                visible = showPairingDebugDetails,
                modifier = Modifier.padding(top = 12.dp)
            )
            RememberedPairingDevicesReplica(
                darkMode = darkMode,
                pairingState = pairingState,
                showDebugDetails = showPairingDebugDetails,
                modifier = Modifier.padding(top = 14.dp)
            )
        }

        if (SHOW_DISPLAY_MODE_SETTINGS && advancedUnlocked) {
            HtmlCard(
                darkMode = darkMode,
                modifier = Modifier.padding(top = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Cast,
                        contentDescription = null,
                        tint = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "显示模式",
                        color = if (darkMode) Color.White else Color(0xFF111827),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RemoteModeButtonReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.PowerSettingsNew,
                        label = "OTA",
                        selected = remoteDisplayModeSelection == RemoteDisplayModeSelection.Ota,
                        onClick = onSelectOtaMode,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (SHOW_AVOID_RESTRICTION_SETTINGS) {
            HtmlCard(
                darkMode = darkMode,
                modifier = Modifier.padding(top = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Route,
                                contentDescription = null,
                                tint = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "避开限行",
                                color = if (darkMode) Color.White else Color(0xFF111827),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                            FeatureTagChip(
                                darkMode = darkMode,
                                text = "未实装",
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                        Text(
                            text = "自动避开当前限行路段",
                            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    DisabledSwitchReplica(darkMode = darkMode)
                }
            }
        }

        HtmlCard(
            darkMode = darkMode,
            modifier = Modifier.padding(top = 16.dp)
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LeadingBadge(
                            darkMode = darkMode,
                            icon = Icons.Default.Palette,
                            tint = HtmlReplicaColors.Primary
                        )
                        Column(modifier = Modifier.padding(start = 12.dp)) {
                            Text(
                                text = "主题切换",
                                color = if (darkMode) Color.White else Color(0xFF111827),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = when (remoteThemeMode) {
                                    RemoteThemeMode.Day -> "白天"
                                    RemoteThemeMode.Night -> "黑夜"
                                    RemoteThemeMode.Auto -> if (remoteThemeEffectiveNight) "自动：黑夜" else "自动：白天"
                                },
                                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RemoteModeButtonReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.WbSunny,
                        label = "白天",
                        selected = remoteThemeMode == RemoteThemeMode.Day,
                        onClick = { onSelectRemoteThemeMode(RemoteThemeMode.Day) },
                        modifier = Modifier.weight(1f)
                    )
                    RemoteModeButtonReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.DarkMode,
                        label = "黑夜",
                        selected = remoteThemeMode == RemoteThemeMode.Night,
                        onClick = { onSelectRemoteThemeMode(RemoteThemeMode.Night) },
                        modifier = Modifier.weight(1f)
                    )
                    RemoteModeButtonReplica(
                        darkMode = darkMode,
                        icon = Icons.Default.Tune,
                        label = "自动",
                        selected = remoteThemeMode == RemoteThemeMode.Auto,
                        onClick = { onSelectRemoteThemeMode(RemoteThemeMode.Auto) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun UserProfileScreenReplica(
    darkMode: Boolean,
    onBack: () -> Unit,
    accountState: LocalAccountState,
    onOpenLogin: () -> Unit,
    onLogout: () -> Unit,
    onOpenPermissionManager: () -> Unit,
    onOpenLegalDocument: (LegalDocumentType) -> Unit,
    onRegionClicked: () -> Unit
) {
    FullScreenPanel(
        darkMode = darkMode,
        title = "账号与安全",
        titleColor = if (darkMode) Color.White else Color(0xFF111827),
        onBack = onBack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (accountState.loggedIn) {
                SimpleInfoCard(
                    darkMode = darkMode,
                    rows = listOf(
                        "当前手机号" to accountState.phone,
                        "上次登录时间" to formatLocalAccountLoginTime(accountState.lastLoginAtMillis)
                    )
                )
                Button(
                    onClick = onLogout,
                    shape = RoundedCornerShape(28.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFEF4444),
                        contentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(imageVector = Icons.Default.ExitToApp, contentDescription = null)
                    Text(
                        text = "退出登录",
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            } else {
                HtmlCard(
                    darkMode = darkMode,
                    modifier = Modifier.clickable { onOpenLogin() }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LeadingBadge(
                            darkMode = darkMode,
                            icon = Icons.Default.Person,
                            tint = HtmlReplicaColors.Primary
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp)
                        ) {
                            Text(
                                text = "登录/注册账号",
                                color = if (darkMode) Color.White else Color(0xFF111827),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "使用手机号和密码创建本地账号",
                                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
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
            }

            ArrowListCard(
                darkMode = darkMode,
                items = listOf(
                    ArrowListItem(label = "系统权限管理", onClick = onOpenPermissionManager),
                    ArrowListItem(label = "意见反馈")
                )
            )

            MixedSettingsCard(
                darkMode = darkMode,
                onOpenLegalDocument = onOpenLegalDocument,
                onRegionClicked = onRegionClicked
            )
        }
    }
}

private fun settingsAccountTitle(accountState: LocalAccountState): String {
    return if (accountState.loggedIn && accountState.phone.isNotBlank()) {
        "GT_Rider_${accountState.phone.takeLast(4)}"
    } else {
        "未登录"
    }
}

private fun settingsAccountSubtitle(accountState: LocalAccountState): String {
    return if (accountState.loggedIn && accountState.phone.isNotBlank()) {
        "${maskLocalAccountPhone(accountState.phone)} · 查看账号与安全设置"
    } else {
        "登录或注册账号"
    }
}

private fun maskLocalAccountPhone(phone: String): String {
    return if (phone.length == 11) {
        "${phone.take(3)}****${phone.takeLast(4)}"
    } else {
        phone.ifBlank { "未设置" }
    }
}

private fun formatLocalAccountLoginTime(timestamp: Long): String {
    if (timestamp <= 0L) {
        return "未记录"
    }
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(timestamp))
}

@Composable
private fun AppUpdateCardReplica(
    darkMode: Boolean,
    state: AppUpdateUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = when (state.stage) {
        AppUpdateStage.Downloading -> "正在下载 APP 更新包 ${state.progressPercent}%"
        AppUpdateStage.Downloaded -> state.statusText.ifBlank { "已下载，点击安装" }
        AppUpdateStage.Error -> "APP 更新暂时失败"
        else -> "本应用程序APP有更新！"
    }
    val subtitle = when (state.stage) {
        AppUpdateStage.Error -> state.errorDetail ?: "请稍后重试"
        else -> "当前版本 ${state.currentVersion}，发现版本 ${state.remoteVersion ?: "未知"}"
    }
    HtmlCard(
        darkMode = darkMode,
        modifier = modifier.clickable(enabled = state.stage != AppUpdateStage.Downloading) { onClick() }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LeadingBadge(
                darkMode = darkMode,
                icon = Icons.Default.Warning,
                tint = Color(0xFFF97316)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Text(
                    text = title,
                    color = if (darkMode) Color.White else Color(0xFF111827),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Text(
                    text = subtitle,
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (state.stage == AppUpdateStage.Downloading) {
                CircularProgressIndicator(
                    progress = { state.progressPercent / 100f },
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 3.dp,
                    color = Color(0xFFF97316)
                )
            } else {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowRight,
                    contentDescription = null,
                    tint = Color(0xFF9CA3AF)
                )
            }
        }
    }
}

@Composable
private fun LegalDocumentScreenReplica(
    darkMode: Boolean,
    document: LegalDocumentType,
    onBack: () -> Unit
) {
    FullScreenPanel(
        darkMode = darkMode,
        title = document.title,
        titleColor = if (darkMode) Color.White else Color(0xFF111827),
        onBack = onBack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            // 协议正文由 docs 下的 md 文件同步维护，APP 内使用纯文本渲染以避免引入额外解析依赖。
            Text(
                text = document.body,
                color = if (darkMode) Color(0xFFE5E7EB) else Color(0xFF1F2937),
                fontSize = 14.sp,
                lineHeight = 22.sp
            )
        }
    }
}

@Composable
private fun AdvancedOptionsScreenReplica(
    darkMode: Boolean,
    sessionRunning: Boolean,
    castEnabled: Boolean,
    sessionStats: ScreencastStats,
    factoryDebugModeEnabled: Boolean,
    onFactoryDebugModeChange: (Boolean) -> Unit,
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
                    subtitle = pairingStatusSummary(pairingState)
                )
                DetailsBlock(
                    darkMode = darkMode,
                    rows = pairingDetailRows(pairingState)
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
                    iconTint = Color(0xFFF97316),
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
                        subtitle = "ESP32S3会拉伸到800x480，低档位更偏帧率",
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
                        iconTint = Color(0xFFF97316),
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
private fun ZoomSliderReplica(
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

@Composable
private fun OtaUpdateCardReplica(
    darkMode: Boolean,
    pairingState: PairingUiState,
    otaUpdateState: OtaUpdateUiState,
    onSelectOtaFile: () -> Unit,
    onUploadOtaFile: () -> Unit
) {
    val targetText = pairingState.discoveredIp?.let { "目标 $it:37024" } ?: "未发现 ESP32"
    val progressFraction = (otaUpdateState.progressPercent.coerceIn(0, 100) / 100f)
    val stageColor = otaStageColor(otaUpdateState.stage)
    val canUpload = otaUpdateState.selectedFileName != null &&
        !otaUpdateState.busy &&
        pairingState.discoveredIp != null

    HtmlCard(darkMode = darkMode) {
        SectionTitle(text = "OTA 升级")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onSelectOtaFile,
                enabled = !otaUpdateState.busy,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(imageVector = Icons.Default.Description, contentDescription = null)
                Text(
                    text = "选择 OTA 文件",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 6.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onUploadOtaFile,
                enabled = canUpload,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(imageVector = Icons.Default.PowerSettingsNew, contentDescription = null)
                Text(
                    text = "确认上传",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 6.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (darkMode) Color(0xFF151515) else Color(0xFFF9FAFB))
                .border(
                    width = 1.dp,
                    color = if (darkMode) HtmlReplicaColors.BorderDark else HtmlReplicaColors.BorderLight,
                    shape = RoundedCornerShape(14.dp)
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = otaUpdateState.statusText,
                color = stageColor,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
            Text(
                text = targetText,
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 12.sp
            )
            otaUpdateState.selectedFileName?.let { name ->
                Text(
                    text = "$name · ${formatOtaBytes(otaUpdateState.selectedFileSize)}",
                    color = if (darkMode) Color.White else Color(0xFF111827),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            otaUpdateState.sha256?.let { sha ->
                Text(
                    text = "SHA256 ${sha.take(12)}...${sha.takeLast(8)}",
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (otaUpdateState.stage == OtaUpdateStage.Uploading ||
                otaUpdateState.stage == OtaUpdateStage.Verifying ||
                otaUpdateState.stage == OtaUpdateStage.Completed
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (darkMode) Color(0xFF2A2A2A) else Color(0xFFE5E7EB))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction)
                            .background(stageColor)
                    )
                }
                Text(
                    text = "${otaUpdateState.progressPercent}% · ${formatOtaBytes(otaUpdateState.sentBytes)} / ${formatOtaBytes(otaUpdateState.selectedFileSize)}",
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 11.sp
                )
            }
            otaUpdateState.errorDetail?.takeIf { it.isNotBlank() }?.let { detail ->
                Text(
                    text = detail,
                    color = Color(0xFFEF4444),
                    fontSize = 12.sp
                )
            }
        }
    }
}

private fun otaStageColor(stage: OtaUpdateStage): Color {
    return when (stage) {
        OtaUpdateStage.Completed -> Color(0xFF16A34A)
        OtaUpdateStage.Error -> Color(0xFFEF4444)
        OtaUpdateStage.Uploading,
        OtaUpdateStage.Verifying -> HtmlReplicaColors.Primary
        OtaUpdateStage.PreparingFile -> Color(0xFFF59E0B)
        OtaUpdateStage.FileReady,
        OtaUpdateStage.Idle -> Color(0xFF64748B)
    }
}

private fun formatOtaBytes(bytes: Long): String {
    if (bytes <= 0L) {
        return "0 B"
    }
    val kb = bytes / 1024.0
    if (kb < 1024.0) {
        return "${(kb * 10).roundToInt() / 10.0} KB"
    }
    val mb = kb / 1024.0
    return "${(mb * 10).roundToInt() / 10.0} MB"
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
private fun PermissionManagerScreenReplica(
    darkMode: Boolean,
    items: List<ManagedPermissionUiItem>,
    onBack: () -> Unit,
    onEnablePermission: (ManagedPermissionType) -> Unit,
    onDisablePermission: (ManagedPermissionType) -> Unit
) {
    FullScreenPanel(
        darkMode = darkMode,
        title = "系统权限管理",
        titleColor = if (darkMode) Color.White else Color(0xFF111827),
        onBack = onBack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            HtmlCard(darkMode = darkMode) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LeadingBadge(
                        darkMode = darkMode,
                        icon = Icons.Default.PrivacyTip,
                        tint = HtmlReplicaColors.Primary
                    )
                    Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text(
                            text = "统一管理应用能力",
                            color = if (darkMode) Color.White else Color(0xFF111827),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = "关闭权限后，相关功能会立即受限。部分权限受系统限制，关闭时会跳转到系统设置完成最终关闭。",
                            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }

            HtmlCard(darkMode = darkMode) {
                items.forEachIndexed { index, item ->
                    PermissionManagerRowReplica(
                        darkMode = darkMode,
                        item = item,
                        onToggle = { enabled ->
                            if (enabled) {
                                onEnablePermission(item.type)
                            } else {
                                onDisablePermission(item.type)
                            }
                        }
                    )
                    if (index != items.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 16.dp),
                            color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedPlacesScreenReplica(
    darkMode: Boolean,
    category: SavedPlaceCategory,
    homePlace: SearchResultItem?,
    companyPlaces: List<SearchResultItem>,
    frequentPlaces: List<SearchResultItem>,
    onBack: () -> Unit,
    onSaveHomePlace: (SearchResultItem) -> Unit,
    onRemoveHomePlace: () -> Unit,
    onAddCompanyPlace: (SearchResultItem) -> Unit,
    onRemoveCompanyPlace: (SearchResultItem) -> Unit,
    onAddFrequentPlace: (SearchResultItem) -> Unit,
    onRemoveFrequentPlace: (SearchResultItem) -> Unit,
    onSearchPlace: (String, (List<SearchResultItem>) -> Unit, (String) -> Unit) -> Unit,
    onNavigateToSavedPlace: (SearchResultItem) -> Unit
) {
    var keyword by rememberSaveable(category.name) { mutableStateOf("") }
    var searchResults by remember(category) { mutableStateOf(emptyList<SearchResultItem>()) }
    var searchError by remember(category) { mutableStateOf<String?>(null) }
    var searching by remember(category) { mutableStateOf(false) }
    var searched by remember(category) { mutableStateOf(false) }
    var requestGeneration by remember(category) { mutableIntStateOf(0) }

    val currentItems = when (category) {
        SavedPlaceCategory.Home -> listOfNotNull(homePlace)
        SavedPlaceCategory.Company -> companyPlaces
        SavedPlaceCategory.Frequent -> frequentPlaces
    }

    LaunchedEffect(category) {
        keyword = ""
        searchResults = emptyList()
        searchError = null
        searching = false
        searched = false
        requestGeneration = 0
    }

    LaunchedEffect(keyword, category) {
        val query = keyword.trim()
        if (query.isEmpty()) {
            searchResults = emptyList()
            searchError = null
            searching = false
            searched = false
            requestGeneration += 1
            return@LaunchedEffect
        }
        delay(300L)
        val requestId = ++requestGeneration
        searching = true
        searched = true
        searchError = null
        onSearchPlace(
            query,
            onResult@{ results ->
                if (requestId != requestGeneration) return@onResult
                searching = false
                searchResults = results
                searchError = null
            },
            onError@{ error ->
                if (requestId != requestGeneration) return@onError
                searching = false
                searchResults = emptyList()
                searchError = error
            }
        )
    }

    FullScreenPanel(
        darkMode = darkMode,
        title = category.screenTitle(),
        titleColor = if (darkMode) Color.White else Color(0xFF111827),
        onBack = onBack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            HtmlCard(darkMode = darkMode) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LeadingBadge(
                        darkMode = darkMode,
                        icon = category.icon(),
                        tint = category.tint()
                    )
                    Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text(
                            text = category.headerTitle(currentItems.size, homePlace),
                            color = if (darkMode) Color.White else Color(0xFF111827),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = category.headerSubtitle(),
                            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }

            if (currentItems.isNotEmpty()) {
                HtmlCard(darkMode = darkMode) {
                    currentItems.forEachIndexed { index, item ->
                        SavedPlaceItemReplica(
                            darkMode = darkMode,
                            item = item,
                            navLabel = if (category == SavedPlaceCategory.Home) "回家" else "导航",
                            onNavigate = { onNavigateToSavedPlace(item) },
                            onRemove = {
                                when (category) {
                                    SavedPlaceCategory.Home -> onRemoveHomePlace()
                                    SavedPlaceCategory.Company -> onRemoveCompanyPlace(item)
                                    SavedPlaceCategory.Frequent -> onRemoveFrequentPlace(item)
                                }
                            }
                        )
                        if (index != currentItems.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 16.dp),
                                color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                            )
                        }
                    }
                }
            } else {
                HtmlCard(darkMode = darkMode) {
                    CompactStateReplica(
                        darkMode = darkMode,
                        title = category.emptyTitle(),
                        subtitle = category.emptySubtitle()
                    )
                }
            }

            HtmlCard(darkMode = darkMode) {
                Text(
                    text = category.searchTitle(),
                    color = if (darkMode) Color.White else Color(0xFF111827),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = category.searchSubtitle(),
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
                SearchInputReplica(
                    darkMode = darkMode,
                    value = keyword,
                    onValueChange = { keyword = it },
                    modifier = Modifier.padding(top = 14.dp)
                )

                val errorMessage = searchError

                when {
                    searching -> {
                        CompactStateReplica(
                            darkMode = darkMode,
                            title = "正在搜索...",
                            subtitle = "请稍候，马上为你整理候选地点"
                        )
                    }

                    errorMessage != null -> {
                        CompactStateReplica(
                            darkMode = darkMode,
                            title = "搜索失败",
                            subtitle = errorMessage
                        )
                    }

                    searched && searchResults.isEmpty() -> {
                        CompactStateReplica(
                            darkMode = darkMode,
                            title = "没有找到结果",
                            subtitle = "试试更完整的地点名称或附近地标"
                        )
                    }

                    else -> {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            searchResults.forEach { item ->
                                SearchResultItemReplica(
                                    darkMode = darkMode,
                                    item = item,
                                    selected = false,
                                    onClick = {
                                        when (category) {
                                            SavedPlaceCategory.Home -> onSaveHomePlace(item)
                                            SavedPlaceCategory.Company -> onAddCompanyPlace(item)
                                            SavedPlaceCategory.Frequent -> onAddFrequentPlace(item)
                                        }
                                        keyword = ""
                                        searchResults = emptyList()
                                        searchError = null
                                        searching = false
                                        searched = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamStatusScreenReplica(
    darkMode: Boolean,
    sessionRunning: Boolean,
    sessionStats: ScreencastStats,
    streamHistory: List<StreamPoint>,
    onBack: () -> Unit
) {
    FullScreenPanel(
        darkMode = darkMode,
        title = "网络与推流诊断",
        titleColor = if (darkMode) Color.White else Color(0xFF111827),
        onBack = onBack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            HtmlCard(darkMode = darkMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "实时传输状态监控",
                        color = if (darkMode) Color.White else Color(0xFF111827),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (sessionRunning) {
                                    if (darkMode) Color(0xFF0F2E1E) else Color(0xFFDCFCE7)
                                } else {
                                    if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6)
                                }
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (sessionRunning) "推流传输中" else "待命",
                            color = if (sessionRunning) Color(0xFF16A34A) else Color(0xFF6B7280),
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth()
                        .height(160.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (darkMode) Color(0xFF1A1A1A) else Color(0xFFF9FAFB))
                        .border(
                            width = 1.dp,
                            color = if (darkMode) Color(0xFF374151) else Color(0xFFE5E7EB),
                            shape = RoundedCornerShape(20.dp)
                        )
                ) {
                    StreamChartReplica(
                        darkMode = darkMode,
                        points = streamHistory,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            HtmlCard(darkMode = darkMode) {
                MetricsGridReplica(
                    darkMode = darkMode,
                    stats = sessionStats,
                    errors = if (sessionStats.lastError != null) 1 else sessionStats.sendFails
                )
            }
        }
    }
}

@Composable
private fun RouteLoadingOverlay(darkMode: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (darkMode) Color(0xE6121212) else Color(0xE6FFFFFF)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(HtmlReplicaColors.Primary.copy(alpha = 0.1f))
                    .padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Route,
                    contentDescription = null,
                    tint = HtmlReplicaColors.Primary,
                    modifier = Modifier.size(28.dp)
                )
            }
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

@Composable
private fun LoginModalReplica(
    darkMode: Boolean,
    initialPhone: String,
    onClose: () -> Unit,
    onLogin: (String, String) -> String?,
    onRegister: (String, String, String) -> String?
) {
    var registerMode by rememberSaveable { mutableStateOf(initialPhone.isBlank()) }
    var phone by rememberSaveable { mutableStateOf(initialPhone) }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }

    fun submit() {
        val error = if (registerMode) {
            onRegister(phone, password, confirmPassword)
        } else {
            onLogin(phone, password)
        }
        errorText = error
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .shadow(
                elevation = if (darkMode) 0.dp else 12.dp,
                shape = RoundedCornerShape(28.dp)
            )
            .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
            .padding(24.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (darkMode) Color(0xFF0B214A) else Color(0xFFEFF6FF))
                    .padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PhoneAndroid,
                    contentDescription = null,
                    tint = HtmlReplicaColors.Primary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Text(
                text = if (registerMode) "注册账号" else "账号登录",
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                modifier = Modifier.padding(top = 14.dp)
            )
            Text(
                text = "本阶段账号仅保存在本机，用于功能演示",
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (darkMode) Color(0xFF111827) else Color(0xFFF3F4F6))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LoginModeButtonReplica(
                darkMode = darkMode,
                label = "登录",
                selected = !registerMode,
                onClick = {
                    registerMode = false
                    errorText = null
                },
                modifier = Modifier.weight(1f)
            )
            LoginModeButtonReplica(
                darkMode = darkMode,
                label = "注册",
                selected = registerMode,
                onClick = {
                    registerMode = true
                    errorText = null
                },
                modifier = Modifier.weight(1f)
            )
        }

        LocalAccountInputReplica(
            darkMode = darkMode,
            value = phone,
            onValueChange = { value ->
                phone = value.filter { it.isDigit() }.take(11)
                errorText = null
            },
            placeholder = "请输入手机号",
            leading = "+86",
            keyboardType = KeyboardType.Phone,
            modifier = Modifier.padding(top = 16.dp)
        )
        LocalAccountInputReplica(
            darkMode = darkMode,
            value = password,
            onValueChange = {
                password = it
                errorText = null
            },
            placeholder = "请输入密码",
            password = true,
            keyboardType = KeyboardType.Password,
            modifier = Modifier.padding(top = 12.dp)
        )
        if (registerMode) {
            LocalAccountInputReplica(
                darkMode = darkMode,
                value = confirmPassword,
                onValueChange = {
                    confirmPassword = it
                    errorText = null
                },
                placeholder = "请再次输入密码",
                password = true,
                keyboardType = KeyboardType.Password,
                modifier = Modifier.padding(top = 12.dp)
            )
        }

        if (!errorText.isNullOrBlank()) {
            Text(
                text = errorText.orEmpty(),
                color = Color(0xFFEF4444),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 10.dp)
            )
        }

        Button(
            onClick = { submit() },
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = HtmlReplicaColors.Primary,
                contentColor = Color.White
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp)
        ) {
            Text(
                text = if (registerMode) "注册并登录" else "登录",
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = "暂不登录",
            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .clickable { onClose() }
                .padding(vertical = 8.dp)
        )
    }
}

@Composable
private fun LoginModeButtonReplica(
    darkMode: Boolean,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(
                when {
                    selected -> if (darkMode) Color(0xFF1F2937) else Color.White
                    else -> Color.Transparent
                }
            )
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = when {
                selected -> HtmlReplicaColors.Primary
                darkMode -> HtmlReplicaColors.SubtitleDark
                else -> HtmlReplicaColors.SubtitleLight
            },
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun LocalAccountInputReplica(
    darkMode: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leading: String? = null,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(
            color = if (darkMode) Color.White else Color(0xFF111827),
            fontSize = 14.sp,
            lineHeight = 20.sp
        ),
        cursorBrush = SolidColor(if (darkMode) Color(0xFFE5E7EB) else Color(0xFF111827)),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = ImeAction.Next
        ),
        modifier = modifier,
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (darkMode) Color(0xFF1F2937) else Color(0xFFF9FAFB))
                    .border(
                        width = 1.dp,
                        color = if (darkMode) Color(0xFF374151) else Color(0xFFF3F4F6),
                        shape = RoundedCornerShape(16.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (leading != null) {
                    Text(
                        text = leading,
                        color = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF4B5563),
                        fontWeight = FontWeight.Medium
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .width(1.dp)
                            .height(20.dp)
                            .background(if (darkMode) Color(0xFF4B5563) else Color(0xFFD1D5DB))
                    )
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (value.isBlank()) {
                        Text(
                            text = placeholder,
                            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                            fontSize = 14.sp
                        )
                    }
                    innerTextField()
                }
            }
        }
    )
}

@Composable
private fun AdvancedWarningModalReplica(
    darkMode: Boolean,
    countdown: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    val confirmEnabled = countdown == 0 && checked
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .shadow(
                elevation = if (darkMode) 0.dp else 12.dp,
                shape = RoundedCornerShape(28.dp)
            )
            .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
            .padding(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (darkMode) Color(0xFF3A1212) else Color(0xFFFEE2E2))
                    .padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = Color(0xFFEF4444),
                    modifier = Modifier.size(30.dp)
                )
            }
            Text(
                text = "高危操作警告",
                color = Color(0xFFDC2626),
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                modifier = Modifier.padding(top = 14.dp)
            )
        }
        Column(
            modifier = Modifier
                .padding(top = 20.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(if (darkMode) Color(0xFF331010) else Color(0xFFFEF2F2))
                .border(
                    width = 1.dp,
                    color = if (darkMode) Color(0xFF5C1B1B) else Color(0xFFFEE2E2),
                    shape = RoundedCornerShape(18.dp)
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "您即将进入的“高级选项”包含核心控制系统及底层协议参数。",
                color = if (darkMode) Color(0xFFF3F4F6) else Color(0xFF6B7280),
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            Text(
                text = "在未获得官方技术支持或厂商指导的情况下，擅自修改可能导致：",
                color = if (darkMode) Color(0xFFF3F4F6) else Color(0xFF6B7280),
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            Text(
                text = "1. 设备死机或异常重启\n2. 投屏画面永久性卡顿或花屏\n3. 导航数据传输中断",
                color = Color(0xFFEF4444),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 19.sp
            )
            Text(
                text = "因违规操作产生的设备损坏与安全事故，需由用户自行承担后果。",
                color = Color(0xFF9CA3AF),
                fontSize = 10.sp,
                lineHeight = 16.sp
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = CheckboxDefaults.colors(
                    checkedColor = Color(0xFFDC2626)
                )
            )
            Text(
                text = "我已知悉以上风险声明",
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontSize = 14.sp,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onCancel,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6),
                    contentColor = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF374151)
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text("放弃进入", fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = onConfirm,
                enabled = confirmEnabled,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (confirmEnabled) Color(0xFFDC2626) else Color(0xFFD1D5DB),
                    contentColor = Color.White,
                    disabledContainerColor = if (darkMode) Color(0xFF374151) else Color(0xFFD1D5DB),
                    disabledContentColor = Color(0xFF6B7280)
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = if (countdown > 0) "确定 (${countdown}s)" else "确定",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun HtmlBottomBar(
    darkMode: Boolean,
    selectedTab: HtmlReplicaTab,
    onTabSelected: (HtmlReplicaTab) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (darkMode) 0.dp else 10.dp
            )
            // 底边栏需要覆盖系统导航栏内边距区域，深色模式不能继续固定白底。
            .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
    ) {
        HorizontalDivider(color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            BottomTabItemReplica(
                darkMode = darkMode,
                selected = selectedTab == HtmlReplicaTab.Home,
                label = "首页",
                icon = Icons.Default.Place,
                onClick = { onTabSelected(HtmlReplicaTab.Home) },
                modifier = Modifier.weight(1f)
            )
            BottomTabItemReplica(
                darkMode = darkMode,
                selected = selectedTab == HtmlReplicaTab.Settings,
                label = "设置",
                icon = Icons.Default.Settings,
                onClick = { onTabSelected(HtmlReplicaTab.Settings) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun RowScope.BottomTabItemReplica(
    darkMode: Boolean,
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (selected) HtmlReplicaColors.Primary else if (darkMode) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    // 深色模式选中态使用蓝色半透明底，避免原来的近黑色块和底栏混在一起。
    val selectedBackground = if (darkMode) HtmlReplicaColors.Primary.copy(alpha = 0.20f) else Color(0xFFEFF6FF)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (selected) selectedBackground else Color.Transparent
                )
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = label,
            color = tint,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
private fun FeatureTagChip(
    darkMode: Boolean,
    text: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (darkMode) Color(0xFF1F2937) else Color(0xFFF3F4F6))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
            fontSize = 9.sp
        )
    }
}

@Composable
private fun DottedPatternBackdrop(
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
private fun SlideInOverlay(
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

@Composable
private fun CenterModal(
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
private fun FullScreenPanel(
    darkMode: Boolean,
    title: String,
    titleColor: Color,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (darkMode) Color(0xE6121212) else Color(0xE6F3F4F6))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = null,
                        tint = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF4B5563)
                    )
                }
                Text(
                    text = title,
                    color = titleColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            HorizontalDivider(color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFE5E7EB))
        }
        content()
    }
}

@Composable
private fun HtmlCard(
    darkMode: Boolean,
    modifier: Modifier = Modifier,
    contentPadding: Dp = 20.dp,
    cornerRadius: Dp = 28.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (darkMode) 0.dp else 2.dp,
                shape = RoundedCornerShape(cornerRadius)
            )
            .clip(RoundedCornerShape(cornerRadius))
            .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
            .border(
                width = 1.dp,
                color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6),
                shape = RoundedCornerShape(cornerRadius)
            )
            .padding(contentPadding),
        verticalArrangement = Arrangement.Top,
        content = content
    )
}

@Composable
private fun LeadingBadge(
    darkMode: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (darkMode) tint.copy(alpha = 0.18f) else tint.copy(alpha = 0.12f)
            )
            .padding(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsEntryCard(
    darkMode: Boolean,
    leading: androidx.compose.ui.graphics.vector.ImageVector,
    leadingTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    HtmlCard(
        darkMode = darkMode,
        modifier = modifier.clickable { onClick() },
        contentPadding = if (compact) 14.dp else 20.dp,
        cornerRadius = if (compact) 22.dp else 28.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (darkMode) leadingTint.copy(alpha = 0.18f) else leadingTint.copy(alpha = 0.12f))
                    .padding(if (compact) 9.dp else 12.dp)
            ) {
                Icon(
                    imageVector = leading,
                    contentDescription = null,
                    tint = leadingTint,
                    modifier = Modifier.size(if (compact) 20.dp else 24.dp)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (compact) 12.dp else 16.dp)
            ) {
                Text(
                    text = title,
                    color = if (darkMode) Color.White else Color(0xFF111827),
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 16.sp else 18.sp
                )
                Text(
                    text = subtitle,
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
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
}

@Composable
private fun RemoteModeButtonReplica(
    darkMode: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (selected) HtmlReplicaColors.Primary else Color(0xFF6B7280)
    val background = when {
        selected && darkMode -> HtmlReplicaColors.Primary.copy(alpha = 0.20f)
        selected -> Color(0xFFEFF6FF)
        darkMode -> Color(0xFF1F2937)
        else -> Color(0xFFF3F4F6)
    }
    val border = if (selected) HtmlReplicaColors.Primary else Color.Transparent

    Column(
        modifier = modifier
            .height(74.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .border(1.dp, border, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            color = if (selected) {
                if (darkMode) Color.White else Color(0xFF111827)
            } else {
                if (darkMode) Color(0xFFD1D5DB) else Color(0xFF374151)
            },
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun ModeSegmentReplica(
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
private fun RowScope.SegmentButtonReplica(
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
private fun SimpleInfoCard(
    darkMode: Boolean,
    rows: List<Pair<String, String>>
) {
    HtmlCard(darkMode = darkMode) {
        rows.forEachIndexed { index, (label, value) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    color = if (darkMode) Color.White else Color(0xFF111827),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = value,
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 14.sp
                )
            }
            if (index != rows.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                )
            }
        }
    }
}

@Composable
private fun ArrowListCard(
    darkMode: Boolean,
    items: List<ArrowListItem>
) {
    HtmlCard(darkMode = darkMode) {
        items.forEachIndexed { index, item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = item.onClick != null) {
                        item.onClick?.invoke()
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.label,
                    color = if (darkMode) Color.White else Color(0xFF111827),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowRight,
                    contentDescription = null,
                    tint = Color(0xFF9CA3AF)
                )
            }
            if (index != items.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                )
            }
        }
    }
}

@Composable
private fun PermissionManagerRowReplica(
    darkMode: Boolean,
    item: ManagedPermissionUiItem,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LeadingBadge(
            darkMode = darkMode,
            icon = permissionIcon(item.type),
            tint = permissionTint(item.type)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title,
                    color = if (darkMode) Color.White else Color(0xFF111827),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                PermissionStatusChip(
                    darkMode = darkMode,
                    text = item.status,
                    active = item.granted,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            Text(
                text = item.summary,
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        Switch(
            checked = item.granted,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = HtmlReplicaColors.Primary
            )
        )
    }
}

@Composable
private fun PermissionStatusChip(
    darkMode: Boolean,
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val tint = if (active) Color(0xFF16A34A) else Color(0xFF9CA3AF)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (darkMode) tint.copy(alpha = 0.16f) else tint.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = tint,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun permissionIcon(type: ManagedPermissionType) =
    when (type) {
        ManagedPermissionType.Location -> Icons.Default.MyLocation
        ManagedPermissionType.Camera -> Icons.Default.QrCodeScanner
        ManagedPermissionType.BluetoothConnect -> Icons.Default.Link
        ManagedPermissionType.NearbyDevices -> Icons.Default.Wifi
        ManagedPermissionType.Notifications -> Icons.Default.Description
    }

private fun permissionTint(type: ManagedPermissionType): Color =
    when (type) {
        ManagedPermissionType.Location -> Color(0xFF0066FF)
        ManagedPermissionType.Camera -> Color(0xFFF97316)
        ManagedPermissionType.BluetoothConnect -> Color(0xFF14B8A6)
        ManagedPermissionType.NearbyDevices -> Color(0xFF8B5CF6)
        ManagedPermissionType.Notifications -> Color(0xFF16A34A)
    }

@Composable
private fun MixedSettingsCard(
    darkMode: Boolean,
    onOpenLegalDocument: (LegalDocumentType) -> Unit,
    onRegionClicked: () -> Unit
) {
    HtmlCard(darkMode = darkMode) {
        MixedSettingsRowReplica(
            darkMode = darkMode,
            label = "用户协议",
            onClick = { onOpenLegalDocument(LegalDocumentType.UserAgreement) }
        )
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 16.dp),
            color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
        )
        MixedSettingsRowReplica(
            darkMode = darkMode,
            label = "隐私协议",
            onClick = { onOpenLegalDocument(LegalDocumentType.PrivacyPolicy) }
        )
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 16.dp),
            color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "用户体验改进计划",
                    color = if (darkMode) Color.White else Color(0xFF111827),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "自动发送诊断数据以帮助我们改进应用",
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Switch(
                checked = true,
                onCheckedChange = {},
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = HtmlReplicaColors.Primary
                )
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 16.dp),
            color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onRegionClicked() },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "地区",
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "中国大陆",
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun MixedSettingsRowReplica(
    darkMode: Boolean,
    label: String,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onClick != null) {
                onClick?.invoke()
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (darkMode) Color.White else Color(0xFF111827),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Icon(
            imageVector = Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = Color(0xFF9CA3AF)
        )
    }
}

@Composable
private fun ExpandableLikeRow(
    darkMode: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LeadingBadge(darkMode = darkMode, icon = icon, tint = iconTint)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(
                text = title,
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Text(
                text = subtitle,
                color = iconTint,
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

@Composable
private fun DetailsBlock(
    darkMode: Boolean,
    rows: List<Pair<String, String>>
) {
    Column(
        modifier = Modifier.padding(start = 52.dp, top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rows.forEach { (label, value) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "$label：",
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 12.sp
                )
                Text(
                    text = value,
                    color = if (darkMode) Color(0xFFE5E7EB) else Color(0xFF1F2937),
                    fontSize = 12.sp,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

@Composable
private fun PairingPhaseDetailsReplica(
    darkMode: Boolean,
    pairingState: PairingUiState,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    if (!visible) {
        // 普通用户不显示配网阶段状态，避免把调试用链路细节露在设备配对卡片里。
        return
    }
    // 配对明细包含热点密码、MAC、端口等调试信息，仅在工厂调试模式下展示。
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (darkMode) HtmlReplicaColors.PanelDark else HtmlReplicaColors.PanelLight)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        pairingDetailRows(pairingState).forEach { (label, value) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "$label：",
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 12.sp
                )
                Text(
                    text = value,
                    color = if (darkMode) Color(0xFFE5E7EB) else Color(0xFF1F2937),
                    fontSize = 12.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun RememberedPairingDevicesReplica(
    darkMode: Boolean,
    pairingState: PairingUiState,
    showDebugDetails: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "已配对设备",
            color = if (darkMode) Color.White else Color(0xFF111827),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (pairingState.rememberedDevices.isEmpty()) {
            Text(
                text = "暂无记忆设备，扫码配网成功后会自动记录",
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 12.sp
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pairingState.rememberedDevices.forEach { device ->
                    // 已配对设备只展示短设备号，隐藏 GTSTREAM 前缀和连接参数。
                    val shortDeviceId = device.deviceId.substringAfterLast('_', device.deviceId)
                    val connection = rememberedReplicaConnectionDisplay(device, pairingState)
                    val activeDevice = connection.tone != ReplicaRememberedDeviceConnectionTone.Idle
                    val cardColor = when {
                        connection.tone == ReplicaRememberedDeviceConnectionTone.Connected && darkMode ->
                            Color(0xFF1D4ED8).copy(alpha = 0.18f)
                        connection.tone == ReplicaRememberedDeviceConnectionTone.Connected -> Color(0xFFE0ECFF)
                        activeDevice && darkMode -> Color(0xFF111827)
                        activeDevice -> Color(0xFFF8FAFC)
                        darkMode -> HtmlReplicaColors.PanelDark
                        else -> HtmlReplicaColors.PanelLight
                    }
                    val titleColor = when {
                        activeDevice -> replicaRememberedDeviceStatusColor(connection.tone, darkMode)
                        darkMode -> Color.White
                        else -> Color(0xFF111827)
                    }
                    val titleFontSize = if (activeDevice) 16.sp else 13.sp
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(cardColor)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (activeDevice) {
                                val statusColor = replicaRememberedDeviceStatusColor(connection.tone, darkMode)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(statusColor.copy(alpha = if (darkMode) 0.16f else 0.10f))
                                        .border(
                                            width = 1.dp,
                                            color = statusColor.copy(alpha = 0.55f),
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (connection.tone == ReplicaRememberedDeviceConnectionTone.Connecting) {
                                            CircularProgressIndicator(
                                                modifier = Modifier
                                                    .padding(end = 5.dp)
                                                    .size(10.dp),
                                                strokeWidth = 1.5.dp,
                                                color = statusColor,
                                            )
                                        }
                                        Text(
                                            text = connection.title,
                                            color = statusColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = shortDeviceId,
                                color = titleColor,
                                fontSize = titleFontSize,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (connection.retryCount > 0) {
                            Text(
                                text = "重试 ${connection.retryCount} 次",
                                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                                fontSize = 12.sp
                            )
                        }
                        connection.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                            Text(
                                text = detail,
                                color = if (connection.tone == ReplicaRememberedDeviceConnectionTone.Failed) {
                                    replicaRememberedDeviceStatusColor(connection.tone, darkMode)
                                } else if (darkMode) {
                                    HtmlReplicaColors.SubtitleDark
                                } else {
                                    HtmlReplicaColors.SubtitleLight
                                },
                                fontSize = 12.sp
                            )
                        }
                        if (showDebugDetails) {
                            Text(
                                text = "${device.ip}:${device.port}",
                                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "BLE ${device.bleMac}",
                                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
            if (showDebugDetails) {
                // 手动连接能力提示仅供工厂调试定位流程状态，普通模式不展示。
                Text(
                    text = "当前阶段暂不支持手动连接",
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

private enum class ReplicaRememberedDeviceConnectionTone {
    Idle,
    Connecting,
    Connected,
    Unstable,
    Failed
}

private data class ReplicaRememberedDeviceConnectionDisplay(
    val title: String,
    val detail: String? = null,
    val retryCount: Int = 0,
    val tone: ReplicaRememberedDeviceConnectionTone = ReplicaRememberedDeviceConnectionTone.Idle,
)

private fun rememberedReplicaConnectionDisplay(
    device: RememberedPairingDevice,
    pairingState: PairingUiState,
): ReplicaRememberedDeviceConnectionDisplay {
    val isCurrentDevice = pairingState.deviceId == device.deviceId ||
        (pairingState.deviceId.isBlank() && pairingState.discoveredIp == device.ip)
    if (!isCurrentDevice) {
        return ReplicaRememberedDeviceConnectionDisplay(title = "未连接")
    }
    val retryCount = pairingState.connectionRetryCount.coerceAtLeast(0)
    return when (pairingState.status) {
        PairingStatus.DeviceReady -> ReplicaRememberedDeviceConnectionDisplay(
            title = "已连接",
            detail = pairingState.discoveredIp?.let { "设备地址 $it:${pairingState.discoveredPort}" },
            retryCount = 0,
            tone = ReplicaRememberedDeviceConnectionTone.Connected,
        )
        PairingStatus.Error -> ReplicaRememberedDeviceConnectionDisplay(
            title = "连接失败",
            detail = shortReplicaPairingFailureReason(pairingState.errorDetail),
            retryCount = retryCount,
            tone = ReplicaRememberedDeviceConnectionTone.Failed,
        )
        PairingStatus.LinkUnstable -> ReplicaRememberedDeviceConnectionDisplay(
            title = "连接不稳定",
            detail = pairingState.phaseDetail ?: pairingState.deviceStatusText,
            retryCount = retryCount,
            tone = ReplicaRememberedDeviceConnectionTone.Unstable,
        )
        PairingStatus.Idle -> ReplicaRememberedDeviceConnectionDisplay(title = "未连接")
        else -> ReplicaRememberedDeviceConnectionDisplay(
            title = "连接中",
            detail = pairingState.phaseDetail,
            retryCount = retryCount,
            tone = ReplicaRememberedDeviceConnectionTone.Connecting,
        )
    }
}

private fun replicaRememberedDeviceStatusColor(
    tone: ReplicaRememberedDeviceConnectionTone,
    darkMode: Boolean,
): Color {
    return when (tone) {
        ReplicaRememberedDeviceConnectionTone.Connected ->
            if (darkMode) Color(0xFF86EFAC) else Color(0xFF15803D)
        ReplicaRememberedDeviceConnectionTone.Connecting ->
            if (darkMode) Color(0xFF93C5FD) else Color(0xFF2563EB)
        ReplicaRememberedDeviceConnectionTone.Unstable ->
            if (darkMode) Color(0xFFFCD34D) else Color(0xFFD97706)
        ReplicaRememberedDeviceConnectionTone.Failed ->
            if (darkMode) Color(0xFFFCA5A5) else Color(0xFFDC2626)
        ReplicaRememberedDeviceConnectionTone.Idle ->
            if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    }
}

private fun shortReplicaPairingFailureReason(errorDetail: String?): String {
    val detail = errorDetail.orEmpty().trim()
    if (detail.isBlank()) {
        return "原因未知"
    }
    val normalized = detail.lowercase()
    return when {
        containsAnyReplica(normalized, "蓝牙未开启") -> "蓝牙未开启"
        containsAnyReplica(normalized, "蓝牙不可用") -> "蓝牙不可用"
        containsAnyReplica(normalized, "权限", "permission", "nearby", "securityexception") -> "权限未允许"
        containsAnyReplica(normalized, "系统热点") -> "系统热点占用"
        containsAnyReplica(normalized, "5ghz", "2.4ghz", "信道", "channel") -> "热点频段不兼容"
        containsAnyReplica(normalized, "热点", "hotspot", "softap", "local-only", "local only") -> "热点创建失败"
        containsAnyReplica(normalized, "发现包", "心跳", "gtdisc", "没有接入", "未接入") -> "未收到设备回连"
        containsAnyReplica(normalized, "蓝牙", "bluetooth", "gatt") -> "蓝牙连接失败"
        else -> detail.lineSequence().firstOrNull().orEmpty().take(36)
    }
}

private fun containsAnyReplica(text: String, vararg keywords: String): Boolean {
    return keywords.any { keyword -> text.contains(keyword) }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        color = HtmlReplicaColors.Primary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.3.sp
    )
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
                thumbColor = Color.White,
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

@Composable
private fun StreamChartReplica(
    darkMode: Boolean,
    points: List<StreamPoint>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.padding(8.dp)) {
        val width = size.width
        val height = size.height
        val gridColor = if (darkMode) Color(0xFF333333) else Color(0xFFE5E7EB)

        for (i in 1 until 4) {
            val y = height * i / 4f
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(width, y),
                strokeWidth = 1f
            )
        }
        for (i in 1 until 8) {
            val x = width * i / 8f
            drawLine(
                color = gridColor,
                start = Offset(x, 0f),
                end = Offset(x, height),
                strokeWidth = 1f
            )
        }

        drawMetricArea(
            points = points,
            width = width,
            height = height,
            max = 1200f,
            selector = { it.kbps },
            color = Color(0x403B82F6)
        )

        drawMetricLine(points, width, height, 100f, { it.total }, Color(0xCC8B5CF6), 2f)
        drawMetricLine(points, width, height, 100f, { it.enc }, Color(0xCCF59E0B), 2f)
        drawMetricLine(points, width, height, 100f, { it.send }, Color(0xCCF43F5E), 2f)
        drawMetricLine(points, width, height, 100f, { it.last }, Color(0xCC06B6D4), 2f)
        drawMetricLine(points, width, height, 60f, { it.fps }, Color(0xE510B981), 2.4f)
        drawMetricLine(points, width, height, 1200f, { it.kbps }, Color(0xFF3B82F6), 3f)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMetricLine(
    points: List<StreamPoint>,
    width: Float,
    height: Float,
    max: Float,
    selector: (StreamPoint) -> Float,
    color: Color,
    strokeWidth: Float
) {
    if (points.isEmpty()) return
    val path = Path()
    points.forEachIndexed { index, point ->
        val x = if (points.size == 1) 0f else width * index / (points.size - 1).toFloat()
        val y = height - ((selector(point) / max).coerceIn(0f, 1f) * height)
        if (index == 0) {
            path.moveTo(x, y)
        } else {
            path.lineTo(x, y)
        }
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMetricArea(
    points: List<StreamPoint>,
    width: Float,
    height: Float,
    max: Float,
    selector: (StreamPoint) -> Float,
    color: Color
) {
    if (points.isEmpty()) return
    val path = Path()
    path.moveTo(0f, height)
    points.forEachIndexed { index, point ->
        val x = if (points.size == 1) 0f else width * index / (points.size - 1).toFloat()
        val y = height - ((selector(point) / max).coerceIn(0f, 1f) * height)
        path.lineTo(x, y)
    }
    path.lineTo(width, height)
    path.close()
    drawPath(path = path, color = color)
}

@Composable
private fun MetricsGridReplica(
    darkMode: Boolean,
    stats: ScreencastStats,
    errors: Long
) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTileReplica(
                title = "FPS (推流帧率)",
                value = String.format("%.1f", stats.fps),
                accent = Color(0xFF10B981),
                darkMode = darkMode,
                modifier = Modifier.weight(1f)
            )
            MetricTileReplica(
                title = "Bitrate (当前码率)",
                value = "${stats.kbps.roundToInt()} kbps",
                accent = Color(0xFF3B82F6),
                darkMode = darkMode,
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTileReplica(
                title = "Last (截屏耗时)",
                value = "${stats.avgCopyMs.roundToInt()} ms",
                accent = Color(0xFF06B6D4),
                darkMode = darkMode,
                modifier = Modifier.weight(1f)
            )
            MetricTileReplica(
                title = "Enc (编码耗时)",
                value = "${stats.avgEncodeMs.roundToInt()} ms",
                accent = Color(0xFFF59E0B),
                darkMode = darkMode,
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTileReplica(
                title = "Send (发送耗时)",
                value = "${stats.avgSendMs.roundToInt()} ms",
                accent = Color(0xFFF43F5E),
                darkMode = darkMode,
                modifier = Modifier.weight(1f)
            )
            MetricTileReplica(
                title = "Total (总计链路)",
                value = "${stats.avgTotalMs.roundToInt()} ms",
                accent = Color(0xFF8B5CF6),
                darkMode = darkMode,
                modifier = Modifier.weight(1f)
            )
        }
        HorizontalDivider(color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column {
                Text(
                    text = "Errors (丢包/错误)",
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = errors.toString(),
                    color = Color(0xFFEF4444),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Icon(
                imageVector = Icons.Default.Speed,
                contentDescription = null,
                tint = if (darkMode) Color(0xFF374151) else Color(0xFFD1D5DB),
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun MetricTileReplica(
    title: String,
    value: String,
    accent: Color,
    darkMode: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = title,
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        Text(
            text = value,
            color = accent,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun ModalInputReplica(
    darkMode: Boolean,
    value: String,
    leading: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (darkMode) Color(0xFF1F2937) else Color(0xFFF9FAFB))
            .border(
                width = 1.dp,
                color = if (darkMode) Color(0xFF374151) else Color(0xFFF3F4F6),
                shape = RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            Text(
                text = leading,
                color = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF4B5563),
                fontWeight = FontWeight.Medium
            )
            Box(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .width(1.dp)
                    .height(20.dp)
                    .background(if (darkMode) Color(0xFF4B5563) else Color(0xFFD1D5DB))
            )
        }
        Text(
            text = value,
            color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
            fontSize = 14.sp
        )
    }
}

private fun pairingStatusSummary(pairingState: PairingUiState): String {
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

private fun pairingDetailRows(pairingState: PairingUiState): List<Pair<String, String>> {
    fun valueOrPending(value: String?): String = value?.takeIf { it.isNotBlank() } ?: "未获取"
    return buildList {
        add("当前阶段" to valueOrPending(pairingState.phaseDetail ?: pairingStatusSummary(pairingState)))
        pairingState.deviceStatusText?.takeIf { it.isNotBlank() }?.let {
            add("设备状态" to it)
        }
        add("ESP32固件版本" to valueOrPending(pairingState.deviceFirmwareVersion))
        add("ESP32构建号" to (pairingState.deviceFirmwareBuild?.toString() ?: "未获取"))
        add("ESP32显示模式" to valueOrPending(deviceDisplayModeText(pairingState.deviceDisplayMode)))
        add("ESP32屏幕亮度" to (pairingState.deviceBrightness?.toString() ?: "未获取"))
        add("ESP32主题状态" to deviceThemeStatusText(pairingState))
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

private fun deviceDisplayModeText(value: String?): String? {
    val mode = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return when (mode.lowercase()) {
        "dashboard", "cluster" -> "仪表模式"
        "stream", "cast", "screencast" -> "投屏模式"
        "ota" -> "OTA模式"
        "settings", "setting" -> "设置模式"
        else -> mode
    }
}

private fun deviceThemeStatusText(pairingState: PairingUiState): String {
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

private fun buildPreviewGpsOverlay(location: Location?): String {
    location ?: return "LAT: --\nLON: --\nALT: --\nSPD: --"
    val speedKmh = location.speed * 3.6f
    return buildString {
        append("LAT: ").append(String.format("%.4f", location.latitude))
        append("\nLON: ").append(String.format("%.4f", location.longitude))
        append("\nALT: ").append(String.format("%.1f", location.altitude)).append("m")
        append("\nSPD: ").append(String.format("%.0f", speedKmh)).append("km/h")
    }
}

private fun buildStreamPoint(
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
