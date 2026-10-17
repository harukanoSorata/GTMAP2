package com.gtapp.gtmap.garage
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.gtapp.gtmap.garage.ui.nightSurfaceBorder
import com.gtapp.gtmap.garage.ui.nightSurfaceShadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.device.instrument.connection.internal.RemoteThemeMode
import com.gtapp.gtmap.vehicle.domain.AddDeviceContext
import com.gtapp.gtmap.vehicle.domain.VehicleModuleType

@Composable
internal fun GarageDrawer(
    darkMode: Boolean,
    accountTitle: String,
    accountSubtitle: String,
    onOpenUserProfile: () -> Unit,
    onOpenPermissionManager: () -> Unit,
    onOpenSupport: () -> Unit,
    remoteThemeMode: RemoteThemeMode,
    remoteThemeEffectiveNight: Boolean,
    onSelectRemoteThemeMode: (RemoteThemeMode) -> Unit
) {
    // Keep the drawer background identical to the garage root surface so the
    // pushed page's rounded corners cannot reveal a mismatched triangle.
    val panel = if (darkMode) GarageColors.SurfaceDark else GarageColors.SurfaceLight
    val text = if (darkMode) Color.White else Color(0xFF111827)
    val secondary = if (darkMode) GarageColors.SubtitleDark else GarageColors.SubtitleLight
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(panel)
    ) {
        val themeSpacer = ((maxHeight - 500.dp) * 0.8f).coerceAtLeast(96.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 26.dp)
                // Leave a little more breathing room above the account header so the
                // drawer content starts lower on tall and compact screens alike.
                .padding(top = 56.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)
        ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (darkMode) Color(0xFF4A4A4A) else Color(0xFFD1D1D1)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Person, contentDescription = null, tint = if (darkMode) Color(0xFFD0D0D0) else Color(0xFF777777), modifier = Modifier.size(46.dp))
            }
            Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                Text(accountTitle, color = text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = accountSubtitle,
                    color = secondary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        androidx.compose.material3.HorizontalDivider(
            modifier = Modifier.padding(top = 24.dp, bottom = 12.dp),
            color = if (darkMode) Color(0xFF374151) else Color(0xFFE5E7EB)
        )

        GarageDrawerRow(Icons.Default.Person, "账号资料", text, onOpenUserProfile, large = true)
        GarageDrawerRow(Icons.Default.Settings, "系统权限管理", text, onOpenPermissionManager, large = true)
        GarageDrawerRow(Icons.Default.Feedback, "联系在线客服", text, onOpenSupport, large = true)

        // Reserve the remaining viewport so the theme control stays at the
        // bottom on tall screens, while still allowing the drawer to scroll.
        Spacer(modifier = Modifier.height(themeSpacer))
        androidx.compose.material3.HorizontalDivider(
            modifier = Modifier.padding(top = 18.dp, bottom = 12.dp),
            color = if (darkMode) Color(0xFF4A4A4A) else Color(0xFFE5E5E5)
        )
        GarageThemeModeSection(
            remoteThemeMode = remoteThemeMode,
            remoteThemeEffectiveNight = remoteThemeEffectiveNight,
            textColor = text,
            secondary = secondary,
            onSelectRemoteThemeMode = onSelectRemoteThemeMode
        )
        }
    }
}

@Composable
private fun GarageThemeModeSection(
    remoteThemeMode: RemoteThemeMode,
    remoteThemeEffectiveNight: Boolean,
    textColor: Color,
    secondary: Color,
    onSelectRemoteThemeMode: (RemoteThemeMode) -> Unit
) {
    val darkMode = remoteThemeEffectiveNight
    val track = if (darkMode) Color(0xFF3A3A3A) else Color(0xFFF0F2F5)
    val selectedBackground = if (darkMode) Color(0xFF666666) else Color.White
    val currentLabel = when (remoteThemeMode) {
        RemoteThemeMode.Day -> "白天"
        RemoteThemeMode.Night -> "黑夜"
        RemoteThemeMode.Auto -> if (remoteThemeEffectiveNight) "黑夜" else "白天"
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Brightness6,
                contentDescription = null,
                tint = secondary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "主题模式",
                color = textColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 7.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = currentLabel,
                color = secondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(track)
                .padding(3.dp)
        ) {
            listOf(
                RemoteThemeMode.Day to "白天",
                RemoteThemeMode.Night to "黑夜",
                RemoteThemeMode.Auto to "自动"
            ).forEach { (mode, label) ->
                val selected = remoteThemeMode == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) selectedBackground else Color.Transparent)
                        .clickable {
                            onSelectRemoteThemeMode(mode)
                        }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) textColor else secondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun GarageDrawerSectionTitle(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(bottom = 5.dp)
    )
}

@Composable
private fun GarageDrawerRow(
    icon: ImageVector,
    title: String,
    secondary: Color,
    onClick: () -> Unit,
    trailing: String? = null,
    large: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (large) 72.dp else 56.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(vertical = if (large) 10.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = secondary, modifier = Modifier.size(if (large) 29.dp else 23.dp))
        Text(
            text = title,
            color = secondary,
            fontSize = if (large) 21.sp else 16.sp,
            fontWeight = if (large) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(start = if (large) 20.dp else 14.dp)
        )
        if (trailing != null) {
            Text(trailing, color = secondary, fontSize = 12.sp, modifier = Modifier.padding(end = 5.dp))
        }
        if (!large) {
            Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = secondary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun GarageDrawerToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    textColor: Color,
    secondary: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = secondary, modifier = Modifier.size(29.dp))
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(title, color = textColor, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = GarageColors.Primary,
                uncheckedThumbColor = secondary,
                uncheckedTrackColor = if (secondary == GarageColors.SubtitleDark) Color(0xFF374151) else Color(0xFFE5E7EB)
            )
        )
    }
}
