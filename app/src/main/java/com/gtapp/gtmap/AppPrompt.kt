package com.gtapp.gtmap

import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme

enum class AppPromptTone {
    Info,
    Success,
    Warning
}

data class AppPromptState(
    val tag: String? = null,
    val title: String,
    val message: String,
    val tone: AppPromptTone = AppPromptTone.Info,
    val confirmLabel: String = "知道了",
    val dismissLabel: String? = null,
    val autoDismissMillis: Long? = null,
    val confirmEnabled: Boolean = true,
    val dismissEnabled: Boolean = true,
    val barrierDismissible: Boolean = true,
    val onConfirm: (() -> Unit)? = null,
    val onDismiss: (() -> Unit)? = null
)

enum class ManagedPermissionType {
    Location,
    Camera,
    BluetoothConnect,
    NearbyDevices,
    Notifications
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
                if (!prompt.barrierDismissible) {
                    return@clickable
                }
                prompt.onDismiss?.invoke()
                onClear()
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .shadow(
                    elevation = if (darkMode) 0.dp else 12.dp,
                    shape = RoundedCornerShape(28.dp)
                )
                .clip(RoundedCornerShape(28.dp))
                .background(if (darkMode) Color(0xFF1E1E1E) else Color.White)
                .border(
                    width = 1.dp,
                    color = if (darkMode) Color(0xFF2A2A2A) else Color(0xFFF3F4F6),
                    shape = RoundedCornerShape(28.dp)
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .padding(22.dp)
        ) {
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
                            enabled = prompt.dismissEnabled,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (!prompt.dismissEnabled) return@PromptActionButton
                                prompt.onDismiss?.invoke()
                                onClear()
                            }
                        )
                    }
                    if (prompt.confirmLabel.isNotBlank()) {
                        PromptActionButton(
                            label = prompt.confirmLabel,
                            primary = true,
                            enabled = prompt.confirmEnabled,
                            tone = prompt.tone,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (!prompt.confirmEnabled) return@PromptActionButton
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
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(tint.copy(alpha = 0.12f))
            .padding(11.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun PromptActionButton(
    label: String,
    primary: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    tone: AppPromptTone = AppPromptTone.Info,
    onClick: () -> Unit
) {
    val background = when {
        !enabled && primary -> tone.color().copy(alpha = 0.35f)
        primary -> tone.color()
        else -> Color.Transparent
    }
    val contentColor = when {
        !enabled -> Color(0xFF9CA3AF)
        primary -> Color.White
        else -> Color(0xFF4B5563)
    }
    val border = when {
        !enabled -> Color(0xFFE5E7EB)
        primary -> Color.Transparent
        else -> Color(0xFFE5E7EB)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(background)
            .border(1.dp, border, RoundedCornerShape(18.dp))
            .clickable(enabled = enabled) { onClick() }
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
        AppPromptTone.Warning -> Color(0xFFF97316)
    }
}
