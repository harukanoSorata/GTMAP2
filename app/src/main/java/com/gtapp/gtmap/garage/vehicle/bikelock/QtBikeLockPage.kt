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
 * - 查询整体：主机状态 0x14/01、主机设置项 0x1F/01（进入页面自动查一次）。
 *
 * UI 对照用户提供的 `car_control_panel.html`：浅色 Neumorphism 面板、中央 ENGINE START、
 * 左锁/右解锁、左下寻车、右下尾箱；尺寸按面板宽度等比缩放；**所有按钮 2.5 秒冷却**；
 * 按下有明显缩放/内凹反馈；按钮不加外阴影（面板内会被裁切，无意义）；两侧装饰线已去掉。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import android.view.SoundEffectConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PowerSettingsNew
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---- car_control_panel.html 的配色 ----
private val BrandCyan = Color(0xFF00CEC9)
private val PanelLight = Color(0xFFFFFFFF)
private val PanelLight2 = Color(0xFFF3F6FA)
private val BtnLight = Color(0xFFFFFFFF)
private val BtnLight2 = Color(0xFFE6ECF5)
private val BezelLight = Color(0xFFF5F7FA)
private val BezelLight2 = Color(0xFFE4E9F2)
private val ShadowDark = Color(0xFFD1D9E6)
private val IconGray = Color(0xFF4B5563)
private val TextGray = Color(0xFF374151)

/** 所有按钮统一冷却 2.5 秒（BLE 一条命令要等回执，连点会互相打断）。 */
private const val BUTTON_COOLDOWN_MILLIS = 2_500L

@Composable
internal fun QtBikeLockPage(args: BikeLockBrandPageArgs) {
    // 版本号规则：Q T [功能版本号] [产品序号]（与 DW01 同规则）
    val functionVersion = args.hostsUpVersion ?: 0
    val productNumber = args.vehicleVersion ?: 0
    val versionLabel = "QT" + functionVersion + productNumber

    // 表格里的“功能版本号 0 + 产品序号 2”是精简版；其它版本按完整能力显示。
    val minimalProduct = functionVersion == 0 && productNumber == 2

    var distanceLevel by rememberSaveable { mutableIntStateOf(1) }
    var leaveToLock by rememberSaveable { mutableIntStateOf(0) }
    // 上电状态本地即时切换：0x14 回包慢/缺失时也能点上电→下电；回包到了再对齐。
    var engineOn by rememberSaveable { mutableStateOf(args.poweredOn ?: false) }
    LaunchedEffect(args.poweredOn) {
        args.poweredOn?.let { engineOn = it }
    }
    // 进页面自动查一次主机状态与设置项（对应表里的“查询整体”）。
    LaunchedEffect(Unit) {
        args.onSendCommand(0x14, 1)
        args.onSendCommand(0x1F, 1)
    }

    BikeLockPageFrame(
        args = args,
        pageTitle = "$versionLabel 专属车控",
        settingsContent = {
            BikeLockSliderSection(
                args = args,
                title = "蓝牙感应距离",
                options = listOf("近", "中", "远"),
                selected = distanceLevel - 1,
                onSelect = { index ->
                    val level = index + 1
                    distanceLevel = level
                    // 表中 0x32 的控制字是 1/2/3，不能直接传 UI 索引。
                    args.onSendSetting("reaction", 0x32, level)
                },
            )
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
        },
    ) {
        Column(modifier = Modifier.padding(top = 20.dp)) {
            QtControlPanel(
                args = args,
                versionLabel = versionLabel,
                minimalProduct = minimalProduct,
                engineOn = engineOn,
                onToggleEngine = {
                    val next = !engineOn
                    engineOn = next
                    if (next) args.onSendCommand(0x24, 1) else args.onSendCommand(0x23, 1)
                },
            )
        }
    }
}

/**
 * 主控制面板（按 car_control_panel.html 等比缩放）：
 * - 左上=关锁、左下=寻车；右上=开锁、右下=尾箱；中央=ENGINE START（上电/下电）；
 * - 所有按钮共享 2.5 秒冷却（冷却中半透明、点击无效）；
 * - 精简版（表格“功能版本号 0 + 产品序号 2”）只保留开/关锁，中央显示版本标。
 */
