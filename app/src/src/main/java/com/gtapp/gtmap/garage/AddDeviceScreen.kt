package com.gtapp.gtmap.garage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.garage.ui.nightSurfaceBorder
import com.gtapp.gtmap.garage.ui.nightSurfaceShadow
import com.gtapp.gtmap.vehicle.domain.AddDeviceContext

@Composable
internal fun AddDeviceScreen(
    darkMode: Boolean,
    context: AddDeviceContext = AddDeviceContext.CreateVehicle,
    backHandlerEnabled: Boolean = true,
    onBack: () -> Unit,
    onScanCode: () -> Unit,
    onSearchBluetooth: () -> Unit
) {
    BackHandler(enabled = backHandlerEnabled, onBack = onBack)
    val background = if (darkMode) Color(0xFF111214) else Color(0xFFF2F4F7)
    val titleColor = if (darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (darkMode) Color(0xFFA3A3A3) else Color(0xFF6B7280)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回车库",
                    tint = titleColor,
                    modifier = Modifier.size(27.dp)
                )
            }
            Text(
                text = "添加新设备",
                color = titleColor,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        Text(
            text = "选择您身边的方式配对附近的智能硬件",
            color = subtitleColor,
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 24.dp)
        )

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            AddDeviceOptionCard(
                darkMode = darkMode,
                icon = Icons.Default.QrCodeScanner,
                title = "扫码连接",
                description = "扫描投屏仪表或 TBOX 设备码，完成设备绑定。",
                onClick = onScanCode
            )
            AddDeviceOptionCard(
                darkMode = darkMode,
                icon = Icons.Default.Bluetooth,
                title = "蓝牙搜索",
                description = "开启系统蓝牙，搜索并配对附近的蓝牙车锁。",
                onClick = onSearchBluetooth
            )
        }
    }
}

@Composable
private fun AddDeviceOptionCard(
    darkMode: Boolean,
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    val cardColor = if (darkMode) Color(0xFF202226) else Color.White
    val titleColor = if (darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (darkMode) Color(0xFFA3A3A3) else Color(0xFF6B7280)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 112.dp)
            .nightSurfaceShadow(darkMode, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(cardColor)
            .nightSurfaceBorder(darkMode, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = GarageColors.Primary,
            modifier = Modifier.size(30.dp)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp, end = 12.dp)
        ) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = description,
                color = subtitleColor,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 5.dp)
            )
        }
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = subtitleColor,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
