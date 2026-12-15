/**
 * 厂商车锁品牌页入口。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import android.graphics.BitmapFactory
import android.location.Location
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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

internal data class BikeLockBrandPageArgs(
    val darkMode: Boolean,
    val vehicleName: String,
    val isTbox: Boolean = false,
    val vehicleModelCode: String?,
    val vehicleBrand: String?,
    val vehicleVersion: Int?,
    val hostsUpVersion: Int?,
    val identityRefreshing: Boolean,
    val poweredOn: Boolean?,
    val doorsLocked: Boolean?,
    val tailgateOpen: Boolean?,
    val vehicleStateRefreshing: Boolean,
    val communicationLogs: List<String>,
    val showCommunicationLogs: Boolean,
    val tailgateCooldownRemaining: Int,
    val imageAsset: String?,
    val connectionStatus: String? = null,
    /** Presence and live transport state are kept separate from BCM state. */
    val hasBikeLockModule: Boolean = false,
    val bluetoothConnected: Boolean = false,
    val bluetoothConnecting: Boolean = false,
    val tboxOnline: Boolean = false,
    val hasInstrumentModule: Boolean = false,
    val instrumentConnected: Boolean = false,
    val instrumentConnecting: Boolean = false,
    val currentLocation: Location? = null,
    val hasLocationPermission: Boolean = false,
    val onRefreshIdentity: () -> Unit,
    val tboxLatitude: Double? = null,
    val tboxLongitude: Double? = null,
    val tboxLocationRefreshing: Boolean = false,
    val tboxLocationUpdatedAt: Long? = null,
    val onRefreshTboxLocation: () -> Unit = {},
    val hasTboxModule: Boolean = false,
    val tboxSerial: String? = null,
    val tboxDeviceId: String? = null,
    val tboxHostProductCode: String? = null,
    val tboxHostModelCode: String? = null,
    val tboxHostVersion: String? = null,
    val onBindTbox: () -> Unit = {},
    val onUnbindTbox: () -> Unit = {},
    val onQueryTboxIdentity: () -> Unit = {},
    val onQueryTboxStatus: () -> Unit = {},
    val onQueryTboxSettings: () -> Unit = {},
    val onQueryTboxFirmware: () -> Unit = {},
    val onQueryTpms: () -> Unit = {},
    val onQueryTboxField: (String) -> Unit = {},
    val onPairTbox: (String) -> Unit = {},
    val hostSettings: HostSettingsSnapshot? = null,
    val hostSettingsLastSetAt: Map<Int, Long> = emptyMap(),
    val hostSettingsLastUpdatedAt: Long? = null,
    val hostSettingFailures: Map<Int, String> = emptyMap(),
    val hostSettingsLoading: Boolean = false,
    val onRefreshHostSettings: () -> Unit = {},
    val onSetHostSetting: (command: Int, value: Int) -> Unit = { _, _ -> },
    val onPairHost: (String) -> Unit = {},
    val onPairHostWithResult: (String, (Boolean) -> Unit) -> Unit = { _, _ -> },
    val onSetBleModuleName: (String) -> Unit = {},
    val onSyncTpms: () -> Unit = {},
    val onSyncTboxTime: () -> Unit = {},
    val onRebootTbox: () -> Unit = {},
    val onSetTboxLocationInterval: (Int) -> Unit = {},
    val onSetTboxHeartbeatInterval: (Int) -> Unit = {},
    val telemetry: VehicleTelemetry = VehicleTelemetry(),
    val instrumentDeviceId: String? = null,
    val onBindInstrument: () -> Unit = {},
    /** Starts Bluetooth lock discovery and attaches the selected lock to this vehicle. */
    val onBindBikeLock: () -> Unit = {},
    /** Scans a code and attaches the detected module to this existing vehicle. */
    val onBindVehicleModule: () -> Unit = {},
    val instrumentSearchKeyword: String = "",
    val instrumentSearchResults: List<SearchResultItem> = emptyList(),
    val instrumentSearching: Boolean = false,
    val instrumentSearchError: String? = null,
    val instrumentSearchPerformed: Boolean = false,
    val selectedInstrumentDestination: SearchResultItem? = null,
    val instrumentNavigationPlanned: Boolean = false,
    val onInstrumentSearchKeywordChange: (String) -> Unit = {},
    val onSelectInstrumentResult: (SearchResultItem) -> Unit = {},
    val onRequestInstrumentNavigation: () -> Unit = {},
    val onCancelInstrumentNavigation: () -> Unit = {},
    val onUnbindInstrument: () -> Unit = {},
    val hasVehicleControlModule: Boolean = true,
    val onSendCommand: (command: Int, value: Int) -> Unit,
    val onSendSetting: (settingId: String, command: Int, value: Int) -> Unit,
    val onOpenSettings: () -> Unit,
    val onBack: () -> Unit = {},
    val hideBottomNavigation: Boolean = false
)

internal data class BikeLockCommandSpec(val command: Int, val value: Int)

/**
 * Dispatches to a real vendor page. There is deliberately no template-driven control fallback
 * here: an unknown identity gets an explicit unsupported page instead of guessed commands.
 */
@Composable
internal fun BikeLockBrandScreen(args: BikeLockBrandPageArgs) {
    if (!args.hasVehicleControlModule) {
        BikeLockInstrumentOnlyPage(args)
        return
    }
    // GT13 is the current product code; keep GT12 as a legacy alias so an
    // already-persisted GT12 row still opens the same page.
    if (args.vehicleModelCode?.trim()?.uppercase() in setOf("GT13", "GT12")) {
        Gt13BikeLockPage(args)
        return
    }
    when (args.vehicleBrand?.trim()?.uppercase()) {
        "DW" -> DwBikeLockPage(args)
        "TN" -> TnBikeLockPage(args)
        "ZD" -> ZdBikeLockPage(args)
        "KY" -> KyBikeLockPage(args)
        "GT" -> GtBikeLockPage(args)
        "QT" -> QtBikeLockPage(args)
        "WS" -> WsBikeLockPage(args)
        "TY" -> TyBikeLockPage(args)
        "CF" -> CfBikeLockPage(args)
        "BN" -> BnBikeLockPage(args)
        else -> BikeLockUnsupportedPage(args)
    }
}

internal fun BikeLockBrandPageArgs.commandIcon(id: String): ImageVector = when {
    id.contains("power", ignoreCase = true) || id.contains("blackout", ignoreCase = true) -> Icons.Default.PowerSettingsNew
    id.contains("door", ignoreCase = true) || id.contains("lock", ignoreCase = true) -> Icons.Default.Lock
    id.contains("key", ignoreCase = true) || id.contains("nfc", ignoreCase = true) -> Icons.Default.Key
    else -> Icons.Default.Tune
}
