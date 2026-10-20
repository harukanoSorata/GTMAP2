/**
 * 「蓝牙高级选项」页：车锁 BLE 模组固件升级（NS-IUS DFU）+ 运行日志。
 *
 * 连接**复用 App 现成的「无配对控车」连接**（同一套 GATT + 静态/动态 HOTP 鉴权，
 * 不需要系统配对/Bond）：已连上就直接显示"当前已连接设备"；没连上就扫描
 * （DEV- 前缀 / RSSI ≥ -70）选中设备，依然由那套车控连接完成鉴权，再独占该会话升级。
 * 不要求设备在车库内，也不需要云端记录。
 *
 * 边界：Compose/UI feature；OTA 逻辑全部在 `device/bikelock/ota`。
 * 与 App/仪表 HTTP OTA（`com.gtapp.gtmap.ota` / 高级设置里的「OTA 升级」）**不是同一件事**。
 */
package com.gtapp.gtmap

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtapp.gtmap.device.bikelock.ota.OtaConnectionMode
import com.gtapp.gtmap.device.bikelock.ota.OtaCoordinator
import com.gtapp.gtmap.device.bikelock.ota.OtaScanDevice
import com.gtapp.gtmap.device.bikelock.ota.OtaStage
import com.gtapp.gtmap.ui.component.FullScreenPanel
import com.gtapp.gtmap.ui.component.HtmlCard
import com.gtapp.gtmap.ui.component.SectionTitle
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

@Composable
internal fun BluetoothAdvancedOptionsScreen(
    darkMode: Boolean,
    onBack: () -> Unit,
) {
    BackHandler {
        OtaCoordinator.onScreenClosed()
        onBack()
    }
    val context = LocalContext.current
    LaunchedEffect(Unit) { OtaCoordinator.initialize(context) }
    val otaState by OtaCoordinator.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let { OtaCoordinator.selectPackage(context, it) }
    }
    var confirmStart by remember { mutableStateOf(false) }

    val textColor = if (darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight

    FullScreenPanel(
        darkMode = darkMode,
        title = "蓝牙高级选项",
        titleColor = textColor,
        onBack = {
            OtaCoordinator.onScreenClosed()
            onBack()
        },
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
                    text = "车锁蓝牙模组固件升级（OTA · 车厂工具）",
                    color = textColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "仅用于升级车锁内的蓝牙模组固件（国民 N32WB03x / NS-IUS）。" +
                        "连接复用 App 的无配对控车实现：App 级 HOTP 鉴权，不需要系统配对/Bond。" +
                        "升级期间保持车辆上电、手机靠近，切勿断开蓝牙或退出应用。",
                    color = subtitleColor,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            // ---------------- 目标设备 ----------------
            HtmlCard(darkMode = darkMode) {
                if (otaState.connectionMode == OtaConnectionMode.APP_CONNECTED) {
                    // 无配对控车已连上：不让用户选择，直接显示当前设备。
                    SectionTitle(text = "当前已连接设备")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .background(
                                if (darkMode) Color(0xFF111827) else Color(0xFFF3F4F6),
                                RoundedCornerShape(12.dp),
                            )
                            .padding(12.dp),
                    ) {
                        Text(
                            text = "当前已连接设备：${otaState.connectedDeviceName ?: "未知设备"}",
                            color = Color(0xFF16A34A),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = otaState.connectedDeviceAddress ?: "",
                            color = subtitleColor,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Text(
                            text = "已使用 App 车控连接，无需扫描/选择；升级时会自动独占该连接。",
                            color = subtitleColor,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                } else {
                    SectionTitle(text = "目标设备")
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { OtaCoordinator.startScan() },
                            enabled = !otaState.scanning && !otaState.isBusy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = HtmlReplicaColors.Primary,
                                contentColor = Color.White,
                                disabledContainerColor = Color(0xFFE5E7EB),
                                disabledContentColor = Color(0xFF9CA3AF),
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = if (otaState.scanning) "扫描中…" else "扫描附近设备",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                        OutlinedButton(
                            onClick = { OtaCoordinator.stopScan() },
                            enabled = otaState.scanning,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        ) {
                            Text("停止扫描", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }

                    if (otaState.stage == OtaStage.CONNECTING) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .background(
                                    if (darkMode) Color(0xFF111827) else Color(0xFFF3F4F6),
                                    RoundedCornerShape(12.dp),
                                )
                                .padding(12.dp),
                        ) {
                            Text(
                                text = "正在建立无配对控车连接…",
                                color = HtmlReplicaColors.Primary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "复用 App 车控连接：GATT → 静态握手 → 动态 HOTP（免系统配对/Bond）",
                                color = subtitleColor,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Text(
                                text = otaState.stepText,
                                color = subtitleColor,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    } else {
                        Text(
                            text = "未连接车锁：扫描后选中设备，连接复用 App 的无配对控车实现，鉴权成功后即可升级。",
                            color = subtitleColor,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        DeviceScanList(
                            devices = otaState.devices,
                            scanning = otaState.scanning,
                            darkMode = darkMode,
                            subtitleColor = subtitleColor,
                            onConnect = { device -> OtaCoordinator.connect(device.address, device.name) },
                        )
                    }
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
                        enabled = otaState.canStart,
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

                if (otaState.stage == OtaStage.RUNNING || otaState.stage == OtaStage.SUCCESS) {
                    LinearProgressIndicator(
                        progress = { otaState.progressPercent.coerceIn(0, 100) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .height(6.dp),
                        color = HtmlReplicaColors.Primary,
                        trackColor = if (darkMode) Color(0xFF1F2937) else Color(0xFFE5E7EB),
                    )
                }
                if (otaState.stepText.isNotBlank()) {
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
                        text = "升级完成：设备重启后可重新扫描连接查看版本。",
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
                    "目标：${otaState.connectedDeviceName ?: "—"}（${otaState.connectedDeviceAddress ?: "—"}）\n" +
                        "升级期间请保持车辆上电、手机靠近车载蓝牙模组，不要断开蓝牙或退出应用。\n" +
                        "升级失败会停留在旧固件，但需要重新开始。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmStart = false
                    OtaCoordinator.start()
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
private fun DeviceScanList(
    devices: List<OtaScanDevice>,
    scanning: Boolean,
    darkMode: Boolean,
    subtitleColor: Color,
    onConnect: (OtaScanDevice) -> Unit,
) {
    if (devices.isEmpty()) {
        Text(
            text = if (scanning) {
                "正在扫描附近设备…（只显示名称以 DEV- 开头、信号 ≥ -70dBm 的车锁；约 5 秒未再出现会自动移除）"
            } else {
                "点「扫描附近设备」查找可升级的车锁蓝牙模组（过滤规则与旧工具一致：DEV- 前缀 + 信号 ≥ -70dBm）"
            },
            color = subtitleColor,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 10.dp),
        )
        return
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .heightIn(max = 240.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(devices, key = { it.address }) { device ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (darkMode) Color(0xFF111827) else Color(0xFFF9FAFB),
                        RoundedCornerShape(10.dp),
                    )
                    .clickable { onConnect(device) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        color = if (darkMode) Color.White else Color(0xFF111827),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${device.address}  ·  RSSI ${device.rssi} dBm",
                        color = subtitleColor,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "连接",
                    color = HtmlReplicaColors.Primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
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
