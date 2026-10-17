/**
 * 收藏地点（家/公司/常用）Compose 页面。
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

internal enum class SavedPlaceCategory {
    Home,
    Company,
    Frequent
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
        Icon(Icons.Default.Place, contentDescription = null, tint = if (selected) HtmlReplicaColors.Primary else Color(0xFF6B7280), modifier = Modifier.size(20.dp))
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
        Icon(Icons.Default.Place, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(20.dp))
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
        SavedPlaceCategory.Home -> Color(0xFFDC2626)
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
internal fun SavedPlacesScreenReplica(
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

