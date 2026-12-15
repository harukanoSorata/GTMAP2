/**
 * QT 厂商车锁页（独立）。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 *
 * 依据厂家《蓝牙主机版本管理（QT）》表（2026-11-03 版本）：
 * - 版本号 4 位：`Q T [功能版本号] [产品序号]`（`功能版本号 = hostsUpVersion`、`产品序号 = vehicleVersion`）；
 * - 完整能力：开锁 0x21/01、关锁 0x21/00、上电 0x24/01、下电 0x23/01、开尾箱锁 0x22/01、寻车 0x29/01；
 *   设置：蓝牙感应距离 0x32（1 近 / 2 中 / 3 远）、离开自动锁车 0x36（0 关 / 1 开）；
 * - 表格里的“功能版本号 0 + 产品序号 2”是精简版（只有开/关锁 + 两项设置）；其它版本按完整能力显示；
 * - 查询整体：主机状态 0x14/01、主机设置项 0x1F/01；门锁状态用 0x30 查询（QT 轮询里两条都发并合并）。
 *
 * UI 对照用户提供的 `car_control_panel.html`：
 * - 四个圆钮**无描边**，Neumorphism 双重柔和阴影（右下暗影 + 左上高光），白→浅灰渐变；
 * - 按下：缩放 0.96、外阴影消失、叠内阴影（内凹）；
 * - 状态色：**闭锁时闭锁图标变蓝；解锁时解锁图标变蓝**（由查询到的门锁状态决定，点击后本地即时更新）；
 * - 所有按钮共享 **1.5 秒冷却**。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.view.SoundEffectConstants
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---- car_control_panel.html 的配色 ----
internal val BrandBlue = Color(0xFF0984E3)
private val BrandCyan = Color(0xFF00CEC9)
private val PanelLight = Color(0xFFFFFFFF)
private val PanelLight2 = Color(0xFFF3F6FA)
private val BezelLight = Color(0xFFF5F7FA)
private val BezelLight2 = Color(0xFFE4E9F2)
private val ShadowDark = Color(0xFFD1D9E6)
private val ShadowDeeper = Color(0xFFB9C5D8)
internal val IconGray = Color(0xFF4B5563)
private val TextGray = Color(0xFF374151)

/** 所有按钮统一冷却 1.5 秒（BLE 一条命令要等回执，连点会互相打断）。 */
private const val BUTTON_COOLDOWN_MILLIS = 1_500L

@Composable
internal fun QtBikeLockPage(args: BikeLockBrandPageArgs) {
    val functionVersion = args.hostsUpVersion ?: 0
    val productNumber = args.vehicleVersion ?: 0
    val versionLabel = "QT" + functionVersion + productNumber
    // 表格里的“功能版本号 0 + 产品序号 2”是精简版；其它版本按完整能力显示。
    val minimalProduct = functionVersion == 0 && productNumber == 2

    var distanceLevel by rememberSaveable { mutableIntStateOf(1) }
    var shakeLevel by rememberSaveable { mutableIntStateOf(1) }
    var leaveToLock by rememberSaveable { mutableIntStateOf(0) }
    // 上电/门锁状态本地即时切换；查询回包到达后再对齐。
    var engineOn by rememberSaveable { mutableStateOf(args.poweredOn ?: false) }
    var locked by rememberSaveable { mutableStateOf(args.doorsLocked) }
    LaunchedEffect(args.poweredOn) {
        args.poweredOn?.let { engineOn = it }
    }
    LaunchedEffect(args.doorsLocked) {
        args.doorsLocked?.let { locked = it }
    }
    LaunchedEffect(Unit) {
        args.onSendCommand(0x14, 1)
        args.onSendCommand(0x1F, 1)
    }

    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var coolingDown by remember { mutableStateOf(false) }
    val pressedSound: () -> Unit = { runCatching { view.playSoundEffect(SoundEffectConstants.CLICK) } }
    val runAction: (() -> Unit) -> Unit = { action ->
        if (!coolingDown) {
            pressedSound()
            coolingDown = true
            action()
            scope.launch {
                delay(BUTTON_COOLDOWN_MILLIS)
                coolingDown = false
            }
        }
    }
    BikeLockPageFrame(
        args = args,
        pageTitle = "$versionLabel 专属车控",
        showTelemetry = false,
        refreshHostSettingsOnSettingsOpen = false,
        showHostSettingsCard = false,
        settingsContent = {
            // 开关放最上面，滑动条放下面
            BikeLockChoiceSection(
                args = args,
                title = "离开自动锁车",
                options = listOf("关", "开"),
                selected = leaveToLock,
                onSelect = { value ->
                    leaveToLock = value
                    args.onSendSetting("leaveToLock", 0x36, value)
                },
            )
            BikeLockSliderSection(
                args = args,
                title = "震动灵敏度",
                options = listOf("低", "中", "高"),
                selected = shakeLevel - 1,
                onSelect = { index -> shakeLevel = index + 1 },
                onSelectFinished = { index -> args.onSendSetting("shakeLv", 0x31, index + 1) },
            )
            BikeLockSliderSection(
                args = args,
                title = "蓝牙感应距离",
                options = listOf("近", "中", "远"),
                selected = distanceLevel - 1,
                onSelect = { index ->
                    // 拖动过程只更新 UI，避免每帧写一条 BLE 命令把队列堵死。
                    distanceLevel = index + 1
                },
                onSelectFinished = { index ->
                    args.onSendSetting("reaction", 0x32, index + 1)
                },
            )
        },
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(top = 12.dp)) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(18.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    if (coolingDown) {
                        Text(
                            text = "发送处理中...",
                            color = HtmlReplicaColors.Primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                QtControlPanel(
                    args = args,
                    versionLabel = versionLabel,
                    minimalProduct = minimalProduct,
                    engineOn = engineOn,
                    locked = locked,
                    coolingDown = coolingDown,
                    runAction = runAction,
                    onToggleEngine = {
                        val next = !engineOn
                        engineOn = next
                        if (next) args.onSendCommand(0x24, 1) else args.onSendCommand(0x23, 1)
                    },
                    onLock = {
                        locked = true
                        args.onSendCommand(0x21, 0)
                    },
                    onUnlock = {
                        locked = false
                        args.onSendCommand(0x21, 1)
                    },
                )
            }
        }
    }
}

