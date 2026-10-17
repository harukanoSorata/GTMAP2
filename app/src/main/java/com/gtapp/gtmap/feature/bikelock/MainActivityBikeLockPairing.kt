/**
 * MainActivity 的车锁配对扩展。
 *
 * 边界：Compose/UI feature；业务通过容器/服务注入。
 */
package com.gtapp.gtmap
import android.Manifest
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

internal fun MainActivity.registerBikeLockBondReceiver() {
    if (bikeLockBondReceiverRegistered) return
    val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.registerReceiver(
                this,
                bikeLockBondReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } else {
            registerReceiver(bikeLockBondReceiver, filter)
        }
        bikeLockBondReceiverRegistered = true
    }
}

internal fun MainActivity.offerSystemBikeLockForAdding(lock: BikeLockDevice) {
    awaitingBikeLockSystemPairing = false
    val saved = FormalDeviceModules.importBondedBikeLock(lock)
    if (saved != null) {
        // 配对流程完成后直接连接并写入车库，不再用可取消弹窗拦截旧车。
        FormalDeviceModules.connectSavedBikeLock(saved)
    }
}

internal fun MainActivity.showBikeLockPairingSettingsFallback(message: String) {
    awaitingBikeLockSystemPairing = false
    pendingBikeLockBondAddress = null
    showPrompt(
        AppPromptState(
            title = "系统配对不可用",
            message = message,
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

internal fun MainActivity.startBikeLockPairingSheet(
    onBonded: (BikeLockDevice) -> Unit = { lock -> offerSystemBikeLockForAdding(lock) },
) {
    if (isFinishing || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed)) return
    bikeLockPairingSheet?.dismiss()
    val sheet = BikeLockPairingBottomSheet(this) { device ->
        onBonded(device)
    }
    bikeLockPairingSheet = sheet
    sheet.setOnDismissListener {
        if (bikeLockPairingSheet === sheet) bikeLockPairingSheet = null
    }
    sheet.show()
}

internal fun MainActivity.startSystemBikeLockPairing() {
    if (missingBikeLockRuntimePermissions().isNotEmpty()) {
        showPrompt(
            AppPromptState(
                title = "需要蓝牙权限",
                message = "请允许附近设备权限后再配对蓝牙车锁。",
                tone = AppPromptTone.Warning
            )
        )
        return
    }
    val adapter = getSystemService(BluetoothManager::class.java)?.adapter
    if (adapter?.isEnabled != true) {
        showPrompt(
            AppPromptState(
                title = "请先开启蓝牙",
                message = "开启系统蓝牙后再开始配对。",
                tone = AppPromptTone.Warning,
                confirmLabel = "打开蓝牙设置",
                dismissLabel = "取消",
                onConfirm = { openBluetoothSettings() }
            )
        )
        return
    }

    awaitingBikeLockSystemPairing = true
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        showBikeLockPairingSettingsFallback("当前系统不支持应用内设备选择，请在蓝牙设置中完成配对。")
        return
    }

    val manager = getSystemService(CompanionDeviceManager::class.java)
    if (manager == null) {
        showBikeLockPairingSettingsFallback("当前手机无法打开应用内蓝牙设备选择器。")
        return
    }

    val requestBuilder = AssociationRequest.Builder()
        .addDeviceFilter(
            BluetoothDeviceFilter.Builder()
                .setNamePattern(Pattern.compile("^(DEV|CAR|YAKA).*", Pattern.CASE_INSENSITIVE))
                .build()
        )
    runCatching { ParcelUuid.fromString(BikeLockProtocol.SERVICE_UUID) }
        .getOrNull()
        ?.let { serviceUuid ->
            requestBuilder.addDeviceFilter(
                BluetoothDeviceFilter.Builder()
                    .addServiceUuid(serviceUuid, null)
                    .build()
            )
        }
    val request = requestBuilder
        .setSingleDevice(true)
        .build()

    runCatching {
        manager.associate(
            request,
            object : CompanionDeviceManager.Callback() {
                override fun onDeviceFound(chooserLauncher: android.content.IntentSender) {
                    runCatching {
                        bikeLockAssociationLauncher.launch(
                            IntentSenderRequest.Builder(chooserLauncher).build()
                        )
                    }.onFailure {
                        showBikeLockPairingSettingsFallback("系统设备选择器无法启动，请在蓝牙设置中完成配对。")
                    }
                }

                override fun onFailure(error: CharSequence?) {
                    showBikeLockPairingSettingsFallback(
                        error?.takeIf { it.isNotBlank() }?.toString()
                            ?: "系统未能打开蓝牙设备选择器。"
                    )
                }
            },
            Handler(Looper.getMainLooper())
        )
    }.onFailure {
        showBikeLockPairingSettingsFallback("系统设备选择器启动失败，请在蓝牙设置中完成配对。")
    }
}

internal fun MainActivity.offerNewlyBondedBikeLockIfAvailable() {
    if (missingBikeLockRuntimePermissions().isNotEmpty()) return
    FormalDeviceModules.syncBondedLocks()
}

internal fun Intent.bluetoothDeviceExtra(key: String): BluetoothDevice? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(key, BluetoothDevice::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra(key)
    }
}

