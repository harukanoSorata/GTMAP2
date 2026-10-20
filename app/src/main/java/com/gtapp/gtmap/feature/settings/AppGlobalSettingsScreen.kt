/**
 * 应用全局设置页。
 *
 * 边界：只承载 APP 级偏好，不进入车辆/设备协议。
 */
package com.gtapp.gtmap

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.ui.component.FullScreenPanel
import com.gtapp.gtmap.ui.component.HtmlCard
import com.gtapp.gtmap.ui.component.LeadingBadge
import com.gtapp.gtmap.ui.component.SectionTitle
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

@Composable
internal fun AppGlobalSettingsScreenReplica(
    darkMode: Boolean,
    openLastVehicleOnLaunch: Boolean,
    onOpenLastVehicleOnLaunchChange: (Boolean) -> Unit,
    onOpenCastAdvancedOptions: () -> Unit,
    onOpenBluetoothAdvancedOptions: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val textColor = if (darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    FullScreenPanel(
        darkMode = darkMode,
        title = "应用全局设置",
        titleColor = textColor,
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            HtmlCard(darkMode = darkMode) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LeadingBadge(
                        darkMode = darkMode,
                        icon = Icons.Default.PlayCircle,
                        tint = HtmlReplicaColors.Primary,
                    )
                    Text(
                        text = "启动直接进入上次车辆",
                        color = textColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).padding(start = 12.dp, end = 12.dp),
                    )
                    Switch(
                        checked = openLastVehicleOnLaunch,
                        onCheckedChange = onOpenLastVehicleOnLaunchChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = HtmlReplicaColors.Primary,
                        ),
                    )
                }
            }

            HtmlCard(darkMode = darkMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenCastAdvancedOptions)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LeadingBadge(
                        darkMode = darkMode,
                        icon = Icons.Default.Tune,
                        tint = HtmlReplicaColors.Primary,
                    )
                    Text(
                        text = "投屏高级选项",
                        color = textColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).padding(start = 12.dp, end = 12.dp),
                    )
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowRight,
                        contentDescription = null,
                        tint = subtitleColor,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            HtmlCard(darkMode = darkMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenBluetoothAdvancedOptions)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LeadingBadge(
                        darkMode = darkMode,
                        icon = Icons.Default.Bluetooth,
                        tint = HtmlReplicaColors.Primary,
                    )
                    Column(
                        modifier = Modifier.weight(1f).padding(start = 12.dp, end = 12.dp),
                    ) {
                        Text(
                            text = "蓝牙高级选项",
                            color = textColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "车锁蓝牙模组固件升级（OTA）与运行日志",
                            color = subtitleColor,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowRight,
                        contentDescription = null,
                        tint = subtitleColor,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}
