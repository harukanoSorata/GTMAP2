/**
 * 统一浮层：底部弹层、侧边栏、中心对话框。
 *
 * 边界：共享 UI 组件/主题；不含业务逻辑。所有菜单/弹层必须优先复用本文件，
 * 不要在各 feature 内重复写 ModalBottomSheet/Dialog 的圆角、scrim、返回与关闭逻辑。
 */
package com.gtapp.gtmap.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

internal val GtOverlayCorner: Dp = 28.dp

private fun sheetContainer(darkMode: Boolean): Color =
    if (darkMode) HtmlReplicaColors.CardDark else Color.White

private fun sheetContent(darkMode: Boolean): Color =
    if (darkMode) Color(0xFFE8EAED) else Color(0xFF111827)

private fun scrimColor(darkMode: Boolean): Color =
    if (darkMode) Color(0x99000000) else Color(0x66000000)

/**
 * 统一底部弹层：同一圆角、同一遮罩、同一拖拽条、同一关闭语义。
 * [content] 直接拿到 ColumnScope，避免各页再套一层不一致的 Column。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GtBottomSheet(
    darkMode: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
        shape = RoundedCornerShape(topStart = GtOverlayCorner, topEnd = GtOverlayCorner),
        containerColor = sheetContainer(darkMode),
        contentColor = sheetContent(darkMode),
        scrimColor = scrimColor(darkMode),
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .background(
                            color = if (darkMode) Color(0x66FFFFFF) else Color(0x33000000),
                            shape = RoundedCornerShape(2.dp),
                        ),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 8.dp),
            content = content,
        )
    }
}

/**
 * 统一侧边栏：左侧滑入、78% 宽度、遮罩点击关闭、返回键关闭、右上角关闭按钮。
 * 页面内容不再被推挤，交互更可预测，也避免各页自己维护 offset/阴影。
 */
@Composable
internal fun GtSideDrawer(
    visible: Boolean,
    darkMode: Boolean,
    onDismiss: () -> Unit,
    widthFraction: Float = 0.78f,
    containerColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor(darkMode))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onDismiss() },
            )
        }
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(initialOffsetX = { -it }),
            exit = slideOutHorizontally(targetOffsetX = { -it }),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(widthFraction)
                    .background(containerColor ?: if (darkMode) HtmlReplicaColors.SurfaceDark else Color.White)
                    .pointerInput(onDismiss) {
                        var dragDistance = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { _, amount -> dragDistance += amount },
                            onDragEnd = {
                                if (dragDistance < -72f) onDismiss()
                                dragDistance = 0f
                            },
                            onDragCancel = { dragDistance = 0f },
                        )
                    }
                    // Consume taps on empty drawer space so they do not reach the scrim.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {},
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                    content = content,
                )

            }
        }
    }
}

/**
 * 统一中心对话框：同一宽度上限、圆角、背景色、点击外部关闭。
 */
@Composable
internal fun GtDialog(
    darkMode: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = modifier.widthIn(max = 440.dp),
            shape = RoundedCornerShape(GtOverlayCorner),
            color = sheetContainer(darkMode),
            contentColor = sheetContent(darkMode),
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                content = content,
            )
        }
    }
}

/** 统一菜单行分隔线颜色。 */
@Composable
internal fun GtOverlayDividerColor(darkMode: Boolean): Color =
    if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFE5E7EB)
