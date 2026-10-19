/**
 * 手动添加 4G/GPS 模块的浮层。
 *
 * 作为 QrScanActivity 内容区内的 Compose 浮层使用，不用独立 Dialog：
 * 这样遮罩能覆盖整屏（包括状态栏区域），退出动画也能和卡片一起完整播放。
 */
package com.gtapp.gtmap.feature.pairing

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors
import kotlinx.coroutines.delay

private const val ManualImeiEnterDurationMs = 220
private const val ManualImeiExitDurationMs = 180

@Composable
internal fun ManualImeiOverlay(
    darkMode: Boolean,
    onConfirm: (String) -> Unit,
    onDismissed: () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    var closeRequested by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    LaunchedEffect(closeRequested) {
        if (closeRequested) {
            delay(ManualImeiExitDurationMs.toLong() + 10L)
            onDismissed()
        }
    }
    val requestClose: () -> Unit = {
        if (!closeRequested) {
            visible = false
            closeRequested = true
        }
    }
    BackHandler(enabled = true, onBack = requestClose)

    Box(modifier = Modifier.fillMaxSize()) {
        // 遮罩和卡片分开做进入/退出，让用户能明确感知到“卡片层在移动、遮罩层在淡入淡出”。
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(ManualImeiEnterDurationMs)),
            exit = fadeOut(tween(ManualImeiExitDurationMs)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (darkMode) Color(0x99000000) else Color(0x66000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = requestClose,
                    ),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(ManualImeiEnterDurationMs)) + slideInVertically(
                    animationSpec = tween(ManualImeiEnterDurationMs, easing = FastOutSlowInEasing),
                    initialOffsetY = { it / 10 },
                ),
                exit = fadeOut(tween(ManualImeiExitDurationMs)) + slideOutVertically(
                    animationSpec = tween(ManualImeiExitDurationMs, easing = FastOutSlowInEasing),
                    targetOffsetY = { it / 10 },
                ),
            ) {
                ManualImeiCard(
                    darkMode = darkMode,
                    onCancel = requestClose,
                    onConfirm = onConfirm,
                )
            }
        }
    }
}

@Composable
private fun ManualImeiCard(
    darkMode: Boolean,
    onCancel: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val cardColor = if (darkMode) HtmlReplicaColors.CardDark else HtmlReplicaColors.CardLight
    val titleColor = if (darkMode) Color(0xFFF9FAFB) else Color(0xFF111827)
    val secondary = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    val fieldFill = if (darkMode) Color(0xFF1F2937) else Color(0xFFF9FAFB)
    val shape = RoundedCornerShape(28.dp)

    val submit: () -> Unit = {
        if (value.length == 15) {
            onConfirm(value)
        } else {
            error = "请输入 15 位有效 IMEI"
        }
    }

    Box(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth(0.88f)
            .clip(shape)
            .background(cardColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {},
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp),
        ) {
            Text(
                text = "手动添加 4G/GPS 模块",
                color = titleColor,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "请输入设备背面或包装上的 15 位 IMEI。",
                color = secondary,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = "设备 IMEI",
                color = secondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(8.dp))
            BasicTextField(
                value = value,
                onValueChange = {
                    value = it.filter { ch -> ch.isDigit() }.take(15)
                    error = null
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = TextStyle(
                    color = titleColor,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                ),
                cursorBrush = SolidColor(HtmlReplicaColors.Primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(fieldFill)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                text = "请输入 15 位 IMEI",
                                color = secondary,
                                fontSize = 14.sp,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            error?.let {
                Text(
                    text = it,
                    color = Color(0xFFEF4444),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (darkMode) Color(0xFF2A2D33) else Color(0xFFF3F4F6),
                        contentColor = if (darkMode) Color.White else Color(0xFF374151),
                    ),
                ) { Text("取消", fontWeight = FontWeight.SemiBold) }
                Button(
                    onClick = submit,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = HtmlReplicaColors.Primary),
                ) { Text("确认添加", fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}
