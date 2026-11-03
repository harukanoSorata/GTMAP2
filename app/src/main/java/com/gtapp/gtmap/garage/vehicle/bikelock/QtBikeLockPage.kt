/**
 * QT 厂商车锁页（独立）。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 *
 * 依据厂家《蓝牙主机版本管理（QT）》表（2026-11-03 版本）：
 * - 版本号 4 位：`Q T [功能版本号] [产品序号]`（如 QT01 / QT02，与 DW01 同规则）；
 * - 产品 1：开锁 0x21/01、关锁 0x21/00、上电 0x24/01、下电 0x23/01、开尾箱锁 0x22/01、寻车 0x29/01；
 *   设置：蓝牙感应距离 0x32（1 近 / 2 中 / 3 远，查询 0x16）、离开自动锁车 0x36（0 关 / 1 开，查询 0x18）；
 * - 产品 2：只有开锁/关锁 + 上面两项设置（无上电/下电/尾箱/寻车）；
 * - 两代都可查询：主机状态 0x14/01、主机设置项 0x1F/01；
 * - 表中没有的能力不出现在设置里；
 * - 保守策略：版本 >= 3 的旧设备规格未知，保留旧页面实现（[QtLegacyPage]），不动行为。
 *
 * UI 完全对照用户提供的 `car_control_panel.html`（浅色 Neumorphism 面板）：
 * 中央 ENGINE START 表盘（上/下电），左侧锁/铃铛，右侧解锁/尾箱，中间横向光带。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import android.view.SoundEffectConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

// ---- car_control_panel.html 的配色 ----
private val BrandBlue = Color(0xFF0984E3)
private val BrandCyan = Color(0xFF00CEC9)
private val AmberActive = Color(0xFFF59E0B)
private val PanelLight = Color(0xFFFFFFFF)
private val PanelLight2 = Color(0xFFF3F6FA)
private val BtnLight = Color(0xFFFFFFFF)
private val BtnLight2 = Color(0xFFE6ECF5)
private val BezelLight = Color(0xFFF5F7FA)
private val BezelLight2 = Color(0xFFE4E9F2)
private val ShadowDark = Color(0xFFD1D9E6)
private val IconGray = Color(0xFF4B5563)
private val TextGray = Color(0xFF374151)

@Composable
internal fun QtBikeLockPage(args: BikeLockBrandPageArgs) {
    val product = args.vehicleVersion ?: 1
    if (product >= 3) {
        // 保守策略：版本 >=3 的旧 QT 设备规格未知，保留旧实现。
        QtLegacyPage(args)
        return
    }
    val productOne = product == 1
    val versionLabel = "QT" + (args.hostsUpVersion ?: 0) + product

    // 感应距离：1=近 2=中 3=远；离开自动锁车：0=关 1=开。
    var distanceLevel by rememberSaveable { mutableIntStateOf(1) }
    var leaveToLock by rememberSaveable { mutableIntStateOf(0) }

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
        Column(
            modifier = Modifier.padding(top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            QtControlPanel(
                args = args,
                productOne = productOne,
                versionLabel = versionLabel,
            )
            QtStatusLine(args)
        }
    }
}

/**
 * 主控制面板（1:1 对照 car_control_panel.html）：
 * - 白色 Neumorphism 圆角面板 + 左右金属光条 + 横向光带；
 * - 左侧上=锁、下=铃铛（寻车 0x29）；右侧上=解锁、下=尾箱；
 * - 中央外圈表盘 + LED 圈 + ENGINE START 按钮（上电 0x24 / 下电 0x23）。
 */
