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
internal fun AdvancedWarningModalReplica(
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
            .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
            .nightSurfaceBorder(darkMode, RoundedCornerShape(28.dp))
            .padding(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(34.dp))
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

