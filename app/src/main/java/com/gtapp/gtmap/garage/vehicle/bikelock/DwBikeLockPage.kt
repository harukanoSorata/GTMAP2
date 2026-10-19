/**
 * DW 厂商车锁页（基线，独立）。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.scale

import com.gtapp.gtmap.garage.ui.nightSurfaceBorder

@Composable
internal fun DwBikeLockPage(args: BikeLockBrandPageArgs) {
    DwBikeLockPageContent(args, pageTitle = "DW01 专属车控")
}

@Composable
internal fun DwBikeLockPageContent(
    args: BikeLockBrandPageArgs,
    pageTitle: String
) {
    var vibrationSensitivity by rememberSaveable { mutableIntStateOf(0) }
    var bluetoothDistance by rememberSaveable { mutableIntStateOf(1) }
    var vibrationPowerOn by rememberSaveable { mutableIntStateOf(0) }
    var autoLock by rememberSaveable { mutableIntStateOf(0) }
    var leavePowerOff by rememberSaveable { mutableIntStateOf(0) }

    // 页面全局入场动画状态
    var playEntrance by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { playEntrance = true }

    val slideAlpha by animateFloatAsState(if (playEntrance) 1f else 0f, tween(500, delayMillis = 100, easing = FastOutSlowInEasing), label = "slideA")
    val slideOffsetY by animateDpAsState(if (playEntrance) 0.dp else 24.dp, tween(500, delayMillis = 100, easing = FastOutSlowInEasing), label = "slideY")

    val barAlpha by animateFloatAsState(if (playEntrance) 1f else 0f, tween(500, delayMillis = 200, easing = FastOutSlowInEasing), label = "barA")
    val barOffsetY by animateDpAsState(if (playEntrance) 0.dp else 24.dp, tween(500, delayMillis = 200, easing = FastOutSlowInEasing), label = "barY")

    BikeLockPageFrame(
        args = args,
        pageTitle = pageTitle,
        settingsContent = {
            AnimatedSettingItem(playEntrance, index = 0) {
                BikeLockSliderSection(args, "震动灵敏度", listOf("关闭", "低", "中", "高"), vibrationSensitivity) {
                    vibrationSensitivity = it
                    args.onSendSetting("menu_shake_level", 0x31, it)
                }
            }
            AnimatedSettingItem(playEntrance, index = 1) {
                BikeLockSliderSection(args, "蓝牙感应距离", listOf("关闭", "近", "中", "远"), bluetoothDistance) {
                    bluetoothDistance = it
                    args.onSendSetting("reaction_dw", 0x32, it)
                }
            }
            AnimatedSettingItem(playEntrance, index = 2) {
                BikeLockChoiceSection(args, "震动触发上电", listOf("关", "开"), vibrationPowerOn) {
                    vibrationPowerOn = it
                    args.onSendSetting("menu_shake_power", 0x38, it)
                }
            }
            AnimatedSettingItem(playEntrance, index = 3) {
                BikeLockChoiceSection(args, "自动设防时锁车", listOf("关", "开"), autoLock) {
                    autoLock = it
                    args.onSendSetting("menu_auto_lock", 0x36, it)
                }
            }
            AnimatedSettingItem(playEntrance, index = 4) {
                BikeLockChoiceSection(args, "离开自动断电", listOf("关", "开"), leavePowerOff) {
                    leavePowerOff = it
                    args.onSendSetting("menu_leave_power", 0x37, it)
                }
            }
            AnimatedSettingItem(playEntrance, index = 5) {
                BikeLockReconfigurationRow(args, "重配遥控器", 0x34, 1, Icons.Default.Key)
            }
            AnimatedSettingItem(playEntrance, index = 6) {
                BikeLockReconfigurationRow(args, "重配 NFC 卡片", 0x35, 1, Icons.Default.CreditCard)
            }
        },
    ) {
        Column(
            modifier = Modifier.padding(top = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(modifier = Modifier.alpha(slideAlpha).offset(y = slideOffsetY)) {
                DwPowerSlideControl(args)
            }

            // 一条四分的全新控制台，移除丑陋独立底框
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp)
                    .alpha(barAlpha)
                    .offset(y = barOffsetY)
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (args.darkMode) Color(0xFF202226) else Color(0xFFF7F8FA))
                    .nightSurfaceBorder(args.darkMode, RoundedCornerShape(24.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedControlItem(playEntrance, index = 0, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    DwQuickControlTile(
                        icon = VehicleControlSvg.DoorLock,
                        iconActive = args.doorsLocked == false,
                        darkMode = args.darkMode,
                        onClick = { args.onSendCommand(0x21, if (args.doorsLocked == false) 0 else 1) },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                ControlDivider(darkMode = args.darkMode)
                AnimatedControlItem(playEntrance, index = 1, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    DwQuickControlTile(
                        icon = VehicleControlSvg.RearTrunk,
                        iconActive = args.tailgateOpen == true,
                        darkMode = args.darkMode,
                        onClick = { args.onSendCommand(0x22, 1) },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                ControlDivider(darkMode = args.darkMode)
                AnimatedControlItem(playEntrance, index = 2, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    DwQuickControlPlaceholder(Modifier.fillMaxSize())
                }
                ControlDivider(darkMode = args.darkMode)
                AnimatedControlItem(playEntrance, index = 3, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    DwQuickControlPlaceholder(Modifier.fillMaxSize())
                }
            }

            // 全功能模板：协议里的其余控制也保留入口。BCM 不支持时由回执提示。
            Row(
                modifier = Modifier.fillMaxWidth().alpha(barAlpha).offset(y = barOffsetY),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BikeLockActionButton(
                    args,
                    "油箱锁",
                    0x25,
                    1,
                    Icons.Default.Lock,
                    Modifier.weight(1f),
                )
                BikeLockActionButton(
                    args,
                    "坐垫锁",
                    0x26,
                    1,
                    Icons.Default.Lock,
                    Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().alpha(barAlpha).offset(y = barOffsetY),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BikeLockActionButton(
                    args,
                    "洗车模式",
                    0x27,
                    1,
                    Icons.Default.DirectionsCar,
                    Modifier.weight(1f),
                )
                BikeLockActionButton(
                    args,
                    "打开车门",
                    0x28,
                    1,
                    Icons.Default.Search,
                    Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ControlDivider(darkMode: Boolean = false) {
    Box(
        modifier = Modifier
            .width(1.dp)
            .fillMaxHeight(0.35f) // 不顶天立地的极细分割线
            .background(if (darkMode) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f))
    )
}

@Composable
private fun AnimatedSettingItem(playEntrance: Boolean, index: Int, content: @Composable () -> Unit) {
    val alpha by animateFloatAsState(
        targetValue = if (playEntrance) 1f else 0f,
        animationSpec = tween(400, delayMillis = 150 + index * 60, easing = FastOutSlowInEasing),
        label = "settingAlpha$index"
    )
    val offsetY by animateDpAsState(
        targetValue = if (playEntrance) 0.dp else 16.dp,
        animationSpec = tween(400, delayMillis = 150 + index * 60, easing = FastOutSlowInEasing),
        label = "settingOffsetY$index"
    )
    Box(modifier = Modifier.alpha(alpha).offset(y = offsetY)) {
        content()
    }
}

@Composable
private fun AnimatedControlItem(
    playEntrance: Boolean,
    index: Int,
    modifier: Modifier,
    content: @Composable () -> Unit
) {
    val alpha by animateFloatAsState(
        targetValue = if (playEntrance) 1f else 0f,
        animationSpec = tween(360, delayMillis = 260 + index * 65, easing = FastOutSlowInEasing),
        label = "controlAlpha$index"
    )
    val offsetY by animateDpAsState(
        targetValue = if (playEntrance) 0.dp else 12.dp,
        animationSpec = tween(360, delayMillis = 260 + index * 65, easing = FastOutSlowInEasing),
        label = "controlOffsetY$index"
    )
    Box(modifier = modifier.alpha(alpha).offset(y = offsetY)) {
        content()
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun DwPowerSlideControl(args: BikeLockBrandPageArgs) {
    val poweredOn = args.poweredOn == true
    var sliderValue by remember(poweredOn) { mutableFloatStateOf(if (poweredOn) 1f else 0f) }
    val arrowTransition = rememberInfiniteTransition(label = "vehiclePowerSlideHint")
    val arrowProgress by arrowTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "vehiclePowerSlideHintProgress",
    )
    val subtitleColor = if (args.darkMode) Color(0xFF9CA3AF) else Color(0xFF9CA3AF)

    val trackBgColor by animateColorAsState(
        targetValue = when {
            poweredOn -> Color(0xFF10B981).copy(alpha = 0.22f)
            args.darkMode -> Color(0xFF202226)
            else -> Color(0xFFF7F8FA)
        },
        animationSpec = tween(400),
        label = "trackColor",
    )
    val thumbBgColor by animateColorAsState(
        targetValue = if (poweredOn) Color(0xFF10B981) else if (args.darkMode) Color(0xFF374151) else Color.White,
        animationSpec = tween(400),
        label = "thumbColor",
    )
    val thumbIconTint by animateColorAsState(
        targetValue = if (poweredOn || args.darkMode) Color.White else Color(0xFF374151),
        animationSpec = tween(400),
        label = "iconTint",
    )
    val thumbBorderColor by animateColorAsState(
        targetValue = if (poweredOn) Color.Transparent else if (args.darkMode) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f),
        animationSpec = tween(400),
        label = "thumbBorder",
    )

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(modifier = Modifier.weight(1f))
        Box(
            modifier = Modifier
                .weight(3f)
                .fillMaxWidth()
                .height(76.dp)
                .clip(CircleShape)
                .background(trackBgColor)
                .nightSurfaceBorder(args.darkMode, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = ">>>",
                color = subtitleColor.copy(alpha = 0.3f + arrowProgress * 0.5f),
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 4.sp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(x = (-16).dp)
            )
            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = {
                    val accepted = (!poweredOn && sliderValue >= 0.68f) || (poweredOn && sliderValue <= 0.32f)
                    if (accepted) args.onSendCommand(if (poweredOn) 0x23 else 0x24, 1)
                    sliderValue = if (poweredOn) 1f else 0f
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Color.Transparent,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent
                ),
                thumb = {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(thumbBgColor)
                            .border(width = 1.dp, color = thumbBorderColor, shape = CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.material3.Icon(
                            imageVector = Icons.Default.PowerSettingsNew,
                            contentDescription = "车辆电源",
                            tint = thumbIconTint,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun DwQuickControlTile(
    icon: VehicleControlSvg?,
    iconActive: Boolean,
    darkMode: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    // 针对图标本身的弹簧缩放动画
    val iconScale by animateFloatAsState(
        targetValue = if (isPressed) 0.8f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "press_scale"
    )
    val activeAlpha by animateFloatAsState(
        targetValue = if (enabled) (if (iconActive) 1f else 0.7f) else 0.25f,
        animationSpec = tween(300),
        label = "icon_alpha"
    )

    Box(
        modifier = modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null, // 去除丑陋的默认方形水波纹
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            VehicleControlSvgIcon(
                icon = icon,
                active = iconActive,
                tint = if (darkMode) "#F9FAFB" else "#111111",
                modifier = Modifier
                    .size(38.dp) // 大小适中
                    .scale(iconScale) // 将缩放作用于图标本身
                    .alpha(activeAlpha)
            )
        }
    }
}

@Composable
private fun DwQuickControlPlaceholder(modifier: Modifier) {
    Box(modifier = modifier) // 无边框无阴影纯净占位
}
