/**
 * DW 厂商车锁页（基线，独立）。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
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
    pageTitle: String,
    trunkActionAsRefresh: Boolean = false,
    showLeaveAutoLock: Boolean = true,
) {
    // DW01 只保留厂家表里实际存在的设置：
    // 自动感应距离（0x32，三档同 QT）、离开自动锁车（0x36）、重配遥控/NFC。
    var autoSensingDistance by rememberSaveable { mutableIntStateOf(1) }
    var leaveAutoLock by rememberSaveable { mutableIntStateOf(0) }
    // 锁车/解锁按钮本地即时切换，查询回包到达后再对齐。
    var dwLocked by rememberSaveable { mutableStateOf(args.doorsLocked != false) }
    var dwPowered by rememberSaveable { mutableStateOf(args.poweredOn ?: false) }
    LaunchedEffect(args.doorsLocked) {
        args.doorsLocked?.let { dwLocked = it }
    }
    LaunchedEffect(args.poweredOn) {
        args.poweredOn?.let { dwPowered = it }
    }

    // 主机查询回包到达后回填当前值（本地改动仍然即时生效）。
    LaunchedEffect(args.hostSettings) {
        args.hostSettings?.let { settings ->
            autoSensingDistance = settings.autoSensingLevel.coerceIn(1, 3)
            leaveAutoLock = if (settings.autoLockEnabled) 1 else 0
        }
    }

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
        // DW 模板不再显示胎压/电压，也不显示通用“主机设置”卡。
        showTelemetry = false,
        showHostSettingsCard = false,
        refreshHostSettingsOnSettingsOpen = false,
        settingsContent = {
            if (showLeaveAutoLock) {
                AnimatedSettingItem(playEntrance, index = 0) {
                    BikeLockChoiceSection(
                        args = args,
                        title = "离开自动锁车/蓝牙靠近解锁",
                        options = listOf("关", "开"),
                        selected = leaveAutoLock,
                        onSelect = { value ->
                            leaveAutoLock = value
                            args.onSendSetting("leaveToLock", 0x36, value)
                        },
                    )
                }
            }
            val settingOffset = if (showLeaveAutoLock) 1 else 0
            AnimatedSettingItem(playEntrance, index = settingOffset) {
                BikeLockSliderSection(
                    args = args,
                    title = "自动感应距离",
                    options = listOf("近", "中", "远"),
                    selected = autoSensingDistance - 1,
                    onSelect = { index -> autoSensingDistance = index + 1 },
                    onSelectFinished = { index ->
                        args.onSendSetting("reaction", 0x32, index + 1)
                    },
                )
            }
            AnimatedSettingItem(playEntrance, index = settingOffset + 1) {
                BikeLockReconfigurationRow(args, "重配遥控器", 0x34, 1, Icons.Default.Key)
            }
            AnimatedSettingItem(playEntrance, index = settingOffset + 2) {
                BikeLockReconfigurationRow(args, "重配 NFC 卡片", 0x35, 1, Icons.Default.CreditCard)
            }
        },
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(top = 12.dp)) {
                QtControlPanel(
                    args = args,
                    versionLabel = "DW",
                    minimalProduct = false,
                    engineOn = dwPowered,
                    locked = dwLocked,
                    onToggleEngine = {
                        val next = !dwPowered
                        dwPowered = next
                        args.onSendCommand(if (next) 0x24 else 0x23, 1)
                    },
                    onLock = {
                        dwLocked = true
                        args.onSendCommand(0x21, 0)
                    },
                    onUnlock = {
                        dwLocked = false
                        args.onSendCommand(0x21, 1)
                    },
                    coolingDown = false,
                    runAction = { action -> action() },
                    showFindCar = true,
                    trunkActionAsRefresh = trunkActionAsRefresh,
                )
            }
        }
    }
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
    val vibrate = rememberTapVibration()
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
                    if (accepted) {
                        // 上电震 1 下，断电震 2 下。
                        vibrate(if (poweredOn) 2 else 1)
                        args.onSendCommand(if (poweredOn) 0x23 else 0x24, 1)
                    }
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
