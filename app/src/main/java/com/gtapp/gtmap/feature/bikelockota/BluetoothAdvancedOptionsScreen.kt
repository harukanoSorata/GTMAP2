/**
 * 「蓝牙高级选项」页：车锁 BLE 模组固件升级（NS-IUS DFU）+ 运行日志。
 *
 * 边界：Compose/UI feature；OTA 逻辑全部在 `device/bikelock/ota`。
 * 与 App/仪表的 HTTP OTA（`com.gtapp.gtmap.ota` / 高级设置里的「OTA 升级」）**不是同一件事**。
 *
 * 入口：应用全局设置 → 蓝牙高级选项。
 */
package com.gtapp.gtmap

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockStatus
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockUiState
import com.gtapp.gtmap.device.bikelock.ota.OtaCoordinator
import com.gtapp.gtmap.device.bikelock.ota.OtaStage
import com.gtapp.gtmap.device.bikelock.ota.OtaUiState
import com.gtapp.gtmap.ui.component.FullScreenPanel
import com.gtapp.gtmap.ui.component.HtmlCard
import com.gtapp.gtmap.ui.component.SectionTitle
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

@Composable
internal fun BluetoothAdvancedOptionsScreen(
    darkMode: Boolean,
    bikeLockState: BikeLockUiState,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val otaState by OtaCoordinator.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let { OtaCoordinator.selectPackage(context, it) }
    }
    var confirmStart by remember { mutableStateOf(false) }

    val textColor = if (darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    val activeDevice = bikeLockState.activeDevice
    val lockReady = bikeLockState.isReady
    val lockStatusText = when {
        lockReady -> "已连接（就绪）"
        bikeLockState.status == BikeLockStatus.Connecting ||
            bikeLockState.status == BikeLockStatus.Discovering ||
            bikeLockState.status == BikeLockStatus.Authenticating -> "连接中…"
        else -> "未连接"
    }

    FullScreenPanel(
        darkMode = darkMode,
        title = "蓝牙高级选项",
        titleColor = textColor,
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // ---------------- 风险提示 ----------------
            HtmlCard(darkMode = darkMode) {
                Text(
                    text = "车锁蓝牙模组固件升级（OTA）",
                    color = textColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "仅用于升级车锁内的蓝牙模组固件（国民 N32WB03x / NS-IUS）。" +
                        "与「投屏高级选项」里的仪表 OTA 无关。" +
                        "升级期间必须保持车辆上电、手机靠近车锁，切勿断开蓝牙或退出应用；" +
                        "中途失败只会停在旧固件，但需要重新开始。",
                    color = subtitleColor,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            // ---------------- 当前车锁 ----------------
            HtmlCard(darkMode = darkMode) {
                SectionTitle(text = "当前车锁")
                Text(
                    text = activeDevice?.let { "${it.name}（${it.address}）" } ?: "尚未连接车锁",
                    color = textColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = "连接状态：$lockStatusText" +
                        (bikeLockState.error?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    color = if (lockReady) Color(0xFF16A34A) else Color(0xFFDC2626),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (!lockReady) {
                    Text(
                        text = "请先在车控页连接车锁，再回到这里升级。",
                        color = subtitleColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            // ---------------- 固件包 ----------------
            HtmlCard(darkMode = darkMode) {
                SectionTitle(text = "固件包")
                Text(
                    text = otaState.packageName ?: "尚未选择固件包（zip：config.txt + dfu_setting.dat + 3 个 bin）",
                    color = textColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp),
                )
                otaState.packageSummary?.let { summary ->
                    Text(
                        text = summary,
                        color = subtitleColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                otaState.packageSha256?.let { sha ->
                    Text(
                        text = "SHA-256：${sha.take(24)}…",
                        color = subtitleColor,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Button(
                    onClick = {
                        runCatching {
                            picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                        }
                    },
                    enabled = !otaState.isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HtmlReplicaColors.Primary,
                        contentColor = Color.White,
                        disabledContainerColor = Color(0xFFD1D5DB),
                        disabledContentColor = Color(0xFF6B7280),
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text("选择固件包（zip）", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }

            // ---------------- 操作 ----------------
            HtmlCard(darkMode = darkMode) {
                SectionTitle(text = "操作")
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { confirmStart = true },
                        enabled = otaState.canStart && lockReady,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFDC2626),
                            contentColor = Color.White,
                            disabledContainerColor = Color(0xFFE5E7EB),
                            disabledContentColor = Color(0xFF9CA3AF),
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    ) {
                        Text("开始升级", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { OtaCoordinator.cancel() },
                        enabled = otaState.isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    ) {
                        Text("取消升级", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = {
                        activeDevice?.address?.let(OtaCoordinator::selfTest)
                    },
                    enabled = lockReady && !otaState.isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Text("连接自检（MTU / DFU 特征，不写固件）", fontSize = 12.sp, maxLines = 1)
                }

                // 进度
                if (otaState.stage == OtaStage.RUNNING || otaState.stage == OtaStage.SUCCESS ||
                    otaState.stage == OtaStage.SELF_TESTING
                ) {
                    LinearProgressIndicator(
                        progress = { otaState.progressPercent.coerceIn(0, 100) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .height(6.dp),
                        color = HtmlReplicaColors.Primary,
                        trackColor = if (darkMode) Color(0xFF1F2937) else Color(0xFFE5E7EB),
                    )
                    Text(
                        text = "${otaState.stepText}  ${otaState.progressPercent}%",
                        color = textColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }

                otaState.error?.let { error ->
                    Text(
                        text = error,
                        color = Color(0xFFDC2626),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (otaState.stage == OtaStage.SUCCESS) {
                    Text(
                        text = "升级完成：等待设备重启后，车控页会自动重连。",
                        color = Color(0xFF16A34A),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            // ---------------- 日志 ----------------
            HtmlCard(darkMode = darkMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionTitle(text = "运行日志")
                    }
                    TextButton(onClick = { OtaCoordinator.clearLogs() }) {
                        Text("清空", fontSize = 12.sp, color = HtmlReplicaColors.Primary)
                    }
                }
                OtaLogBox(
                    logs = otaState.logs,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .height(240.dp),
                )
            }
        }
    }

    if (confirmStart) {
        AlertDialog(
            onDismissRequest = { confirmStart = false },
            title = { Text("确认开始升级？") },
            text = {
                Text(
                    "升级期间请保持车辆上电、手机靠近车锁，不要断开蓝牙或退出应用。\n" +
                        "升级失败会停留在旧固件，但需要重新开始。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmStart = false
                    activeDevice?.address?.let(OtaCoordinator::start)
                }) {
                    Text("开始升级", color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmStart = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun OtaLogBox(
    logs: List<String>,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(logs.lastIndex) }
        }
    }
    Box(
        modifier = modifier
            .background(Color(0xFF0B1220), RoundedCornerShape(12.dp))
            .padding(10.dp),
    ) {
        if (logs.isEmpty()) {
            Text(
                text = "（暂无日志）",
                color = Color(0xFF64748B),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
        } else {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                items(logs) { line ->
                    Text(
                        text = line,
                        color = Color(0xFF93C5FD),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}
