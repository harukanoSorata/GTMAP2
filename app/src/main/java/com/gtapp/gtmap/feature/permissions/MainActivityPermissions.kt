/**
 * 权限申请、检查、系统设置跳转与权限目录。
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

internal fun MainActivity.requestStartupPermissions() {
    val permissions = startupRuntimePermissions().filter { permission ->
        !hasPermission(permission) && !SettingsStore.hasRequestedPermission(this, permission)
    }.toTypedArray()
    if (permissions.isEmpty()) return
    markPermissionsRequested(permissions)
    startupPermissionLauncher.launch(permissions)
}

internal fun MainActivity.startupRuntimePermissions(): Array<String> {
    val permissions = linkedSetOf<String>()
    permissions += Manifest.permission.ACCESS_FINE_LOCATION
    permissions += Manifest.permission.ACCESS_COARSE_LOCATION
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        permissions += Manifest.permission.BLUETOOTH_SCAN
        permissions += Manifest.permission.BLUETOOTH_CONNECT
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        permissions += Manifest.permission.NEARBY_WIFI_DEVICES
        permissions += Manifest.permission.CAMERA
        permissions += Manifest.permission.POST_NOTIFICATIONS
    } else {
        permissions += Manifest.permission.CAMERA
    }
    return permissions.toTypedArray()
}

internal fun MainActivity.ensureLocationPermission() {
    if (hasLocationPermission()) {
        hasLocationPermissionState.value = true
        RideNaviSession.onLocationPermissionAvailable(applicationContext)
    } else {
        markPermissionsRequested(locationPermissions)
        locationPermissionLauncher.launch(locationPermissions)
    }
}

internal fun MainActivity.hasLocationPermission() =
    PermissionQueries.hasLocationPermission(this, locationPermissions)
internal fun MainActivity.hasFineLocationPermission() =
    PermissionQueries.hasFineLocationPermission(this)
internal fun MainActivity.missingPairingRuntimePermissions() =
    PermissionQueries.missingPairingRuntimePermissions(this)
internal fun MainActivity.missingBikeLockRuntimePermissions() =
    PermissionQueries.missingBikeLockRuntimePermissions(this)
internal fun MainActivity.buildPairingReadinessCheck(): PairingReadinessCheck {
    // 统一的配网前体检：先处理可弹系统授权框的问题，再处理系统总开关和热点占用。
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.None,
            title = "系统版本过低",
            message = "APP 本地热点配网需要 Android 8.0 或更高版本。当前系统无法创建给仪表使用的本地热点。",
        )
    }

    val missingPermissions = missingPairingRuntimePermissions()
    if (missingPermissions.isNotEmpty()) {
        val openSettings = shouldOpenPermissionSettings(missingPermissions)
        return PairingReadinessCheck(
            ready = false,
            action = if (openSettings) {
                PairingReadinessAction.OpenAppPermissionSettings
            } else {
                PairingReadinessAction.RequestRuntimePermissions
            },
            title = "需要设备连接权限",
            message = pairingPermissionMessage(missingPermissions),
            confirmLabel = if (openSettings) "去设置" else "开启权限",
            missingPermissions = missingPermissions
        )
    }

    val bluetoothAdapter = getSystemService(BluetoothManager::class.java)?.adapter
    if (bluetoothAdapter == null) {
        return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.None,
            title = "蓝牙不可用",
            message = "这台手机没有可用的蓝牙适配器，无法通过 BLE 向设备下发配网信息。"
        )
    }
    if (!isBluetoothEnabled(bluetoothAdapter)) {
        return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.RequestEnableBluetooth,
            title = "需要开启蓝牙",
            message = "设备配网需要手机蓝牙保持开启。请在系统弹窗中允许开启蓝牙，然后回到 APP 继续连接。",
            confirmLabel = "开启蓝牙"
        )
    }

    if (!isLocationServicesEnabled()) {
        return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.OpenLocationSettings,
            title = "需要开启定位服务",
            message = "部分安卓版本和国产 ROM 在创建手机本地热点或发现附近设备时要求系统定位服务保持开启。请打开定位后返回 APP。",
            confirmLabel = "去开启"
        )
    }

    when (connectedWifiBand()) {
        ConnectedWifiBand.Disabled,
        ConnectedWifiBand.Band2G4 -> Unit
        ConnectedWifiBand.Band5G,
        ConnectedWifiBand.Band6G -> return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.OpenWirelessSettings,
            title = "当前 Wi-Fi 频段不兼容",
            message = "投屏仪表只支持 2.4GHz 网络。当前手机连接的是 5GHz 或 6GHz Wi-Fi，请切换到 2.4GHz，或关闭 Wi-Fi 后再继续。",
            confirmLabel = "打开无线设置"
        )
        ConnectedWifiBand.Unknown -> return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.OpenWirelessSettings,
            title = "无法确认 Wi-Fi 频段",
            message = "当前无法确认手机连接的 Wi-Fi 是否为 2.4GHz。为避免投屏仪表配网失败，请切换到明确的 2.4GHz 网络，或关闭 Wi-Fi 后再继续。",
            confirmLabel = "打开无线设置"
        )
    }

    if (isUserHotspotEnabledCompat()) {
        return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.OpenWirelessSettings,
            title = "请关闭系统热点",
            message = "手机系统热点正在占用网络共享能力，APP 无法创建用于投屏仪表配网的本地热点。请关闭系统热点后返回 APP。",
            confirmLabel = "去关闭"
        )
    }

    return PairingReadinessCheck(ready = true)
}

internal fun MainActivity.showPairingReadinessPrompt(
    check: PairingReadinessCheck,
    onRequestPermissions: ((List<String>) -> Unit)?,
    onRequestBluetooth: (() -> Unit)?
) {
    if (check.ready) {
        return
    }
    showPrompt(
        AppPromptState(
            title = check.title,
            message = check.message,
            tone = AppPromptTone.Warning,
            confirmLabel = check.confirmLabel,
            dismissLabel = "稍后",
            onConfirm = {
                when (check.action) {
                    PairingReadinessAction.None -> Unit
                    PairingReadinessAction.RequestRuntimePermissions -> {
                        onRequestPermissions?.invoke(check.missingPermissions)
                    }
                    PairingReadinessAction.RequestEnableBluetooth -> {
                        onRequestBluetooth?.invoke() ?: openBluetoothSettings()
                    }
                    PairingReadinessAction.OpenBluetoothSettings -> {
                        openBluetoothSettings()
                    }
                    PairingReadinessAction.OpenLocationSettings -> {
                        openLocationSettings()
                    }
                    PairingReadinessAction.OpenWirelessSettings -> {
                        openWirelessSettings()
                    }
                    PairingReadinessAction.OpenAppPermissionSettings -> {
                        openPermissionSettings(permissionTypeFor(check.missingPermissions))
                    }
                }
            }
        )
    )
}

internal fun MainActivity.showPairingFailurePrompt(
    advice: PairingFailureAdvice,
    onRequestBluetooth: (() -> Unit)?
) {
    showPrompt(
        AppPromptState(
            title = advice.title,
            message = advice.message,
            tone = AppPromptTone.Warning,
            confirmLabel = advice.confirmLabel,
            dismissLabel = advice.dismissLabel,
            onConfirm = {
                when (advice.action) {
                    PairingReadinessAction.None -> Unit
                    PairingReadinessAction.RequestRuntimePermissions -> Unit
                    PairingReadinessAction.RequestEnableBluetooth -> {
                        onRequestBluetooth?.invoke() ?: openBluetoothSettings()
                    }
                    PairingReadinessAction.OpenBluetoothSettings -> {
                        openBluetoothSettings()
                    }
                    PairingReadinessAction.OpenLocationSettings -> {
                        openLocationSettings()
                    }
                    PairingReadinessAction.OpenWirelessSettings -> {
                        openWirelessSettings()
                    }
                    PairingReadinessAction.OpenAppPermissionSettings -> {
                        openPermissionSettings(
                            advice.permissionType ?: ManagedPermissionType.BluetoothConnect
                        )
                    }
                }
            }
        )
    )
}

internal fun MainActivity.buildPairingFailureAdvice(
    errorDetail: String?,
    phaseDetail: String?
): PairingFailureAdvice? {
    val rawDetail = errorDetail.orEmpty().trim()
    if (rawDetail.isBlank()) {
        return null
    }
    val normalized = "$rawDetail\n${phaseDetail.orEmpty()}".lowercase()
    val detailLine = localizedPairingFailureDetail(rawDetail)
    val domesticPhoneHint =
        "如果是荣耀、华为、OPPO、vivo、iQOO、中兴、小米或澎湃系统机型，系统可能会拦截本地热点。请开启飞行模式，再手动打开蓝牙，回到本应用重新连接。"

    return when {
        containsAny(normalized, "权限", "permission", "securityexception", "nearby", "附近设备") ->
            PairingFailureAdvice(
                title = "设备连接权限异常",
                message = "手机系统没有放行设备连接所需权限，配网流程已停止。请打开本应用权限，允许蓝牙连接、附近设备和定位权限后重试。$detailLine",
                action = PairingReadinessAction.OpenAppPermissionSettings,
                confirmLabel = "打开权限设置",
                dismissLabel = "稍后",
                permissionType = ManagedPermissionType.BluetoothConnect
            )

        containsAny(normalized, "蓝牙未开启", "bluetooth is turned off", "需要开启蓝牙") ->
            PairingFailureAdvice(
                title = "需要开启蓝牙",
                message = "仪表配网需要手机蓝牙保持开启。请开启蓝牙后回到本应用重试。$detailLine",
                action = PairingReadinessAction.RequestEnableBluetooth,
                confirmLabel = "开启蓝牙",
                dismissLabel = "稍后"
            )

        containsAny(normalized, "蓝牙不可用", "bluetooth unavailable") ->
            PairingFailureAdvice(
                title = "蓝牙不可用",
                message = "当前手机没有可用的蓝牙连接能力，无法向仪表发送配网信息。请重启蓝牙或重启手机后再试。$detailLine",
                action = PairingReadinessAction.OpenBluetoothSettings,
                confirmLabel = "打开蓝牙设置",
                dismissLabel = "稍后"
            )

        containsAny(
            normalized,
            "发现包",
            "gtdisc",
            "心跳",
            "局域网",
            "探测",
            "没有接入手机热点",
            "wi-fi 没有接入",
            "wifi 没有接入",
            "wi-fi 连接失败",
            "wifi 连接失败",
            "无线网络没有接入",
            "无线网络未接入",
            "无线网络连接失败"
        ) ->
            PairingFailureAdvice(
                title = "仪表没有接入手机热点",
                message = "手机已经把配网信息发给仪表，但没有收到仪表回连成功的信号。请确认手机热点没有被系统关闭，并让仪表靠近手机后重试。$domesticPhoneHint$detailLine",
                action = PairingReadinessAction.OpenWirelessSettings,
                confirmLabel = "打开无线设置",
                dismissLabel = "稍后"
            )

        containsAny(
            normalized,
            "热点",
            "hotspot",
            "local-only",
            "local only",
            "tethering",
            "channel",
            "ssid",
            "softap",
            "5ghz",
            "2.4ghz",
            "无线网络服务"
        ) ->
            PairingFailureAdvice(
                title = "手机热点创建失败",
                message = "本应用没有成功创建给仪表使用的本地热点。请先关闭手机无线网络、系统个人热点和网络共享，再回到本应用重试。$domesticPhoneHint$detailLine",
                action = PairingReadinessAction.OpenWirelessSettings,
                confirmLabel = "打开无线设置",
                dismissLabel = "稍后"
            )

        containsAny(normalized, "蓝牙", "低功耗蓝牙", "bluetooth", "gatt", "characteristic", "状态码 133") ->
            PairingFailureAdvice(
                title = "蓝牙连接失败",
                message = "手机蓝牙没有稳定连接到仪表。请让手机靠近仪表，关闭再打开蓝牙后重试；如果仍然失败，可以开启飞行模式，再手动打开蓝牙重新连接。$detailLine",
                action = PairingReadinessAction.OpenBluetoothSettings,
                confirmLabel = "打开蓝牙设置",
                dismissLabel = "稍后"
            )

        else ->
            PairingFailureAdvice(
                title = "设备连接失败",
                message = "本次连接没有完成。请确认仪表已开机、靠近手机，并关闭手机无线网络/系统热点后重试；如果仍失败，可以开启飞行模式，再手动打开蓝牙重新连接。$detailLine",
                action = PairingReadinessAction.OpenWirelessSettings,
                confirmLabel = "打开无线设置",
                dismissLabel = "稍后"
            )
    }
}

internal fun MainActivity.localizedPairingFailureDetail(detail: String): String {
    val trimmed = detail.trim()
    if (trimmed.isBlank() || trimmed.none { it in '\u4e00'..'\u9fff' }) {
        return ""
    }
    return "\n\n当前失败信息：$trimmed"
}

internal fun MainActivity.shouldDiagnosePairingReadinessFailure(errorDetail: String?): Boolean {
    val detail = errorDetail.orEmpty().lowercase()
    if (detail.isBlank()) {
        return false
    }
    return listOf(
        "bluetooth",
        "permission",
        "securityexception",
        "hotspot",
        "热点",
        "蓝牙",
        "权限",
        "附近设备",
        "无线网络",
        "系统热点",
        "本地热点",
        "local-only",
        "gatt",
        "133"
    ).any { detail.contains(it) }
}

internal fun MainActivity.isBluetoothEnabled(adapter: BluetoothAdapter): Boolean {
    return SystemCapabilityInspector.isBluetoothEnabled(adapter)
}

internal fun MainActivity.isLocationServicesEnabled(): Boolean {
    return SystemCapabilityInspector.isLocationServicesEnabled(this)
}

internal fun MainActivity.isUserHotspotEnabledCompat(): Boolean {
    return SystemCapabilityInspector.isUserHotspotEnabled(this)
}

internal fun MainActivity.connectedWifiBand(): SystemCapabilityInspector.WifiBand {
    return SystemCapabilityInspector.connectedWifiBand(this)
}

internal fun MainActivity.hasValidatedNetwork(): Boolean {
    return SystemCapabilityInspector.hasValidatedNetwork(this)
}

internal fun MainActivity.isWifiConnected(): Boolean {
    return SystemCapabilityInspector.isWifiConnected(this)
}
internal fun MainActivity.isInstrumentConnected(): Boolean {
    val state = FormalDeviceModules.instrumentState.value
    return state.status == PairingStatus.DeviceReady && state.discoveredIp != null
}

internal fun MainActivity.buildRuntimeRequirementWarning(): PairingReadinessCheck? {
    val missingBluetoothPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        ).filterNot(::hasPermission)
    } else {
        emptyList()
    }
    if (missingBluetoothPermissions.isNotEmpty()) {
        return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.OpenAppPermissionSettings,
            title = "蓝牙权限未开启",
            message = "蓝牙扫描或连接权限已关闭，仪表配网和蓝牙车锁连接将无法使用。请在应用权限中重新允许附近设备和蓝牙权限。",
            confirmLabel = "去设置",
            missingPermissions = missingBluetoothPermissions
        )
    }
    if (!hasLocationPermission()) {
        return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.OpenAppPermissionSettings,
            title = "定位权限未开启",
            message = "定位权限已关闭，地图定位、路线规划以及部分手机的设备发现和热点配网将无法正常工作。请重新允许定位权限。",
            confirmLabel = "去设置",
            missingPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        )
    }
    val adapter = getSystemService(BluetoothManager::class.java)?.adapter
    if (adapter != null && !isBluetoothEnabled(adapter)) {
        return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.OpenBluetoothSettings,
            title = "蓝牙已关闭",
            message = "手机蓝牙已关闭，仪表配网和蓝牙车锁连接会中断。请重新开启蓝牙。",
            confirmLabel = "去开启"
        )
    }
    if (!isLocationServicesEnabled()) {
        return PairingReadinessCheck(
            ready = false,
            action = PairingReadinessAction.OpenLocationSettings,
            title = "定位服务已关闭",
            message = "手机定位总开关已关闭，地图定位以及部分设备扫描和热点配网功能会受到影响。请重新开启定位服务。",
            confirmLabel = "去开启"
        )
    }
    return null
}

internal fun MainActivity.dismissPrompt() {
    promptState.value = null
}

internal fun MainActivity.showPrompt(state: AppPromptState) {
    // 纯错误提示（无“取消/确认动作”）走闸门：等更久 + 需要重复出现。
    val transientError = state.tone == AppPromptTone.Warning &&
        state.dismissLabel == null &&
        state.onConfirm == null &&
        state.onDismiss == null
    if (transientError) {
        errorPromptGate.submit(state) { promptState.value = it }
    } else {
        promptState.value = state
    }
}

internal fun MainActivity.showInfoPrompt(
    title: String,
    message: String,
    tone: AppPromptTone = AppPromptTone.Info
) {
    showPrompt(
        AppPromptState(
            title = title,
            message = message,
            tone = tone
        )
    )
}

internal fun MainActivity.buildManagedPermissionItems(): List<ManagedPermissionUiItem> {
    val items = mutableListOf<ManagedPermissionUiItem>()
    items += ManagedPermissionUiItem(
        type = ManagedPermissionType.Location,
        title = "定位权限",
        summary = "定位与路线导航",
        status = if (hasLocationPermission()) "已开启" else "未开启",
        granted = hasLocationPermission()
    )
    items += ManagedPermissionUiItem(
        type = ManagedPermissionType.Camera,
        title = "相机权限",
        summary = "扫描设备二维码",
        status = if (hasPermission(Manifest.permission.CAMERA)) "已开启" else "未开启",
        granted = hasPermission(Manifest.permission.CAMERA)
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val bluetoothPairingGranted =
            hasPermission(Manifest.permission.BLUETOOTH_CONNECT) &&
                hasPermission(Manifest.permission.BLUETOOTH_SCAN)
        items += ManagedPermissionUiItem(
            type = ManagedPermissionType.BluetoothConnect,
            title = "蓝牙连接",
            summary = "连接设备并传输",
            status = if (bluetoothPairingGranted) "已开启" else "未开启",
            granted = bluetoothPairingGranted
        )
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        items += ManagedPermissionUiItem(
            type = ManagedPermissionType.NearbyDevices,
            title = "附近设备",
            summary = "发现并连接设备",
            status = if (hasPermission(Manifest.permission.NEARBY_WIFI_DEVICES)) "已开启" else "未开启",
            granted = hasPermission(Manifest.permission.NEARBY_WIFI_DEVICES)
        )
        items += ManagedPermissionUiItem(
            type = ManagedPermissionType.Notifications,
            title = "通知权限",
            summary = "显示关键运行通知",
            status = if (hasPermission(Manifest.permission.POST_NOTIFICATIONS)) "已开启" else "未开启",
            granted = hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        )
    }
    items += ManagedPermissionUiItem(
        type = ManagedPermissionType.NotificationAccess,
        title = "通知访问权",
        summary = "同步来电与音乐",
        status = if (PhoneStatusCoordinator.isNotificationAccessEnabled(this)) "已开启" else "未开启",
        granted = PhoneStatusCoordinator.isNotificationAccessEnabled(this)
    )
    return items
}

internal fun MainActivity.requestManagedPermission(
    type: ManagedPermissionType,
    locationPermissionLauncher: () -> Unit,
    cameraPermissionLauncher: () -> Unit,
    pairingPermissionLauncher: (Array<String>) -> Unit,
    notificationPermissionLauncher: () -> Unit
) {
    when (type) {
        ManagedPermissionType.Location -> {
            if (!hasLocationPermission()) {
                if (shouldOpenPermissionSettings(locationPermissions.toList())) {
                    openPermissionSettings(type)
                } else {
                    locationPermissionLauncher()
                }
            }
        }
        ManagedPermissionType.Camera -> {
            if (!hasPermission(Manifest.permission.CAMERA)) {
                if (shouldOpenPermissionSettings(listOf(Manifest.permission.CAMERA))) {
                    openPermissionSettings(type)
                } else {
                    cameraPermissionLauncher()
                }
            }
        }
        ManagedPermissionType.BluetoothConnect -> {
            val permissions = permissionsFor(type).filterNot(::hasPermission)
            if (permissions.isNotEmpty()) {
                if (shouldOpenPermissionSettings(permissions)) {
                    openPermissionSettings(type)
                } else {
                    pairingPermissionLauncher(permissions.toTypedArray())
                }
            }
        }
        ManagedPermissionType.NearbyDevices -> {
            val permissions = permissionsFor(type).filterNot(::hasPermission)
            if (permissions.isNotEmpty()) {
                if (shouldOpenPermissionSettings(permissions)) {
                    openPermissionSettings(type)
                } else {
                    pairingPermissionLauncher(permissions.toTypedArray())
                }
            }
        }
        ManagedPermissionType.Notifications -> {
            val permissions = permissionsFor(type).filterNot(::hasPermission)
            if (permissions.isNotEmpty()) {
                if (shouldOpenPermissionSettings(permissions)) {
                    openPermissionSettings(type)
                } else {
                    notificationPermissionLauncher()
                }
            }
        }
        ManagedPermissionType.NotificationAccess -> {
            if (!PhoneStatusCoordinator.isNotificationAccessEnabled(this)) {
                openPermissionSettings(type)
            }
        }
    }
}

internal fun MainActivity.confirmDisableManagedPermission(type: ManagedPermissionType) {
    showPrompt(
        AppPromptState(
            title = "关闭${permissionTitle(type)}？",
            message = "${permissionDisableWarning(type)}\n\n受 Android 系统限制，继续后会跳转到系统设置完成关闭。",
            tone = AppPromptTone.Warning,
            confirmLabel = "继续关闭",
            dismissLabel = "取消",
            onConfirm = { disableManagedPermission(type) }
        )
    )
}

internal fun MainActivity.disableManagedPermission(type: ManagedPermissionType) {
    val permissions = permissionsFor(type)
        .filter(::hasPermission)
    if (permissions.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        revokeSelfPermissionsOnKill(permissions)
    }
    openPermissionSettings(type)
}

internal fun MainActivity.showLocationPermissionPrompt(onRequest: (() -> Unit)? = null) {
    val missing = locationPermissions.filterNot(::hasPermission)
    val openSettings = shouldOpenPermissionSettings(missing)
    showPrompt(
        AppPromptState(
            title = "需要定位权限",
            message = "没有定位权限时，地图无法定位当前位置，也不能正常规划和开始摩托导航。",
            tone = AppPromptTone.Warning,
            confirmLabel = if (openSettings) "去设置" else "开启权限",
            dismissLabel = "稍后",
            onConfirm = {
                if (openSettings) {
                    openPermissionSettings(ManagedPermissionType.Location)
                } else {
                    onRequest?.invoke() ?: ensureLocationPermission()
                }
            }
        )
    )
}

internal fun MainActivity.showCameraPermissionPrompt(onRequest: (() -> Unit)? = null) {
    val openSettings = shouldOpenPermissionSettings(listOf(Manifest.permission.CAMERA))
    showPrompt(
        AppPromptState(
            title = "需要相机权限",
            message = "没有相机权限时，无法扫描设备二维码，也就不能继续连接副屏设备。",
            tone = AppPromptTone.Warning,
            confirmLabel = if (openSettings) "去设置" else "开启权限",
            dismissLabel = "稍后",
            onConfirm = {
                if (openSettings) {
                    openPermissionSettings(ManagedPermissionType.Camera)
                } else {
                    onRequest?.invoke()
                }
            }
        )
    )
}

internal fun MainActivity.showNotificationPermissionPrompt(
    onRequest: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null
) {
    val permissions = permissionsFor(ManagedPermissionType.Notifications).filterNot(::hasPermission)
    val openSettings = shouldOpenPermissionSettings(permissions)
    showPrompt(
        AppPromptState(
            title = "需要通知权限",
            message = "后台投屏和前台服务需要通知权限才能稳定运行；关闭后系统可能直接中断相关功能。",
            tone = AppPromptTone.Warning,
            confirmLabel = if (openSettings) "去设置" else "开启权限",
            dismissLabel = "稍后",
            onConfirm = {
                if (openSettings) {
                    openPermissionSettings(ManagedPermissionType.Notifications)
                } else {
                    onRequest?.invoke()
                }
            },
            onDismiss = onCancel
        )
    )
}

internal fun MainActivity.showPairingPermissionsPrompt(
    missingPermissions: List<String>,
    onRequest: (() -> Unit)? = null
) {
    val openSettings = shouldOpenPermissionSettings(missingPermissions)
    showPrompt(
        AppPromptState(
            title = "需要设备连接权限",
            message = "没有蓝牙连接或附近设备权限时，扫码后无法把热点信息发送到设备，也无法完成副屏连接。",
            tone = AppPromptTone.Warning,
            confirmLabel = if (openSettings) "去设置" else "开启权限",
            dismissLabel = "稍后",
            onConfirm = {
                if (openSettings) {
                    openPermissionSettings(
                        if (missingPermissions.contains(Manifest.permission.NEARBY_WIFI_DEVICES)) {
                            ManagedPermissionType.NearbyDevices
                        } else {
                            ManagedPermissionType.BluetoothConnect
                        }
                    )
                } else {
                    onRequest?.invoke()
                }
            }
        )
    )
}

internal fun MainActivity.permissionsFor(type: ManagedPermissionType): List<String> =
    PermissionQueries.permissionsFor(type, locationPermissions)

internal fun MainActivity.shouldOpenPermissionSettings(missingPermissions: List<String>): Boolean {
    if (missingPermissions.isEmpty()) {
        return false
    }
    return missingPermissions.all { permission ->
        SettingsStore.hasRequestedPermission(this, permission) &&
            !ActivityCompat.shouldShowRequestPermissionRationale(this, permission)
    }
}

internal fun MainActivity.markPermissionsRequested(permissions: Array<String>) {
    permissions.forEach { permission ->
        SettingsStore.markPermissionRequested(this, permission)
    }
}

internal fun MainActivity.hasPermission(permission: String) =
    PermissionQueries.hasPermission(this, permission)
internal fun MainActivity.openPermissionSettings(type: ManagedPermissionType) =
    SystemSettingsLauncher.openPermissionSettings(this, type)
internal fun MainActivity.openAppDetailsSettings() =
    SystemSettingsLauncher.openAppDetailsSettings(this)

internal fun containsAny(text: String, vararg keywords: String): Boolean {
    return keywords.any { keyword -> text.contains(keyword) }
}

internal fun pairingPermissionMessage(missingPermissions: List<String>): String {
    val names = missingPermissions.map { permission ->
        when (permission) {
            Manifest.permission.BLUETOOTH_CONNECT -> "蓝牙连接"
            Manifest.permission.BLUETOOTH_SCAN -> "蓝牙扫描"
            Manifest.permission.NEARBY_WIFI_DEVICES -> "附近设备"
            Manifest.permission.ACCESS_FINE_LOCATION -> "精确定位"
            else -> "必要"
        }
    }.distinct()
    return "设备配网需要${names.joinToString("、")}权限。请在系统弹窗中点允许，APP 会继续完成配网。"
}

internal fun permissionTypeFor(missingPermissions: List<String>): ManagedPermissionType {
    return when {
        missingPermissions.contains(Manifest.permission.NEARBY_WIFI_DEVICES) ->
            ManagedPermissionType.NearbyDevices
        missingPermissions.contains(Manifest.permission.BLUETOOTH_SCAN) ->
            ManagedPermissionType.BluetoothConnect
        missingPermissions.contains(Manifest.permission.BLUETOOTH_CONNECT) ->
            ManagedPermissionType.BluetoothConnect
        missingPermissions.contains(Manifest.permission.ACCESS_FINE_LOCATION) ->
            ManagedPermissionType.Location
        else -> ManagedPermissionType.BluetoothConnect
    }
}

internal fun permissionTitle(type: ManagedPermissionType): String {
    return when (type) {
        ManagedPermissionType.Location -> "定位权限"
        ManagedPermissionType.Camera -> "相机权限"
        ManagedPermissionType.BluetoothConnect -> "蓝牙连接"
        ManagedPermissionType.NearbyDevices -> "附近设备"
        ManagedPermissionType.Notifications -> "通知权限"
        ManagedPermissionType.NotificationAccess -> "通知访问权"
    }
}

internal fun permissionDisableWarning(type: ManagedPermissionType): String {
    return when (type) {
        ManagedPermissionType.Location -> "关闭后将无法定位当前位置，也无法正常算路和导航。"
        ManagedPermissionType.Camera -> "关闭后将无法扫描设备二维码。"
        ManagedPermissionType.BluetoothConnect -> "关闭后将无法通过蓝牙继续完成设备配对。"
        ManagedPermissionType.NearbyDevices -> "关闭后将无法发现附近设备并完成连接。"
        ManagedPermissionType.Notifications -> "关闭后后台投屏和前台服务提醒可能被系统终止。"
        ManagedPermissionType.NotificationAccess -> "关闭后仪表将无法显示手机来电和当前播放音乐。"
    }
}

/** Runtime permission queries shared by the Activity and feature hosts. */
internal object PermissionQueries {
    fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasLocationPermission(context: Context, locationPermissions: Array<String>): Boolean =
        locationPermissions.any { permission -> hasPermission(context, permission) }