@Composable
internal fun QtControlPanel(
    args: BikeLockBrandPageArgs,
    versionLabel: String,
    minimalProduct: Boolean,
    engineOn: Boolean,
    locked: Boolean?,
    onToggleEngine: () -> Unit,
    onLock: () -> Unit,
    onUnlock: () -> Unit,
    coolingDown: Boolean,
    runAction: (() -> Unit) -> Unit,
    showFindCar: Boolean = true,
    trunkActionAsRefresh: Boolean = false,
) {
    // Brush instances must be stable across recompositions. Creating a new
    // LinearGradient list every frame made Compose walk deep equals() chains on
    // the main thread and was captured in a MIUI ANR stack.
    val panelBrush = remember { Brush.linearGradient(listOf(PanelLight, PanelLight2)) }
    val engineLineBrush = remember {
        Brush.horizontalGradient(listOf(
            BrandCyan.copy(alpha = 0.10f),
            BrandCyan.copy(alpha = 0.60f),
            BrandCyan,
            BrandCyan.copy(alpha = 0.60f),
            BrandCyan.copy(alpha = 0.10f),
        ))
    }
    val idleLineBrush = remember {
        Brush.horizontalGradient(listOf(
            ShadowDark.copy(alpha = 0.10f),
            ShadowDark.copy(alpha = 0.80f),
            BrandCyan.copy(alpha = 0.55f),
            ShadowDark.copy(alpha = 0.80f),
            ShadowDark.copy(alpha = 0.10f),
        ))
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.75f)
            .shadow(22.dp, RoundedCornerShape(48.dp), ambientColor = PanelLight, spotColor = ShadowDark)
            .clip(RoundedCornerShape(48.dp))
            .background(panelBrush)
            .border(1.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(48.dp)),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val panelWidth = maxWidth
            val panelPadding = panelWidth * 0.0625f
            val buttonSize = panelWidth * 0.16f
            val bezelSize = panelWidth * 0.38f

            Box(modifier = Modifier.fillMaxSize().padding(panelPadding)) {
                // 横向光带（上电后整条变青）
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(if (engineOn) engineLineBrush else idleLineBrush),
                )

                Column(
                    modifier = Modifier.align(Alignment.CenterStart).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    BikeLockRoundActionButton(
                        size = buttonSize,
                        label = "关锁",
                        enabled = !coolingDown,
                        hapticPulses = 3,
                        onClick = { runAction(onLock) },
                    ) {
                        Icon(
                            Icons.Default.Lock,
                            null,
                            tint = if (locked == true) BrandBlue else IconGray,
                            modifier = Modifier.size(buttonSize * 0.42f),
                        )
                    }
                    if (!minimalProduct && showFindCar) {
                        BikeLockRoundActionButton(
                            size = buttonSize,
                            label = "寻车",
                            enabled = !coolingDown,
                            onClick = { runAction { args.onSendCommand(0x29, 1) } },
                        ) {
                            Icon(
                                Icons.Default.Notifications,
                                null,
                                tint = IconGray,
                                modifier = Modifier.size(buttonSize * 0.42f),
                            )
                        }
                    } else {
                        // 保持 QT 面板的两行高度，避免 DW 面板左侧塌陷。
                        Spacer(modifier = Modifier.size(buttonSize))
                    }
                }

                Column(
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    BikeLockRoundActionButton(
                        size = buttonSize,
                        label = "开锁",
                        enabled = !coolingDown,
                        hapticPulses = 2,
                        onClick = { runAction(onUnlock) },
                    ) {
                        Icon(
                            Icons.Default.LockOpen,
                            null,
                            tint = if (locked == false) BrandBlue else IconGray,
                            modifier = Modifier.size(buttonSize * 0.42f),
                        )
                    }
                    if (!minimalProduct) {
                        BikeLockRoundActionButton(
                            size = buttonSize,
                            label = if (trunkActionAsRefresh) "刷新" else "开尾箱锁",
                            enabled = if (trunkActionAsRefresh) true else !coolingDown,
                            onClick = if (trunkActionAsRefresh) {
                                {}
                            } else {
                                { runAction { args.onSendCommand(0x22, 1) } }
                            },
                        ) {
                            if (trunkActionAsRefresh) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = "刷新",
                                    tint = IconGray,
                                    modifier = Modifier.size(buttonSize * 0.46f),
                                )
                            } else {
                                VehicleControlSvgIcon(
                                    icon = VehicleControlSvg.RearTrunk,
                                    active = args.tailgateOpen == true,
                                    tint = if (args.tailgateOpen == true) "#0984E3" else "#4B5563",
                                    modifier = Modifier.size(buttonSize * 0.5f),
                                )
                            }
                        }
                    }
                }

                QtEngineBezel(
                    modifier = Modifier.align(Alignment.Center),
                    size = bezelSize,
                    engineOn = engineOn,
                    minimalProduct = minimalProduct,
                    versionLabel = versionLabel,
                    enabled = !coolingDown,
                    onToggle = { runAction(onToggleEngine) },
                )
            }
        }
    }
}

