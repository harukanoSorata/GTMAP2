/**
 * 单 Activity 入口，承载权限、配对、根组合启动。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import androidx.lifecycle.lifecycleScope
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.content.pm.PackageManager
import android.location.Location
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.MyLocationStyle
import com.amap.api.maps.model.LatLng
import com.amap.api.navi.enums.AMapNaviViewShowMode
import com.amap.api.navi.model.NaviLatLng
import com.amap.api.services.core.AMapException
import com.amap.api.services.core.PoiItem
import com.amap.api.services.poisearch.PoiResult
import com.amap.api.services.poisearch.PoiSearch
import com.gtapp.gtmap.ota.OtaUpdateCoordinator
import com.gtapp.gtmap.ota.RemoteOtaPromptType
import com.gtapp.gtmap.ota.RemoteOtaUpdateCoordinator
import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import com.gtapp.gtmap.device.bikelock.pairing.BikeLockPairingBottomSheet
import com.gtapp.gtmap.device.bikelock.connection.BikeLockProtocol
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingAdapter
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifier
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifierType
import com.gtapp.gtmap.device.tbox.pairing.TboxPairingAdapter
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockStatus
import com.gtapp.gtmap.device.instrument.pairing.InstrumentPairingCode
import com.gtapp.gtmap.device.instrument.connection.internal.PairingStatus
import com.gtapp.gtmap.device.instrument.connection.internal.PairingUiState
import com.gtapp.gtmap.device.instrument.domain.RememberedInstrumentDevice
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteDisplayMode
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import com.gtapp.gtmap.device.core.ScannedDeviceCode
import com.gtapp.gtmap.device.core.DevicePairingResult
import com.gtapp.gtmap.device.core.parseScannedDeviceCode
import com.gtapp.gtmap.garage.navigation.FormalDeviceModules
import com.gtapp.gtmap.garage.navigation.PairingFailureAdvice
import com.gtapp.gtmap.garage.navigation.PairingReadinessAction
import com.gtapp.gtmap.garage.navigation.PairingReadinessCheck
import com.gtapp.gtmap.garage.navigation.SystemCapabilityInspector
import com.gtapp.gtmap.phone.PhoneStatusCoordinator
import com.gtapp.gtmap.screencast.CaptureMode
import com.gtapp.gtmap.screencast.ScreencastConfig
import com.gtapp.gtmap.screencast.ScreencastProtocol
import com.gtapp.gtmap.screencast.ScreenCaptureService
import com.gtapp.gtmap.screencast.ScreenCaptureToken
import com.gtapp.gtmap.screencast.ScreencastSession
import com.gtapp.gtmap.screencast.TransportMode
import com.gtapp.gtmap.ui.theme.GTMAPTheme
import com.gtapp.gtmap.update.AppUpdateCoordinator
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.regex.Pattern
import kotlin.coroutines.resume
import kotlin.math.roundToInt

internal const val ENABLE_PAIRING_FAILURE_ERROR_PROMPTS = false
internal const val ENABLE_PAIRING_CONNECTED_PROMPTS = false

internal typealias ConnectedWifiBand = SystemCapabilityInspector.WifiBand

class MainActivity : ComponentActivity() {
    internal val hasLocationPermissionState = mutableStateOf(false)
    internal val promptState = mutableStateOf<AppPromptState?>(null)

    /** 错误弹窗闸门：瞬时/连接类错误需要重复出现并等 10s 才弹。 */
    internal val errorPromptGate = AppErrorPromptGate(lifecycleScope)
    internal val permissionRefreshTick = mutableStateOf(0)
    internal var searchRequestId = 0
    internal val locationPermissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )
    internal var bikeLockBondReceiverRegistered = false
    internal var awaitingBikeLockSystemPairing = false
    internal var pendingBikeLockBondAddress: String? = null
    internal var bikeLockPairingSheet: BikeLockPairingBottomSheet? = null

    internal val bikeLockBondReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            val device = intent.bluetoothDeviceExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
            val expectedAddress = pendingBikeLockBondAddress ?: return
            if (!device.address.equals(expectedAddress, ignoreCase = true)) return

            when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                BluetoothDevice.BOND_BONDED -> {
                    pendingBikeLockBondAddress = null
                    FormalDeviceModules.supportedBikeLock(device, assumeBikeLock = true)?.let { lock ->
                        FormalDeviceModules.importBondedBikeLock(lock)
                        FormalDeviceModules.connectSavedBikeLock(
                            FormalDeviceModules.bikeLockState.value.savedDevices.firstOrNull {
                                it.address.equals(lock.address, ignoreCase = true)
                            } ?: return@let
                        )
                    }
                }

                BluetoothDevice.BOND_NONE -> {
                    pendingBikeLockBondAddress = null
                    awaitingBikeLockSystemPairing = false
                    showPrompt(
                        AppPromptState(
                            title = "蓝牙车锁配对未完成",
                            message = "请让车锁保持配对模式后重试。",
                            tone = AppPromptTone.Warning
                        )
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission") // entry flow verifies BLUETOOTH_CONNECT before launch
    internal val bikeLockAssociationLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) {
                awaitingBikeLockSystemPairing = false
                return@registerForActivityResult
            }

            val device = result.data?.bluetoothDeviceExtra(CompanionDeviceManager.EXTRA_DEVICE)
            if (device == null) {
                awaitingBikeLockSystemPairing = false
                showPrompt(
                    AppPromptState(
                        title = "未获取到蓝牙设备",
                        message = "请重新打开系统蓝牙配对界面后再试。",
                        tone = AppPromptTone.Warning
                    )
                )
                return@registerForActivityResult
            }

            val lock = FormalDeviceModules.supportedBikeLock(device, assumeBikeLock = true)
            if (lock == null) {
                awaitingBikeLockSystemPairing = false
                return@registerForActivityResult
            }

            if (runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE) == BluetoothDevice.BOND_BONDED) {
                FormalDeviceModules.importBondedBikeLock(lock)
                FormalDeviceModules.connectSavedBikeLock(
                    FormalDeviceModules.bikeLockState.value.savedDevices.firstOrNull {
                        it.address.equals(lock.address, ignoreCase = true)
                    } ?: return@registerForActivityResult
                )
                return@registerForActivityResult
            }

            pendingBikeLockBondAddress = device.address
            val bondRequested = runCatching { device.createBond() }.getOrDefault(false)
            if (!bondRequested && runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE) == BluetoothDevice.BOND_BONDED) {
                pendingBikeLockBondAddress = null
                FormalDeviceModules.importBondedBikeLock(lock)
                FormalDeviceModules.connectSavedBikeLock(
                    FormalDeviceModules.bikeLockState.value.savedDevices.firstOrNull {
                        it.address.equals(lock.address, ignoreCase = true)
                    } ?: return@registerForActivityResult
                )
            } else if (!bondRequested && runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE) != BluetoothDevice.BOND_BONDING) {
                pendingBikeLockBondAddress = null
                awaitingBikeLockSystemPairing = false
                showPrompt(
                    AppPromptState(
                        title = "无法发起系统配对",
                        message = "请在系统蓝牙设置中完成 ${lock.name} 的配对后，再返回本页添加。",
                        tone = AppPromptTone.Warning,
                        confirmLabel = "打开蓝牙设置",
                        dismissLabel = "取消",
                        onConfirm = {
                            awaitingBikeLockSystemPairing = true
                            openBluetoothSettings()
                        }
                    )
                )
            }
        }

    internal val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = locationPermissions.any { result[it] == true }
            hasLocationPermissionState.value = granted
            permissionRefreshTick.value += 1
            if (!granted) {
                showLocationPermissionPrompt()
            } else {
                RideNaviSession.onLocationPermissionAvailable(applicationContext)
            }
        }

    internal val startupPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            hasLocationPermissionState.value = hasLocationPermission()
            permissionRefreshTick.value += 1
            if (hasLocationPermission()) {
                RideNaviSession.onLocationPermissionAvailable(applicationContext)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RideNaviSession.ensureInitialized(applicationContext)
        FormalDeviceModules.initializeBikeLock(applicationContext)
        FormalDeviceModules.initializeTbox(applicationContext)
        registerBikeLockBondReceiver()
        SettingsStore.enforceCastRoiDisabled(applicationContext)
        requestStartupPermissions()
        setContent { this@MainActivity.MainActivityRoot() }
    }

    override fun onStop() {
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        hasLocationPermissionState.value = hasLocationPermission()
        permissionRefreshTick.value += 1
    }

    override fun onDestroy() {
        if (bikeLockBondReceiverRegistered) {
            runCatching { unregisterReceiver(bikeLockBondReceiver) }
            bikeLockBondReceiverRegistered = false
        }
        super.onDestroy()
    }

    internal fun openBluetoothSettings() =
        SystemSettingsLauncher.openBluetoothSettings(this)
    internal fun openLocationSettings() =
        SystemSettingsLauncher.openLocationSettings(this)
    internal fun openWirelessSettings() =
        SystemSettingsLauncher.openWirelessSettings(this)
    internal fun launchIntentSafely(
        intent: Intent,
        fallback: (() -> Unit)? = null,
        launcher: ((Intent) -> Unit)? = null
    ) = SystemSettingsLauncher.launchIntentSafely(this, intent, fallback, launcher)
    internal fun performPoiSearch(
        keyword: String,
        onResult: (List<SearchResultItem>) -> Unit,
        onError: (String) -> Unit
    ) {
        val trimmedKeyword = keyword.trim()
        if (trimmedKeyword.isEmpty()) {
            onError(getString(R.string.error_search_empty))
            return
        }

        val query = PoiSearch.Query(trimmedKeyword, "", "")
        query.pageSize = 20
        query.pageNum = 0
        val search = PoiSearch(this, query)
        search.setOnPoiSearchListener(object : PoiSearch.OnPoiSearchListener {
            override fun onPoiSearched(result: PoiResult?, rCode: Int) {
                runOnUiThread {
                    if (rCode != AMapException.CODE_AMAP_SUCCESS || result == null) {
                        onError(getString(R.string.error_search_failed, rCode))
                        return@runOnUiThread
                    }
                    val items = result.pois.orEmpty()
                    onResult(items.mapNotNull { it.toSearchResult() })
                }
            }

            override fun onPoiItemSearched(item: PoiItem?, rCode: Int) {
            }
        })
        search.searchPOIAsyn()
    }

    internal fun startRideNavigation(
        destination: SearchResultItem,
        preferSecondaryOnly: Boolean = false
    ): Boolean {
        if (!isInstrumentConnected()) {
            showInfoPrompt(
                title = "请先连接仪表",
                message = "请靠近仪表并确认仪表已开机后再开始导航。",
                tone = AppPromptTone.Warning,
            )
            return false
        }
        if (preferSecondaryOnly) {
            val started = RideNaviSession.requestNavigation(
                context = applicationContext,
                destination = NaviLatLng(destination.lat, destination.lng),
                hasLocationPermission = hasLocationPermission(),
                requiredViewId = RideNaviPresentation.VIEW_ID
            )
            if (!started) {
                showInfoPrompt(
                    title = "导航初始化失败",
                    message = getString(R.string.navi_init_failed)
                )
            }
            return started
        }
        val intent = Intent(this, RideNaviActivity::class.java).apply {
            putExtra(RideNaviActivity.EXTRA_END_LAT, destination.lat)
            putExtra(RideNaviActivity.EXTRA_END_LNG, destination.lng)
        }
        startActivity(intent)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        return true
    }
}