    fun hasFineLocationPermission(context: Context): Boolean =
        hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)

    fun missingPairingRuntimePermissions(context: Context): List<String> {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES)
        ) {
            permissions += Manifest.permission.NEARBY_WIFI_DEVICES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
        ) {
            permissions += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !hasPermission(context, Manifest.permission.BLUETOOTH_SCAN)
        ) {
            permissions += Manifest.permission.BLUETOOTH_SCAN
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
            !hasFineLocationPermission(context)
        ) {
            permissions += Manifest.permission.ACCESS_FINE_LOCATION
        }
        return permissions
    }

    fun missingBikeLockRuntimePermissions(context: Context): List<String> {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (!hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)) {
                permissions += Manifest.permission.BLUETOOTH_CONNECT
            }
            if (!hasPermission(context, Manifest.permission.BLUETOOTH_SCAN)) {
                permissions += Manifest.permission.BLUETOOTH_SCAN
            }
        } else if (!hasFineLocationPermission(context)) {
            permissions += Manifest.permission.ACCESS_FINE_LOCATION
        }
        return permissions
    }

    fun permissionsFor(
        type: ManagedPermissionType,
        locationPermissions: Array<String>,
    ): List<String> = when (type) {
        ManagedPermissionType.Location -> locationPermissions.toList()
        ManagedPermissionType.Camera -> listOf(Manifest.permission.CAMERA)
        ManagedPermissionType.BluetoothConnect -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
                )
            } else {
                emptyList()
            }
        }
        ManagedPermissionType.NearbyDevices -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            } else {
                emptyList()
            }
        }
        ManagedPermissionType.Notifications -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                listOf(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                emptyList()
            }
        }
        ManagedPermissionType.NotificationAccess -> emptyList()
    }
}