/** 用原生 Canvas + BlurMaskFilter 画 CSS `box-shadow` 效果（Compose 单阴影做不出双阴影）。 */
private fun DrawScope.drawSoftShadow(radius: Float, offset: Offset, color: Color, sigma: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        maskFilter = BlurMaskFilter(sigma, BlurMaskFilter.Blur.NORMAL)
    }
    drawContext.canvas.nativeCanvas.drawCircle(
        center.x + offset.x,
        center.y + offset.y,
        radius,
        paint,
    )
}

/**
 * 圆形动作按钮（1:1 复刻 HTML `.action-btn`）：
 * - 无描边；凸起 = 右下 `#D1D9E6` 柔和阴影 + 左上白色高光；
 * - 按下 = 缩放 0.93 + 外阴影消失 + **双层内阴影**（左上压暗、右下提亮）+ 渐变变深；
 * - 触控用 pointerInput 自己跟（clickable 在快速点击/disabled 时会丢 pressed，导致看不到凹陷）。
 */
@Composable
internal fun BikeLockRoundActionButton(
    size: Dp,
    label: String,
    enabled: Boolean,
    /** 按下时的震动次数：1=上电类，2=开锁/断电，3=锁车。 */
    hapticPulses: Int = 1,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    var touching by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val vibrate = rememberTapVibration()
    val active = enabled && (touching || flash)
    val scale by animateFloatAsState(
        targetValue = if (active) 0.93f else 1f,
        animationSpec = tween(90),
        label = "qtButtonScale",
    )
    val activeBrush = remember { Brush.linearGradient(listOf(Color(0xFFD5DEEC), Color(0xFFEFF3F9))) }
    val idleBrush = remember { Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFFE6ECF5))) }
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                if (active) return@drawBehind
                val r = size.toPx() / 2f
                drawSoftShadow(r, Offset(r * 0.18f, r * 0.18f), ShadowDark, r * 0.45f)
                drawSoftShadow(r, Offset(-r * 0.18f, -r * 0.18f), Color.White, r * 0.45f)
            }
            .clip(CircleShape)
            .background(if (active) activeBrush else idleBrush)
            .drawWithContent {
                drawContent()
                if (active) drawInsetShadows(size.toPx() / 2f)
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        touching = true
                        tryAwaitRelease()
                        touching = false
                    },
                    onTap = {
                        flash = true
                        vibrate(hapticPulses)
                        scope.launch {
                            delay(160)
                            flash = false
                        }
                        onClick()
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** 按下内凹：左上深色内阴影 + 右下白色内阴影（对应 CSS inset 双阴影）。 */
private fun DrawScope.drawInsetShadows(r: Float) {
    val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color(0x66506386).toArgb()
        style = Paint.Style.STROKE
        strokeWidth = r * 0.34f
        maskFilter = BlurMaskFilter(r * 0.20f, BlurMaskFilter.Blur.NORMAL)
    }
    drawContext.canvas.nativeCanvas.drawCircle(
        center.x + r * 0.10f,
        center.y + r * 0.10f,
        r * 0.90f,
        dark,
    )
    val light = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color(0xCCFFFFFF).toArgb()
        style = Paint.Style.STROKE
        strokeWidth = r * 0.28f
        maskFilter = BlurMaskFilter(r * 0.20f, BlurMaskFilter.Blur.NORMAL)
    }
    drawContext.canvas.nativeCanvas.drawCircle(
        center.x - r * 0.10f,
        center.y - r * 0.10f,
        r * 0.90f,
        light,
    )
}

