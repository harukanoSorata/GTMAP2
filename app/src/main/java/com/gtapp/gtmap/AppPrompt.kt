/**
 * 全局提示/确认弹窗的 Compose UI 与状态模型。
 *
 * 边界：应用入口/兼容层；不新增设备协议逻辑。
 */
package com.gtapp.gtmap

import android.app.Dialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.material3.MaterialTheme
import com.gtapp.gtmap.garage.ui.nightSurfaceBorder
import com.gtapp.gtmap.garage.ui.nightSurfaceShadow

enum class AppPromptTone {
    Info,
    Success,
    Warning
}

data class AppPromptState(
    val title: String,
    val message: String,
    val tone: AppPromptTone = AppPromptTone.Info,
    val confirmLabel: String = "知道了",
    val dismissLabel: String? = null,
    val autoDismissMillis: Long? = null,
    val onConfirm: (() -> Unit)? = null,
    val onDismiss: (() -> Unit)? = null
)

/**
 * 错误弹窗闸门：连接类/瞬时错误不再"一出现就弹"，避免刚开 App 点按钮就被糊一脸。
 *
 * 规则：
 * - 同一标题+内容的错误在 [windowMillis] 内要出现 [minOccurrences] 次；
 * - 满足次数后再等 [settleMillis] 才真正弹出（期间若不再出现也不再补弹）；
 * - 弹出后 [cooldownMillis] 内不再弹同类错误。
 *
 * 用户点按钮触发的"确认类"提示不经过这里（见 MainActivity.showPrompt）。
 */
internal class AppErrorPromptGate(
    private val scope: CoroutineScope,
    private val settleMillis: Long = 10_000L,
    private val minOccurrences: Int = 3,
    private val windowMillis: Long = 120_000L,
    private val cooldownMillis: Long = 120_000L,
) {
    private val occurrences = mutableMapOf<String, MutableList<Long>>()
    private var lastShownAt = 0L
    private var pendingJob: Job? = null

    fun submit(state: AppPromptState, show: (AppPromptState) -> Unit) {
        val now = System.currentTimeMillis()
        if (now - lastShownAt < cooldownMillis) return
        val key = state.title + "|" + state.message
        val times = occurrences.getOrPut(key) { mutableListOf() }
        times.removeAll { now - it > windowMillis }
        times += now
        if (times.size < minOccurrences) return
        if (pendingJob?.isActive == true) return
        pendingJob = scope.launch {
            delay(settleMillis)
            val current = System.currentTimeMillis()
            if (current - lastShownAt < cooldownMillis) return@launch
            lastShownAt = current
            occurrences.clear()
            show(state)
        }
    }
}

enum class ManagedPermissionType {
    Location,
    Camera,
    BluetoothConnect,
    NearbyDevices,
    Notifications,
    NotificationAccess
}

data class ManagedPermissionUiItem(
    val type: ManagedPermissionType,
    val title: String,
    val summary: String,
    val status: String,
    val granted: Boolean
)

@Composable
fun AppPromptHost(
    state: AppPromptState?,
    darkMode: Boolean,
    onClear: () -> Unit
) {
    val prompt = state ?: return

    LaunchedEffect(prompt) {
        val timeout = prompt.autoDismissMillis ?: return@LaunchedEffect
        kotlinx.coroutines.delay(timeout)
        prompt.onDismiss?.invoke()
        onClear()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (darkMode) Color(0xB2000000) else Color(0x99000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                prompt.onDismiss?.invoke()
                onClear()
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .nightSurfaceShadow(
                    darkMode = darkMode,
                    shape = sheetShape,
                    lightElevation = 12.dp,
                    darkElevation = 3.dp,
                )
                .clip(sheetShape)
                .background(if (darkMode) Color(0xFF202226) else Color.White)
                .nightSurfaceBorder(darkMode, sheetShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .navigationBarsPadding()
                .padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 22.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 38.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (darkMode) Color(0x66FFFFFF) else Color(0x33000000)),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                PromptBadge(
                    icon = prompt.tone.icon(),
                    tint = prompt.tone.color()
                )
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text(
                        text = prompt.title,
                        color = if (darkMode) Color.White else Color(0xFF111827),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = prompt.message,
                        color = if (darkMode) Color(0xFF9CA3AF) else Color(0xFF6B7280),
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }

            val showButtons = prompt.dismissLabel != null || prompt.confirmLabel.isNotBlank()
            if (showButtons) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 22.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (prompt.dismissLabel != null) {
                        PromptActionButton(
                            label = prompt.dismissLabel,
                            primary = false,
                            darkMode = darkMode,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                prompt.onDismiss?.invoke()
                                onClear()
                            }
                        )
                    }
                    if (prompt.confirmLabel.isNotBlank()) {
                        PromptActionButton(
                            label = prompt.confirmLabel,
                            primary = true,
                            darkMode = darkMode,
                            tone = prompt.tone,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                prompt.onConfirm?.invoke()
                                onClear()
                            }
                        )
                    }
                }
            }
        }
    }
}

class AppPromptDialogController(
    private val activity: ComponentActivity,
    private val darkMode: Boolean = false
) {
    private var dialog: Dialog? = null

    fun show(state: AppPromptState) {
        dismiss()
        val promptDialog = Dialog(activity).apply {
            window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            setCancelable(true)
            setCanceledOnTouchOutside(true)
            setContentView(
                ComposeView(activity).apply {
                    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                    // Dialog 的 DecorView 不在 Activity 的 View 树内，必须显式挂载
                    // ViewTree owners，否则 ComposeView 会抛
                    // "ViewTreeLifecycleOwner not found" 直接崩掉。
                    this.setViewTreeLifecycleOwner(activity)
                    this.setViewTreeSavedStateRegistryOwner(activity)
                    this.setViewTreeViewModelStoreOwner(activity)
                    setContent {
                        MaterialTheme {
                            AppPromptHost(
                                state = state,
                                darkMode = darkMode,
                                onClear = { dismiss() }
                            )
                        }
                    }
                },
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        dialog = promptDialog
        promptDialog.show()
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }
}

@Composable
private fun PromptBadge(
    icon: ImageVector,
    tint: Color
) {
    Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
}

@Composable
private fun PromptActionButton(
    label: String,
    primary: Boolean,
    darkMode: Boolean,
    modifier: Modifier = Modifier,
    tone: AppPromptTone = AppPromptTone.Info,
    onClick: () -> Unit
) {
    val background = if (primary) tone.color() else Color(0xFFF3F4F6)
    val contentColor = if (primary) Color.White else Color(0xFF4B5563)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(background)
            .nightSurfaceBorder(darkMode, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = contentColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun AppPromptTone.icon(): ImageVector {
    return when (this) {
        AppPromptTone.Info -> Icons.Default.Info
        AppPromptTone.Success -> Icons.Default.CheckCircle
        AppPromptTone.Warning -> Icons.Default.Warning
    }
}

private fun AppPromptTone.color(): Color {
    return when (this) {
        AppPromptTone.Info -> Color(0xFF0066FF)
        AppPromptTone.Success -> Color(0xFF16A34A)
        AppPromptTone.Warning -> Color(0xFFDC2626)
    }
}
