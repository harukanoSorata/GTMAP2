/**
 * 投屏状态页与预览窗口 UI。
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
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.graphics.asImageBitmap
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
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
import com.gtapp.gtmap.screencast.ScreencastSession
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

internal data class StreamPoint(
    val kbps: Float = 0f,
    val fps: Float = 0f,
    val last: Float = 0f,
    val enc: Float = 0f,
    val send: Float = 0f,
    val total: Float = 0f,
    val errors: Long = 0L
)

@Composable
internal fun StreamStatusScreenReplica(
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
                value = String.format(Locale.US, "%.1f", stats.fps),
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

private const val PREVIEW_FRAME_INTERVAL_MS = 80L

@Composable
internal fun PreviewWindowReplica(
    darkMode: Boolean,
    sessionRunning: Boolean,
    sessionStats: ScreencastStats,
    showGpsOverlay: Boolean,
    gpsOverlayText: String,
    modifier: Modifier = Modifier
) {
    // Decode only inside this leaf composable. Updating the image at ~12 fps
    // must not recompose the whole navigation-control page.
    val previewImage by produceState<ImageBitmap?>(initialValue = null) {
        var lastDecodedAt = 0L
        ScreencastSession.previewJpeg.collect { bytes ->
            if (bytes == null) {
                value = null
                lastDecodedAt = 0L
                return@collect
            }
            val now = System.currentTimeMillis()
            if (now - lastDecodedAt < PREVIEW_FRAME_INTERVAL_MS) {
                return@collect
            }
            lastDecodedAt = now
            value = withContext(Dispatchers.Default) {
                runCatching {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(800f / 480f)
            .clip(RoundedCornerShape(28.dp))
            .background(if (darkMode) Color(0xFF1F2937) else Color(0xFFE5E7EB))
    ) {
        DottedPatternBackdrop(
            darkMode = darkMode,
            dotAlpha = 0.14f,
            spacing = 15.dp
        )
        val currentPreview = previewImage
        if (currentPreview != null) {
            Image(
                bitmap = currentPreview,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                // 完整显示 800x480 的副屏画面，不再裁掉上下。
                contentScale = ContentScale.Fit
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0xCC111827))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Cast,
                    contentDescription = null,
                    tint = Color(0xFF86EFAC),
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = projectionStatusText(sessionRunning, sessionStats),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (darkMode) Color(0xFF111827) else Color(0xFFF8FAFC)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.Cast,
                        contentDescription = null,
                        tint = if (sessionRunning) Color(0xFF2563EB) else Color(0xFF64748B),
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = if (sessionRunning) "副屏投屏连接中" else "画面投屏就绪",
                        color = if (darkMode) Color.White else Color(0xFF1E293B),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Text(
                        text = projectionStatusDetail(sessionRunning, sessionStats),
                        color = if (darkMode) Color(0xFFCBD5E1) else Color(0xFF64748B),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp)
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
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }
}

private fun projectionStatusText(
    sessionRunning: Boolean,
    stats: ScreencastStats
): String {
    if (!sessionRunning) return "副屏未启动"
    stats.lastError?.takeIf { it.isNotBlank() }?.let { return "投屏异常：$it" }
    return if (stats.totalFrames > 0L) {
        "副屏投屏中 · ${"%.1f".format(stats.fps)} FPS · ${"%.0f".format(stats.kbps)} kbps"
    } else {
        "副屏投屏中 · 等待首帧"
    }
}

private fun projectionStatusDetail(
    sessionRunning: Boolean,
    stats: ScreencastStats
): String {
    if (!sessionRunning) return "启动副屏导航后，这里会显示实时画面"
    stats.lastError?.takeIf { it.isNotBlank() }?.let { return it }
    return if (stats.totalFrames > 0L) {
        "已发送 ${stats.totalFrames} 帧，画面状态正常"
    } else {
        "正在等待副屏首帧，请稍候"
    }
}