/** 中央表盘：外圈 bezel → LED 圈 → ENGINE START（精简版显示版本标）。 */
@Composable
private fun QtEngineBezel(
    modifier: Modifier = Modifier,
    size: Dp,
    engineOn: Boolean,
    minimalProduct: Boolean,
    versionLabel: String,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val pulse = rememberInfiniteTransition(label = "qtEnginePulse")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "qtPulseAlpha",
    )
    val bezelBrush = remember { Brush.linearGradient(listOf(BezelLight, BezelLight2)) }
    val bezelFaceBrush = remember {
        Brush.radialGradient(listOf(Color(0xFFFFFFFF), Color(0xFFEEF2F7), Color(0xFFDFE6F0)))
    }
    val ringColor = if (engineOn) BrandCyan.copy(alpha = pulseAlpha) else ShadowDark.copy(alpha = 0.6f)
    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                val r = size.toPx() / 2f
                drawSoftShadow(r, Offset(r * 0.16f, r * 0.2f), ShadowDark, r * 0.4f)
            }
            .clip(CircleShape)
            .background(bezelBrush)
            .padding(size * 0.07f),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .border(2.dp, ringColor, CircleShape)
                .padding(size * 0.055f),
            contentAlignment = Alignment.Center,
        ) {
            if (minimalProduct) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(bezelFaceBrush),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = versionLabel,
                        color = IconGray,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp,
                    )
                }
            } else {
                QtEngineStartButton(
                    size = size,
                    engineOn = engineOn,
                    enabled = enabled,
                    hapticPulses = if (engineOn) 2 else 1,
                    onClick = onToggle,
                )
            }
        }
    }
}

/** ENGINE START 按钮：未按下凸起、按下内凹（缩放 0.93 + 双层内阴影 + 渐变变深）。 */
@Composable
private fun QtEngineStartButton(
    size: Dp,
    engineOn: Boolean,
    enabled: Boolean,
    hapticPulses: Int,
    onClick: () -> Unit,
) {
    var touching by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val vibrate = rememberTapVibration()
    val active = enabled && (touching || flash)
    val scale by animateFloatAsState(
        targetValue = if (active) 0.93f else 1f,
        animationSpec = tween(90),
        label = "qtEngineScale",
    )
    val activeBrush = remember { Brush.radialGradient(listOf(Color(0xFFD5DEEC), Color(0xFFE3EAF4), Color(0xFFC7D3E3))) }
    val idleBrush = remember { Brush.radialGradient(listOf(Color(0xFFFFFFFF), Color(0xFFEEF2F7), Color(0xFFDFE6F0))) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(if (active) activeBrush else idleBrush)
            .drawWithContent {
                drawContent()
                if (active) drawInsetShadows(size.toPx() / 2f)
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        touching = true
                        tryAwaitRelease()
                        touching = false
                    },
                    onTap = {
                        flash = true
                        vibrate(hapticPulses)
                        scope.launch {
                            delay(160)
                            flash = false
                        }
                        onClick()
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.PowerSettingsNew,
                contentDescription = null,
                tint = when {
                    active -> BrandBlue
                    engineOn -> BrandCyan
                    else -> Color(0xFF9CA3AF)
                },
                modifier = Modifier.size((size.value * 0.13f).dp),
            )
            Text(
                text = "ENGINE",
                color = if (active) BrandBlue else TextGray,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                text = if (engineOn) "STOP" else "START",
                color = when {
                    active -> BrandBlue
                    engineOn -> Color(0xFF0891B2)
                    else -> Color(0xFF111827)
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.5.sp,
            )
        }
    }
}
