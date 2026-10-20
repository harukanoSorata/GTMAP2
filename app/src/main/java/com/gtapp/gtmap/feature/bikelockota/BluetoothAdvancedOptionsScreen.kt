/**
 * 「蓝牙高级选项」页：车锁 BLE 模组固件升级（NS-IUS DFU）+ 运行日志。
 *
 * 设计约定（2026-10-20 用户要求）：
 * - 页面只留可操作控件与日志，**不再在 UI 上写说明性注解**；说明统一放在本文件的 KDoc/行内注释里；
 * - 整个页面只有**一张大卡片**：设备 / 固件包 / 操作 / 日志都在这张卡片里；
 *   以后新增其它高级蓝牙功能时，直接往这张大卡片里加分节，不再拆成一堆小卡片。
 *
 * 连接**复用 App 现成的「无配对控车」连接**（同一套 GATT + 静态/动态 HOTP 鉴权，不需要系统配对/Bond）：
 * 已连上就直接显示"当前已连接设备"；没连上就扫描（DEV- 前缀 / RSSI ≥ -70）选中设备，依然由那套车控
 * 连接完成鉴权，再独占该会话升级。不要求设备在车库内，也不需要云端记录。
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import com.gtapp.gtmap.device.bikelock.ota.OtaUiState
import com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchOutcome
import com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchRecord
import com.gtapp.gtmap.ui.component.FullScreenPanel
import com.gtapp.gtmap.ui.component.HtmlCard
import com.gtapp.gtmap.ui.component.SectionTitle
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
        ) {
            // 整页只有这一张大卡片；以后的高级蓝牙功能继续往这里加分节即可。
            val requestPackage: () -> Unit = {
                runCatching {
                    picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                }
            }
            HtmlCard(darkMode = darkMode) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    BatchSection(
                        otaState = otaState,
                        textColor = textColor,
                        subtitleColor = subtitleColor,
                        onRequestPackage = requestPackage,
                    )
                    DeviceSection(
                        otaState = otaState,
                        darkMode = darkMode,
                        subtitleColor = subtitleColor,
                    )
                    PackageSection(
                        otaState = otaState,
                        subtitleColor = subtitleColor,
                        textColor = textColor,
                        onPickPackage = requestPackage,
                    )
                    ActionSection(
                        otaState = otaState,
                        darkMode = darkMode,
                        textColor = textColor,
                        onStart = { confirmStart = true },
                        onCancel = { OtaCoordinator.cancel() },
                    )
                    LogSection(
                        otaState = otaState,
                        subtitleColor = subtitleColor,
                    )
                }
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
                        "升级期间请勿断开蓝牙或退出应用。",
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

    // 批量循环：「人工确认」开关打开时，每台刷入前停在这里等人工决定。
    otaState.batchConfirmDevice?.let { device ->
        AlertDialog(
            onDismissRequest = { /* 必须显式选择：确认 / 跳过 / 停止循环 */ },
            title = { Text("确认刷入这台设备？") },
            text = {
                Text(
                    "${device.name}\n${device.address}\nRSSI ${device.rssi} dBm",
                )
            },
            confirmButton = {
                TextButton(onClick = { OtaCoordinator.confirmBatchDevice() }) {
                    Text("确认刷入", color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { OtaCoordinator.skipBatchDevice() }) { Text("跳过") }
                    TextButton(onClick = { OtaCoordinator.stopBatchLoop() }) { Text("停止循环") }
                }
            },
        )
    }
}

/**
 * 目标设备：有「无配对控车」连接时只展示当前设备；没有连接时展示扫描/连接控件。
 * 说明文字只放在代码注释里（用户要求 UI 不要注解）。
 */
@Composable
private fun DeviceSection(
    otaState: OtaUiState,
    darkMode: Boolean,
    subtitleColor: Color,
) {
    SectionTitle(text = "目标设备")
    if (otaState.connectionMode == OtaConnectionMode.APP_CONNECTED) {
        // 无配对控车已连上：直接显示当前设备；右侧 ✕ 用于「连错了 → 取消 → 手动换一台」。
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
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
                }
                TextButton(
                    onClick = { OtaCoordinator.cancelCurrentDevice() },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(
                        text = "✕",
                        color = Color(0xFFDC2626),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        return
    }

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
                text = "正在连接…",
                color = HtmlReplicaColors.Primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = otaState.stepText,
                color = subtitleColor,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    } else {
        DeviceScanList(
            devices = otaState.devices,
            darkMode = darkMode,
            subtitleColor = subtitleColor,
            onConnect = { device -> OtaCoordinator.connect(device.address, device.name) },
        )
    }
}