@Composable
private fun QtControlPanel(
    args: BikeLockBrandPageArgs,
    productOne: Boolean,
    versionLabel: String,
) {
    val view = LocalView.current
    val engineActive = args.poweredOn == true
    val pressedSound: () -> Unit = { runCatching { view.playSoundEffect(SoundEffectConstants.CLICK) } }

    // 光带/LED 圈的呼吸动画（仅上电状态）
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

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.75f)
            .shadow(22.dp, RoundedCornerShape(48.dp), ambientColor = PanelLight, spotColor = ShadowDark)
            .clip(RoundedCornerShape(48.dp))
            .background(Brush.linearGradient(listOf(PanelLight, PanelLight2)))
            .border(1.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(48.dp))
            .padding(18.dp),
    ) {
        // 横向光带（上电后变青色发光）
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(2.dp)
                .background(
                    if (engineActive) {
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

        // 左右金属曲线装饰条
        QtSideAccent(Modifier.align(Alignment.CenterStart))
        QtSideAccent(Modifier.align(Alignment.CenterEnd))

        // 左列：锁 / 铃铛（寻车）
        Column(
            modifier = Modifier.align(Alignment.CenterStart).fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            QtRoundActionButton(
                contentDescription = "关锁",
                onClick = {
                    pressedSound()
                    args.onSendCommand(0x21, 0)
                },
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = IconGray, modifier = Modifier.size(26.dp))
            }
            if (productOne) {
                QtRoundActionButton(
                    contentDescription = "寻车",
                    onClick = {
                        pressedSound()
                        args.onSendCommand(0x29, 1)
                    },
                ) {
                    Icon(Icons.Default.Notifications, contentDescription = null, tint = IconGray, modifier = Modifier.size(26.dp))
                }
            } else {
                Spacer(modifier = Modifier.size(64.dp))
            }
        }

        // 右列：解锁 / 尾箱
        Column(
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            QtRoundActionButton(
                contentDescription = "开锁",
                onClick = {
                    pressedSound()
                    args.onSendCommand(0x21, 1)
                },
            ) {
                Icon(Icons.Default.LockOpen, contentDescription = null, tint = IconGray, modifier = Modifier.size(26.dp))
            }
            if (productOne) {
                QtRoundActionButton(
                    contentDescription = "开尾箱锁",
                    onClick = {
                        pressedSound()
                        args.onSendCommand(0x22, 1)
                    },
                ) {
                    VehicleControlSvgIcon(
                        icon = VehicleControlSvg.RearTrunk,
                        active = args.tailgateOpen == true,
                        tint = if (args.tailgateOpen == true) "#0984E3" else "#4B5563",
                        modifier = Modifier.size(30.dp),
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(64.dp))
            }
        }

        // 中央表盘
        QtEngineBezel(
            modifier = Modifier.align(Alignment.Center),
            engineActive = engineActive,
            pulseAlpha = pulseAlpha,
            productOne = productOne,
            versionLabel = versionLabel,
            onToggle = {
                pressedSound()
                if (engineActive) args.onSendCommand(0x23, 1) else args.onSendCommand(0x24, 1)
            },
        )
    }
}

/** 面板左右两侧的金属光条。 */
@Composable
private fun QtSideAccent(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .width(6.dp)
            .fillMaxHeight(0.62f)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFE5E7EB), Color(0xFFD1D5DB), Color(0xFFE5E7EB)),
                ),
            )
            .graphicsLayer { alpha = 0.6f },
    )
}

/** 圆形动作按钮：白色 Neumorphism 底 + 按下缩放/内凹感。 */
@Composable
private fun QtRoundActionButton(
    contentDescription: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "qtButtonScale",
    )
    Box(
        modifier = Modifier
            .size(64.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (pressed) 2.dp else 8.dp,
                shape = CircleShape,
                ambientColor = PanelLight,
                spotColor = ShadowDark,
            )
            .clip(CircleShape)
            .background(
                if (pressed) {
                    Brush.linearGradient(listOf(BtnLight2, BtnLight))
                } else {
                    Brush.linearGradient(listOf(BtnLight, BtnLight2))
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClickLabel = contentDescription,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * 中央表盘：外圈 bezel → LED 圈（上电青色发光+呼吸）→ ENGINE START 按钮。
 * 产品 2 没有上/下电：表盘改为静态版本标。
 */
@Composable
private fun QtEngineBezel(
    modifier: Modifier = Modifier,
    engineActive: Boolean,
    pulseAlpha: Float,
    productOne: Boolean,
    versionLabel: String,
    onToggle: () -> Unit,
) {
    val ringColor by animateColorAsState(
        targetValue = if (engineActive) BrandCyan.copy(alpha = pulseAlpha) else ShadowDark.copy(alpha = 0.6f),
        animationSpec = tween(400),
        label = "qtRingColor",
    )
    Box(
        modifier = modifier
            .size(146.dp)
            .shadow(12.dp, CircleShape, ambientColor = PanelLight, spotColor = ShadowDark)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(BezelLight, BezelLight2)))
            .padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .border(2.dp, ringColor, CircleShape)
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (productOne) {
                QtEngineStartButton(engineActive = engineActive, onClick = onToggle)
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(Color(0xFFFFFFFF), Color(0xFFEEF2F7), Color(0xFFDFE6F0)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = versionLabel,
                        color = IconGray,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp,
                    )
                }
            }
        }
    }
}

