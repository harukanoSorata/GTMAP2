/**
 * 车辆命名对话框。
 *
 * 边界：车库 UI/导航；不承载设备协议。
 */
package com.gtapp.gtmap.garage.vehicle

import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.gtapp.gtmap.garage.ui.nightSurfaceBorder
import com.gtapp.gtmap.garage.ui.nightSurfaceShadow

/** Collects the optional display name after a vehicle container is first created. */
@Composable
internal fun VehicleNameDialog(
    defaultName: String,
    darkMode: Boolean,
    onConfirm: (String?) -> Unit,
    onSkip: () -> Unit,
) {
    var name by remember(defaultName) { mutableStateOf(defaultName) }
    val cardColor = if (darkMode) HtmlReplicaColors.CardDark else HtmlReplicaColors.CardLight
    val primaryText = if (darkMode) Color(0xFFF9FAFB) else Color(0xFF111827)
    val secondaryText = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    val border = if (darkMode) HtmlReplicaColors.BorderDark else HtmlReplicaColors.BorderLight

    Dialog(onDismissRequest = onSkip) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .nightSurfaceShadow(darkMode, RoundedCornerShape(18.dp), lightElevation = 8.dp, darkElevation = 3.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(cardColor)
                .nightSurfaceBorder(darkMode, RoundedCornerShape(18.dp))
                .padding(24.dp),
        ) {
            Text(
                text = "为新车辆命名",
                color = primaryText,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "也可稍后在车辆资料中修改",
                color = secondaryText,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(24) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("车辆名称") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = HtmlReplicaColors.Primary,
                    unfocusedBorderColor = border,
                    focusedTextColor = primaryText,
                    unfocusedTextColor = primaryText,
                    focusedLabelColor = HtmlReplicaColors.Primary,
                    unfocusedLabelColor = secondaryText,
                ),
            )
            Spacer(Modifier.height(22.dp))
            Button(
                onClick = {
                    val normalized = name.trim()
                    onConfirm(normalized.takeIf { it.isNotEmpty() && it != defaultName })
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                border = if (darkMode) androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)) else null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = HtmlReplicaColors.Primary,
                    contentColor = Color.White,
                ),
            ) {
                Text("确定", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = onSkip,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("稍后", color = secondaryText, fontWeight = FontWeight.Medium)
            }
        }
    }
}