/** 固件包：zip（config.txt + dfu_setting.dat + 3 个 bin），解析/校验都在 OtaPackageParser。 */
@Composable
private fun PackageSection(
    otaState: OtaUiState,
    subtitleColor: Color,
    textColor: Color,
    onPickPackage: () -> Unit,
) {
    SectionTitle(text = "固件包")
    Text(
        text = otaState.packageName ?: "未选择固件包",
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
        onClick = onPickPackage,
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

/** 操作：开始/取消升级 + 进度 + 结果。 */
@Composable
private fun ActionSection(
    otaState: OtaUiState,
    darkMode: Boolean,
    textColor: Color,
    onStart: () -> Unit,
    onCancel: () -> Unit,
) {
    SectionTitle(text = "操作")
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(
            onClick = onStart,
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
            onClick = onCancel,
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
}

/** 运行日志：GtLog 同步输出到 logcat 的 `BikeLockOta` 标签。 */
@Composable
private fun LogSection(
    otaState: OtaUiState,
    subtitleColor: Color,
) {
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

/** 扫描结果列表：只展示设备名 / 地址 / RSSI，点击即用「无配对控车」连接。 */
@Composable
private fun DeviceScanList(
    devices: List<OtaScanDevice>,
    darkMode: Boolean,
    subtitleColor: Color,
    onConnect: (OtaScanDevice) -> Unit,
) {
    if (devices.isEmpty()) return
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


/**
 * 批量循环区（产线 200~300 台）：
 * - 「自动循环 OTA」打开后自动「扫描 → 抓取 → 刷入 → 记录 → 下一台」；
 *   **60 秒内扫不到下一台就中止**（电源座子有限，工人换好下一台后重新打开）；
 * - 「每台人工确认」打开后，每台刷入前弹窗等人确认（确认 / 跳过 / 停止循环）；
 * - 「刷入记录」落 App 私有目录：同 MAC + 同固件包 SHA 成功过会自动跳过（换新包可重刷）。
 * 这里只放开关与状态，说明性文字按用户要求留在代码注释里，不写在 UI 上。
 */
@Composable
private fun BatchSection(
    otaState: OtaUiState,
    textColor: Color,
    subtitleColor: Color,
    onRequestPackage: () -> Unit,
) {
    SectionTitle(text = "批量循环")
    SwitchRow(
        title = "自动循环 OTA",
        checked = otaState.autoLoop,
        // 开关始终可点：没选固件包时点开会提示并直接弹文件选择器，避免"灰着不知道为什么"。
        enabled = true,
        textColor = textColor,
        onCheckedChange = { checked ->
            when {
                !checked -> OtaCoordinator.setAutoLoop(false)
                otaState.hasPackage -> OtaCoordinator.setAutoLoop(true)
                else -> {
                    OtaCoordinator.setAutoLoop(true) // 内部会写提示：请先选择固件包
                    onRequestPackage()
                }
            }
        },
    )
    SwitchRow(
        title = "每台人工确认",
        checked = otaState.manualConfirm,
        enabled = true,
        textColor = textColor,
        onCheckedChange = { OtaCoordinator.setManualConfirm(it) },
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    ) {
        val current = otaState.batchCurrentDevice?.takeIf { it.isNotBlank() }
        Text(
            text = "状态：${otaState.batchPhaseText}" + (current?.let { " · $it" } ?: ""),
            color = if (otaState.autoLoop) HtmlReplicaColors.Primary else subtitleColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "本批：成功 ${otaState.batchSuccess} · 失败 ${otaState.batchFailed} · 跳过 ${otaState.batchSkipped}",
            color = subtitleColor,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
        Text(
            text = "已记录：成功 ${otaState.historySuccessCount} · 失败 ${otaState.historyFailedCount}",
            color = subtitleColor,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
        otaState.batchNotice?.let { notice ->
            Text(
                text = notice,
                color = Color(0xFFF59E0B),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }

    if (otaState.history.isNotEmpty()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) { SectionTitle(text = "刷入记录") }
            TextButton(
                onClick = { OtaCoordinator.clearBatchHistory() },
                enabled = !otaState.autoLoop,
            ) {
                Text("清空记录", fontSize = 12.sp, color = HtmlReplicaColors.Primary)
            }
        }
        Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            otaState.history.take(8).forEach { record ->
                BatchHistoryRow(record = record, subtitleColor = subtitleColor)
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    textColor: Color,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = textColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = HtmlReplicaColors.Primary),
        )
    }
}

@Composable
private fun BatchHistoryRow(
    record: OtaBatchRecord,
    subtitleColor: Color,
) {
    val success = record.outcome == OtaBatchOutcome.SUCCESS
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (success) "✔" else "✖",
            color = if (success) Color(0xFF16A34A) else Color(0xFFDC2626),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "${batchTimeFormat.format(Date(record.timestampMillis))}  ${record.name}",
            color = subtitleColor,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 6.dp),
        )
        Text(
            text = record.address.takeLast(8),
            color = subtitleColor,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

private val batchTimeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)