/** ENGINE START 按钮本体（白色内凹渐变 + 电源图标 + 文案）。 */
@Composable
private fun QtEngineStartButton(
    engineActive: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, tween(120), label = "qtEngineScale")
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xFFEEF2F7), Color(0xFFDFE6F0)),
                ),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClickLabel = if (engineActive) "下电" else "上电",
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.PowerSettingsNew,
                contentDescription = null,
                tint = if (engineActive) BrandCyan else Color(0xFF9CA3AF),
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "ENGINE",
                color = TextGray,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                text = if (engineActive) "STOP" else "START",
                color = if (engineActive) Color(0xFF0891B2) else Color(0xFF111827),
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
            )
        }
    }
}

/** 面板下方：上/下电状态 + 刷新（0x14/0x1F 查询）。 */
@Composable
private fun QtStatusLine(args: BikeLockBrandPageArgs) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = when (args.poweredOn) {
                true -> "当前已上电"
                false -> "当前已下电"
                null -> if (args.vehicleStateRefreshing) "正在查询状态" else "状态未知"
            },
            color = when (args.poweredOn) {
                true -> Color(0xFF16A34A)
                false -> Color(0xFFDC2626)
                null -> HtmlReplicaColors.Primary
            },
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = {
                // 表中“查询整体”：主机状态 0x14/01、主机设置项 0x1F/01。
                args.onSendCommand(0x14, 1)
                args.onSendCommand(0x1F, 1)
            },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("刷新", fontSize = 12.sp, color = HtmlReplicaColors.Primary)
        }
    }
}

/**
 * 旧版（version >= 3）QT 页面：规格未知，保留原实现，行为不变。
 * 表中没有寻车/震动灵敏度；等确认旧设备是否还存在后再决定是否删除。
 */
@Composable
private fun QtLegacyPage(args: BikeLockBrandPageArgs) {
    var leaveToLock by rememberSaveable { mutableIntStateOf(0) }
    var reaction by rememberSaveable { mutableIntStateOf(0) }
    var shakeLv by rememberSaveable { mutableIntStateOf(0) }
    BikeLockPageFrame(
        args = args,
        pageTitle = "QT 专属车控 · 版本 ${args.vehicleVersion ?: 1}",
        settingsContent = {
            BikeLockChoiceSection(args, "自动解锁", listOf("关", "开"), leaveToLock) {
                leaveToLock = it
                args.onSendSetting("leaveToLock", 0x36, it)
            }
            BikeLockSliderSection(args, "蓝牙感应距离", listOf("近", "中", "远"), reaction) {
                reaction = it
                args.onSendSetting("reaction", 0x32, it)
            }
            BikeLockSliderSection(args, "震动灵敏度", listOf("关", "低", "高"), shakeLv) {
                shakeLv = it
                args.onSendSetting("shakeLv", 0x31, it)
            }
        },
    ) {
        BikeLockDoorStateButton(args)
        BikeLockPowerStateButton(args)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BikeLockActionButton(args, "寻车", 0x29, 1, Icons.Default.Search, Modifier.weight(1f))
            BikeLockActionButton(args, "尾箱锁", 0x22, 1, Icons.Default.Lock, Modifier.weight(1f))
        }
    }
}