@Composable
private fun QtControlPanel(
    args: BikeLockBrandPageArgs,
    versionLabel: String,
    minimalProduct: Boolean,
    engineOn: Boolean,
    onToggleEngine: () -> Unit,
) {
    val view = LocalView.current
    val pressedSound: () -> Unit = { runCatching { view.playSoundEffect(SoundEffectConstants.CLICK) } }
    val scope = rememberCoroutineScope()
    var coolingDown by remember { mutableStateOf(false) }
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

    // 冷却闸门：所有按钮共用；冷却中直接忽略点击。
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

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.75f)
            .shadow(22.dp, RoundedCornerShape(48.dp), ambientColor = PanelLight, spotColor = ShadowDark)
            .clip(RoundedCornerShape(48.dp))
            .background(Brush.linearGradient(listOf(PanelLight, PanelLight2)))
            .border(1.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(48.dp)),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            // 按参考图比例：padding 6.25%、按钮 16%、表盘 38%。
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
                        .background(
                            if (engineOn) {
                                Brush.horizontalGradient(
                                    listOf(
                                        BrandCyan.copy(alpha = 0.10f),
                                        BrandCyan.copy(alpha = 0.60f),
                                        BrandCyan,
                                        BrandCyan.copy(alpha = 0.60f),
                                        BrandCyan.copy(alpha = 0.10f),
                                    ),
                                )
                            } else {
                                Brush.horizontalGradient(
                                    listOf(
                                        ShadowDark.copy(alpha = 0.10f),
                                        ShadowDark.copy(alpha = 0.80f),
                                        BrandCyan.copy(alpha = 0.55f),
                                        ShadowDark.copy(alpha = 0.80f),
                                        ShadowDark.copy(alpha = 0.10f),
                                    ),
                                )
                            },
                        ),
                )

                // 左列：关锁 / 寻车
                Column(
                    modifier = Modifier.align(Alignment.CenterStart).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    QtRoundActionButton(
                        size = buttonSize,
                        label = "关锁",
                        enabled = !coolingDown,
                        onClick = { runAction { args.onSendCommand(0x21, 0) } },
                    ) {
                        Icon(Icons.Default.Lock, null, tint = IconGray, modifier = Modifier.size(buttonSize * 0.42f))
                    }
                    if (!minimalProduct) {
                        QtRoundActionButton(
                            size = buttonSize,
                            label = "寻车",
                            enabled = !coolingDown,
                            onClick = { runAction { args.onSendCommand(0x29, 1) } },
                        ) {
                            Icon(Icons.Default.Notifications, null, tint = IconGray, modifier = Modifier.size(buttonSize * 0.42f))
                        }
                    }
                }

                // 右列：开锁 / 尾箱
                Column(
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    QtRoundActionButton(
                        size = buttonSize,
                        label = "开锁",
                        enabled = !coolingDown,
                        onClick = { runAction { args.onSendCommand(0x21, 1) } },
                    ) {
                        Icon(Icons.Default.LockOpen, null, tint = IconGray, modifier = Modifier.size(buttonSize * 0.42f))
                    }
                    if (!minimalProduct) {
                        QtRoundActionButton(
                            size = buttonSize,
                            label = "开尾箱锁",
                            enabled = !coolingDown,
                            onClick = { runAction { args.onSendCommand(0x22, 1) } },
                        ) {
                            VehicleControlSvgIcon(
                                icon = VehicleControlSvg.RearTrunk,
                                active = args.tailgateOpen == true,
                                tint = if (args.tailgateOpen == true) "#0984E3" else "#4B5563",
                                modifier = Modifier.size(buttonSize * 0.5f),
                            )
                        }
                    }
                }

                QtEngineBezel(
                    modifier = Modifier.align(Alignment.Center),
                    size = bezelSize,
                    engineOn = engineOn,
                    pulseAlpha = pulseAlpha,
                    minimalProduct = minimalProduct,
                    versionLabel = versionLabel,
                    enabled = !coolingDown,
                    onToggle = { runAction(onToggleEngine) },
                )
            }
        }
    }
}

/**
 * 圆形动作按钮：白色渐变底；按下有缩放 + 内凹（背景变深）+ 图标变色，和 HTML 的 active 类似。
 * 不再加外阴影：面板 `clip` 会把它裁掉，看不到阴影。
 */
@Composable
private fun QtRoundActionButton(
    size: Dp,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "qtButtonScale",
    )
    val background = animateColorAsState(
        targetValue = if (pressed && enabled) Color(0xFFE1E7F1) else Color(0xFFFFFFFF),
        animationSpec = tween(120),
        label = "qtButtonTint",
    )
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.55f
            }
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(background.value, BtnLight2),
                ),
            )
            .border(
                width = if (pressed && enabled) 1.5.dp else 1.dp,
                color = if (pressed && enabled) BrandCyan.copy(alpha = 0.45f) else Color.White,
                shape = CircleShape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClickLabel = label,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** 中央表盘：外圈 bezel → LED 圈 → ENGINE START（精简版显示版本标）。 */
@Composable
private fun QtEngineBezel(
    modifier: Modifier = Modifier,
    size: Dp,
    engineOn: Boolean,
    pulseAlpha: Float,
    minimalProduct: Boolean,
    versionLabel: String,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val ringColor = if (engineOn) BrandCyan.copy(alpha = pulseAlpha) else ShadowDark.copy(alpha = 0.6f)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(BezelLight, BezelLight2)))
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
                        .background(Brush.radialGradient(listOf(Color(0xFFFFFFFF), Color(0xFFEEF2F7), Color(0xFFDFE6F0)))),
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
                    onClick = onToggle,
                )
            }
        }
    }
}

/** ENGINE START 按钮本体（白色内凹渐变 + 电源图标 + 文案）。 */
@Composable
private fun QtEngineStartButton(
    size: Dp,
    engineOn: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = tween(120),
        label = "qtEngineScale",
    )
    val tint = animateColorAsState(
        targetValue = if (pressed && enabled) Color(0xFFE1E7F1) else Color(0xFFFFFFFF),
        animationSpec = tween(120),
        label = "qtEngineTint",
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.55f
            }
            .clip(CircleShape)
            .background(
                Brush.radialGradient(listOf(tint.value, Color(0xFFEEF2F7), Color(0xFFDFE6F0))),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClickLabel = if (engineOn) "下电" else "上电",
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.PowerSettingsNew,
                contentDescription = null,
                tint = if (engineOn) BrandCyan else Color(0xFF9CA3AF),
                modifier = Modifier.size((size.value * 0.13f).dp),
            )
            Text(
                text = "ENGINE",
                color = TextGray,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                text = if (engineOn) "STOP" else "START",
                color = if (engineOn) Color(0xFF0891B2) else Color(0xFF111827),
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.5.sp,
            )
        }
    }
}
