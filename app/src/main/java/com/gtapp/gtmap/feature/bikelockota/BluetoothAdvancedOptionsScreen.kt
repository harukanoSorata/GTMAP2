/**
 * 「蓝牙高级选项」页：车锁 BLE 模组固件升级（NS-IUS DFU）+ 批量循环 + 运行日志。
 *
 * 设计约定（2026-10-20 用户要求）：
 * - 页面按 **1 / 2 / 3 / 4 步骤** 排版：1 固件包 → 2 目标设备 → 3 升级 → 4 运行日志；
 * - 不写说明性文字，信息用排版/子卡片承载（排不整齐的就用子卡片框起来）；
 * - 整个页面一张大卡片，步骤内容用浅色子卡片分区；以后新增高级蓝牙功能继续往这里加步骤。
 *
 * 连接**复用 App 现成的「无配对控车」连接**（同一套 GATT + 静态/动态 HOTP 鉴权，不需要系统配对/Bond）。
 * 批量循环见 [com.gtapp.gtmap.device.bikelock.ota.OtaCoordinator]。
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
    // A single */* OpenDocument opens the native MIUI file manager. The
    // Google DocumentsUI opened by GetContent loops through orientation
    // relaunches on this ROM.
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let { OtaCoordinator.selectPackage(context, it) }
    }
    var confirmStart by remember { mutableStateOf(false) }

    val textColor = if (darkMode) Color.White else Color(0xFF111827)
    val subtitleColor = if (darkMode) HtmlReplicaColors.SubtitleDark else HtmlReplicaColors.SubtitleLight
    val subCardColor = if (darkMode) Color(0xFF111827) else Color(0xFFF3F4F6)
    val requestPackage: () -> Unit = {
        runCatching { picker.launch(arrayOf("*/*")) }
    }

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
            HtmlCard(darkMode = darkMode) {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    PackageStep(
                        otaState = otaState,
                        textColor = textColor,
                        subtitleColor = subtitleColor,
                        subCardColor = subCardColor,
                        onPickPackage = requestPackage,
                    )
                    DeviceStep(
                        otaState = otaState,
                        textColor = textColor,
                        subtitleColor = subtitleColor,
                        subCardColor = subCardColor,
                    )
                    UpgradeStep(
                        otaState = otaState,
                        textColor = textColor,
                        subtitleColor = subtitleColor,
                        subCardColor = subCardColor,
                        onStart = { confirmStart = true },
                        onCancel = { OtaCoordinator.cancel() },
                        onRequestPackage = requestPackage,
                    )
                    LogStep(
                        otaState = otaState,
                        textColor = textColor,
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
            text = { Text("${device.name}\n${device.address}\nRSSI ${device.rssi} dBm") },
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

// ---------------------------------------------------------------- 步骤标题

/** 步骤标题：数字圆点 + 标题（可带括号后缀，如「（自动循环OTA跳过此步）」），一眼看清 1/2/3/4 的顺序。 */
@Composable
private fun StepHeader(
    number: Int,
    title: String,
    textColor: Color,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    suffixColor: Color = textColor,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .background(HtmlReplicaColors.Primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = title,
            color = textColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 10.dp),
        )
        suffix?.let {
            Text(
                text = it,
                color = suffixColor,
                fontSize = 11.sp,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** 步骤内容的浅色子卡片容器。 */
@Composable
private fun SubCard(
    color: Color,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .background(color, RoundedCornerShape(12.dp))
            .padding(12.dp),
        content = { content() },
    )
}

// ---------------------------------------------------------------- 1 固件包

/** 1 固件包：当前包信息 + 选择按钮。 */
@Composable
private fun PackageStep(
    otaState: OtaUiState,
    textColor: Color,
    subtitleColor: Color,
    subCardColor: Color,
    onPickPackage: () -> Unit,
) {
    StepHeader(number = 1, title = "固件包", textColor = textColor)
    SubCard(color = subCardColor) {
        Text(
            text = otaState.packageName ?: "未选择固件包",
            color = textColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        otaState.packageSummary?.let { summary ->
            Text(
                text = summary,
                color = subtitleColor,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        otaState.packageSha256?.let { sha ->
            Text(
                text = "SHA-256 ${sha.take(24)}…",
                color = subtitleColor,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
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

// ---------------------------------------------------------------- 2 目标设备

/** 2 目标设备：已连接时只显示当前设备 + ✕；未连接时扫描列表供手动选择。 */
@Composable
private fun DeviceStep(
    otaState: OtaUiState,
    textColor: Color,
    subtitleColor: Color,
    subCardColor: Color,
) {
    StepHeader(
        number = 2,
        title = "目标设备",
        textColor = textColor,
        suffix = "（自动循环OTA跳过此步）",
        suffixColor = subtitleColor,
    )
    if (otaState.connectionMode == OtaConnectionMode.APP_CONNECTED) {
        SubCard(color = subCardColor) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = otaState.connectedDeviceName ?: "未知设备",
                        color = Color(0xFF16A34A),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                    Text("✕", color = Color(0xFFDC2626), fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
        SubCard(color = subCardColor) {
            Text(
                text = otaState.stepText,
                color = subtitleColor,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    } else {
        DeviceList(
            devices = otaState.devices,
            nameColor = textColor,
            subtitleColor = subtitleColor,
            subCardColor = subCardColor,
            onConnect = { device -> OtaCoordinator.connect(device.address, device.name) },
        )
    }
}

/** 扫描结果列表：一行一台设备（浅色子卡片），点击即用「无配对控车」连接。 */
@Composable
private fun DeviceList(
    devices: List<OtaScanDevice>,
    nameColor: Color,
    subtitleColor: Color,
    subCardColor: Color,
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
                    .background(subCardColor, RoundedCornerShape(10.dp))
                    .clickable { onConnect(device) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        color = nameColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${device.address}  ·  RSSI ${device.rssi} dBm",
                        color = subtitleColor,
                        fontSize = 10.sp,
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

// ---------------------------------------------------------------- 3 升级

/** 3 升级：单台开始/取消 + 批量开关 + 状态计数 + 刷入记录。 */
@Composable
private fun UpgradeStep(
    otaState: OtaUiState,
    textColor: Color,
    subtitleColor: Color,
    subCardColor: Color,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onRequestPackage: () -> Unit,
) {
    StepHeader(number = 3, title = "升级", textColor = textColor)

    SubCard(color = subCardColor) {
        SwitchLine(
            title = "每台人工确认",
            checked = otaState.manualConfirm,
            textColor = textColor,
            onCheckedChange = { OtaCoordinator.setManualConfirm(it) },
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "状态 ${otaState.batchPhaseText}",
                color = if (otaState.autoLoop) HtmlReplicaColors.Primary else subtitleColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            otaState.batchCurrentDevice?.takeIf { it.isNotBlank() }?.let { name ->
                Text(
                    text = name,
                    color = subtitleColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = "本批  成功 ${otaState.batchSuccess} · 失败 ${otaState.batchFailed} · 跳过 ${otaState.batchSkipped}",
            color = subtitleColor,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            text = "已记录  成功 ${otaState.historySuccessCount} · 失败 ${otaState.historyFailedCount}",
            color = subtitleColor,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
    }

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
            enabled = otaState.isBusy || otaState.autoLoop,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
        ) {
            Text("取消升级", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }

    // 自动循环 = 大按钮（和「开始升级」一样是"点击开始"的一次性动作，不是开关）；
    // 运行中按钮禁用，停止用同一行的「取消升级」。
    Button(
        onClick = {
            when {
                otaState.hasPackage -> OtaCoordinator.setAutoLoop(true)
                else -> {
                    OtaCoordinator.setAutoLoop(true) // 内部写提示：请先选择固件包
                    onRequestPackage()
                }
            }
        },
        enabled = !otaState.autoLoop,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .height(50.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color(0xFF166534),
            contentColor = Color.White,
            disabledContainerColor = Color(0xFF166534).copy(alpha = 0.4f),
            disabledContentColor = Color.White,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Text(
            text = "自动循环 OTA",
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }

    if (otaState.stage == OtaStage.RUNNING || otaState.stage == OtaStage.SUCCESS) {
        LinearProgressIndicator(
            progress = { otaState.progressPercent.coerceIn(0, 100) / 100f },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(6.dp),
            color = HtmlReplicaColors.Primary,
            trackColor = Color(0xFFE5E7EB),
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
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
    }

    if (otaState.history.isNotEmpty()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "刷入记录",
                color = textColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = { OtaCoordinator.clearBatchHistory() },
                enabled = !otaState.autoLoop,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            ) {
                Text("清空", fontSize = 12.sp, color = HtmlReplicaColors.Primary)
            }
        }
        SubCard(color = subCardColor) {
            otaState.history.take(8).forEachIndexed { index, record ->
                HistoryRow(
                    record = record,
                    subtitleColor = subtitleColor,
                    modifier = if (index == 0) Modifier else Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** 开关行：左标题、右开关；用两行同构排版，不写说明文字。 */
@Composable
private fun SwitchLine(
    title: String,
    checked: Boolean,
    textColor: Color,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = HtmlReplicaColors.Primary),
        )
    }
}

/** 一条刷入记录：✔/✖ + 时间 + 设备名 + MAC 尾号。 */
@Composable
private fun HistoryRow(
    record: OtaBatchRecord,
    subtitleColor: Color,
    modifier: Modifier = Modifier,
) {
    val success = record.outcome == OtaBatchOutcome.SUCCESS
    Row(
        modifier = modifier.fillMaxWidth(),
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

// ---------------------------------------------------------------- 4 运行日志

@Composable
private fun LogStep(
    otaState: OtaUiState,
    textColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepHeader(number = 4, title = "运行日志", textColor = textColor, modifier = Modifier.weight(1f))
        TextButton(
            onClick = { OtaCoordinator.clearLogs() },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        ) {
            Text("清空", fontSize = 12.sp, color = HtmlReplicaColors.Primary)
        }
    }
    OtaLogBox(
        logs = otaState.logs,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(220.dp),
    )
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
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

private val batchTimeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