/** Opens Android system settings pages without crashing when an OEM lacks the activity. */
internal object SystemSettingsLauncher {
    fun openPermissionSettings(context: Context, type: ManagedPermissionType) {
        val intent = if (type == ManagedPermissionType.NotificationAccess &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1
        ) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        } else if (type == ManagedPermissionType.Notifications &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        ) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            )
        }
        launchIntentSafely(context, intent, fallback = { openAppDetailsSettings(context) })
    }

    fun openAppDetailsSettings(context: Context) {
        launchIntentSafely(
            context,
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ),
            fallback = { launchIntentSafely(context, Intent(Settings.ACTION_SETTINGS)) },
        )
    }

    fun openBluetoothSettings(context: Context) {
        launchIntentSafely(
            context,
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
            fallback = { launchIntentSafely(context, Intent(Settings.ACTION_SETTINGS)) },
        )
    }

    fun openLocationSettings(context: Context) {
        launchIntentSafely(
            context,
            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
            fallback = { launchIntentSafely(context, Intent(Settings.ACTION_SETTINGS)) },
        )
    }

    fun openWirelessSettings(context: Context) {
        launchIntentSafely(
            context,
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            fallback = { launchIntentSafely(context, Intent(Settings.ACTION_SETTINGS)) },
        )
    }

    fun launchIntentSafely(
        context: Context,
        intent: Intent,
        fallback: (() -> Unit)? = null,
        launcher: ((Intent) -> Unit)? = null,
    ) {
        val safeIntent = Intent(intent)
        if (safeIntent.resolveActivity(context.packageManager) != null) {
            runCatching {
                if (launcher != null) {
                    launcher(safeIntent)
                } else {
                    context.startActivity(safeIntent)
                }
            }.onFailure {
                fallback?.invoke()
            }
        } else {
            fallback?.invoke()
        }
    }
}
