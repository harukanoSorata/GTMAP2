/**
 * 连接状态、仪表配网对话框与扫描选项 UI。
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
import com.journeyapps.barcodescanner.ScanOptions

@Composable
internal fun ExpandableLikeRow(
    darkMode: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onClick)
                        .padding(vertical = 4.dp)
                } else {
                    Modifier
                }
            ),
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
        if (onClick != null) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowRight,
                contentDescription = null,
                tint = Color(0xFF9CA3AF)
            )
        }
    }
}

@Composable
internal fun ConnectionStatusScreenReplica(
    darkMode: Boolean,
    pairingState: PairingUiState,
    onBack: () -> Unit
) {
    FullScreenPanel(
        darkMode = darkMode,
        title = "联机状态",
        titleColor = if (darkMode) Color.White else Color(0xFF111827),
        onBack = onBack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .padding(bottom = 24.dp)
        ) {
            HtmlCard(
                darkMode = darkMode,
                contentPadding = 16.dp,
                cornerRadius = 18.dp
            ) {
                SectionTitle(text = "投屏仪表连接信息")
                pairingDetailRows(pairingState).forEachIndexed { index, (label, value) ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 12.dp),
                            color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFF3F4F6)
                        )
                    }
                    ConnectionStatusRowReplica(
                        darkMode = darkMode,
                        label = label,
                        value = value,
                        icon = connectionStatusIcon(label)
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionStatusRowReplica(
    darkMode: Boolean,
    label: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = HtmlReplicaColors.Primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(19.dp)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp)
        ) {
            Text(
                text = label,
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = value,
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 5.dp)
            )
        }
    }
}

private fun connectionStatusIcon(label: String) = when {
    label == "当前阶段" -> Icons.Default.Speed
    label == "设备状态" -> Icons.Default.Info
    label == "投屏仪表固件版本" -> Icons.Default.Description
    label == "投屏仪表构建号" -> Icons.Default.Tune
    label == "投屏仪表显示模式" -> Icons.Default.Cast
    label == "投屏仪表屏幕亮度" -> Icons.Default.WbSunny
    label == "投屏仪表主题状态" -> Icons.Default.Palette
    label == "错误原因" -> Icons.Default.Warning
    label == "热点名称" -> Icons.Default.Wifi
    label == "热点密码" -> Icons.Default.Lock
    label == "设备标识" -> Icons.Default.QrCodeScanner
    label == "蓝牙地址" -> Icons.Default.Bluetooth
    label == "Wi-Fi 地址" -> Icons.Default.Wifi
    label == "设备地址" -> Icons.Default.Link
    else -> Icons.Default.Info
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
    device: RememberedInstrumentDevice,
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
        ReplicaRememberedDeviceConnectionTone.Connected -> HtmlReplicaColors.Primary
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
internal fun InstrumentProvisioningDialog(
    darkMode: Boolean,
    pairingState: PairingUiState,
) {
    CenterModal(
        darkMode = darkMode,
        onDismiss = {},
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(if (darkMode) HtmlReplicaColors.PanelDark else HtmlReplicaColors.PanelLight)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "正在配网投屏仪表",
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(14.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(34.dp),
                color = HtmlReplicaColors.Primary,
                strokeWidth = 3.dp,
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = pairingStatusSummary(pairingState),
                color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                fontSize = 14.sp,
            )
            pairingState.phaseDetail?.takeIf { it.isNotBlank() }?.let { phase ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = phase,
                    color = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

internal fun buildPairingScanOptions(
    prompt: String,
    tboxOnly: Boolean = false,
    instrumentOnly: Boolean = false,
): ScanOptions {
    return ScanOptions().apply {
        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        setPrompt(prompt)
        setBeepEnabled(false)
        setCaptureActivity(QrScanActivity::class.java)
        setOrientationLocked(true)
        addExtra(QrScanActivity.EXTRA_TBOX_ONLY, tboxOnly)
        addExtra(QrScanActivity.EXTRA_INSTRUMENT_ONLY, instrumentOnly)
    }
}
