/**
 * 账号资料、登录、法律文档 Compose 页面。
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
internal fun UserProfileScreenReplica(
    darkMode: Boolean,
    onBack: () -> Unit,
    accountState: LocalAccountState,
    onOpenLogin: () -> Unit,
    onLogout: () -> Unit,
    experiencePlanEnabled: Boolean,
    onExperiencePlanChange: (Boolean) -> Unit,
    onShowPrompt: (AppPromptState) -> Unit,
    onOpenLegalDocument: (LegalDocumentType) -> Unit,
    onRegionClicked: () -> Unit
) {
    val background = if (darkMode) HtmlReplicaColors.SurfaceDark else Color.White
    val textColor = if (darkMode) Color.White else Color(0xFF111827)
    val secondaryColor = if (darkMode) HtmlReplicaColors.SubtitleDark else Color(0xFF6B7280)
    val dividerColor = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFE5E7EB)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
    ) {
        Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ArrowBack,
                    contentDescription = "返回",
                    tint = textColor,
                    modifier = Modifier.size(27.dp)
                )
            }
            Text(
                text = "账号资料",
                color = textColor,
                fontWeight = FontWeight.Bold,
                fontSize = 27.sp,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 26.dp)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)
        ) {
            if (accountState.loggedIn) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp, bottom = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(if (darkMode) Color(0xFF334155) else Color(0xFFD9E1E8)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF64748B),
                            modifier = Modifier.size(46.dp)
                        )
                    }
                    Column(modifier = Modifier.padding(start = 16.dp)) {
                        Text(
                            text = accountState.username.ifBlank { "GT 用户" },
                            color = textColor,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = maskLocalAccountPhone(accountState.phone),
                            color = secondaryColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }

                HorizontalDivider(color = dividerColor)

                AccountSecurityRowReplica(
                    darkMode = darkMode,
                    icon = Icons.Default.Person,
                    title = "修改用户名称",
                    onClick = {
                        onShowPrompt(
                            AppPromptState(
                                title = "修改用户名称",
                                message = "用户名称修改功能正在接入，当前版本暂时无法提交变更。"
                            )
                        )
                    }
                )
                AccountSecurityRowReplica(
                    darkMode = darkMode,
                    icon = Icons.Default.PhoneAndroid,
                    title = "变更手机号",
                    onClick = {
                        onShowPrompt(
                            AppPromptState(
                                title = "变更手机号",
                                message = "手机号变更功能正在接入，当前版本暂时无法提交变更。"
                            )
                        )
                    }
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenLogin)
                        .padding(top = 20.dp, bottom = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(if (darkMode) Color(0xFF334155) else Color(0xFFD9E1E8)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF64748B),
                            modifier = Modifier.size(46.dp)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 16.dp)
                    ) {
                        Text("登录/注册账号", color = textColor, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "使用手机号登录 GT 账号",
                            color = secondaryColor,
                            fontSize = 15.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowRight,
                        contentDescription = null,
                        tint = secondaryColor,
                        modifier = Modifier.size(26.dp)
                    )
                }

                HorizontalDivider(color = dividerColor)
            }

            Spacer(modifier = Modifier.height(12.dp))

            AccountSecurityRowReplica(
                darkMode = darkMode,
                icon = Icons.Default.Feedback,
                title = "意见反馈"
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = dividerColor)

            AccountSecurityRowReplica(
                darkMode = darkMode,
                icon = Icons.Default.Description,
                title = "用户协议",
                onClick = { onOpenLegalDocument(LegalDocumentType.UserAgreement) }
            )
            AccountSecurityRowReplica(
                darkMode = darkMode,
                icon = Icons.Default.PrivacyTip,
                title = "隐私协议",
                onClick = { onOpenLegalDocument(LegalDocumentType.PrivacyPolicy) }
            )
            AccountSecurityRowReplica(
                darkMode = darkMode,
                icon = Icons.Default.Star,
                title = "用户体验改进计划",
                switchChecked = experiencePlanEnabled,
                onSwitchChange = onExperiencePlanChange
            )
            AccountSecurityRowReplica(
                darkMode = darkMode,
                icon = Icons.Default.Public,
                title = "地区",
                onClick = onRegionClicked
            )

            if (accountState.loggedIn) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = dividerColor)
                AccountSecurityRowReplica(
                    darkMode = darkMode,
                    icon = Icons.Default.ExitToApp,
                    title = "退出登录",
                    titleColor = Color(0xFFDC2626),
                    onClick = onLogout,
                    showChevron = false
                )
            }
        }
    }
}

@Composable
private fun AccountSecurityRowReplica(
    darkMode: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    trailing: String? = null,
    titleColor: Color? = null,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = onClick != null,
    switchChecked: Boolean? = null,
    onSwitchChange: ((Boolean) -> Unit)? = null
) {
    val primary = titleColor ?: if (darkMode) Color.White else Color(0xFF111827)
    val secondary = if (darkMode) HtmlReplicaColors.SubtitleDark else Color(0xFF6B7280)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = primary,
            modifier = Modifier.size(29.dp)
        )
        Text(
            text = title,
            color = primary,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .weight(1f)
                .padding(start = 20.dp, end = 12.dp)
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                color = secondary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.45f, fill = false)
            )
        }
        if (switchChecked != null && onSwitchChange != null) {
            Switch(
                checked = switchChecked,
                onCheckedChange = onSwitchChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = HtmlReplicaColors.Primary
                )
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowRight,
                contentDescription = null,
                tint = secondary,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(24.dp)
            )
        }
    }
}

@Composable
internal fun LoginModalReplica(
    darkMode: Boolean,
    initialPhone: String,
    onClose: () -> Unit,
    allowClose: Boolean = true,
    onLogin: (String, String, (String?) -> Unit) -> Unit,
    onRegister: (String, String, String, String, (String?) -> Unit) -> Unit
) {
    var registerMode by rememberSaveable { mutableStateOf(initialPhone.isBlank()) }
    var username by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf(initialPhone) }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }
    var submitting by rememberSaveable { mutableStateOf(false) }

    fun submit() {
        if (submitting) return
        submitting = true
        val done: (String?) -> Unit = { error ->
            errorText = error
            submitting = false
        }
        if (registerMode) {
            onRegister(username, phone, password, confirmPassword, done)
        } else {
            onLogin(phone, password, done)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
            .nightSurfaceBorder(darkMode, RoundedCornerShape(28.dp))
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(34.dp))
            Text(
                text = if (registerMode) "注册账号" else "账号登录",
                color = if (darkMode) Color.White else Color(0xFF111827),
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                modifier = Modifier.padding(top = 14.dp)
            )
            Text(
                text = "账号数据由杰创设备管理后台统一管理",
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

        if (registerMode) {
            LocalAccountInputReplica(
                darkMode = darkMode,
                value = username,
                onValueChange = {
                    username = it.filter { ch -> ch in 'a'..'z' || ch in 'A'..'Z' || ch.isDigit() || ch == '_' }.take(64)
                    errorText = null
                },
                placeholder = "请输入用户名（3-64位）",
                leading = "用户",
                modifier = Modifier.padding(top = 16.dp)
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
            modifier = Modifier.padding(top = if (registerMode) 12.dp else 16.dp)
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
                modifier = Modifier.padding(top = 8.dp)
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
                text = if (submitting) "请求中..." else if (registerMode) "注册并登录" else "登录",
                fontWeight = FontWeight.Bold
            )
        }
        if (allowClose) {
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

internal enum class LegalDocumentType(
    val title: String,
    val body: String
) {
    UserAgreement("用户协议", USER_AGREEMENT_TEXT),
    PrivacyPolicy("隐私协议", PRIVACY_POLICY_TEXT)
}

@Composable
internal fun LegalDocumentScreenReplica(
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
