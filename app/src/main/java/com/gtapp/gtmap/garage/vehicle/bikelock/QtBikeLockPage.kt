/**
 * QT 厂商车锁页（独立）。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 *
 * 依据厂家《蓝牙主机版本管理（QT）》表（2026-11-03 版本）：
 * - 版本号 4 位：`Q T [功能版本号] [产品序号]`（如 QT01 / QT02，与 DW01 同规则）；
 * - 产品 1：开锁 0x21/01、关锁 0x21/00、上电 0x24/01、下电 0x23/01、开尾箱锁 0x22/01；
 *   设置：蓝牙感应距离 0x32（1 近 / 2 中 / 3 远，查询 0x16）、离开自动锁车 0x36（0 关 / 1 开，查询 0x18）；
 * - 产品 2：只有开锁/关锁 + 上面两项设置（无上电/下电/尾箱）；
 * - 两代都可查询：主机状态 0x14/01、主机设置项 0x1F/01；
 * - 表中没有的能力（寻车 0x29、震动灵敏度 0x31 等）**不出现在页面/设置里**；
 * - 保守策略：版本 >= 3 的旧设备规格未知，保留旧页面实现（[QtLegacyPage]），不动行为。
 *
 * UI 按用户给的参考图：中央金属质感大圆钮（ENGINE START，上/下电），左右锁图标，
 * 右下尾箱；产品 2 只保留左右锁图标。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

/** 参考图的霓虹青。 */
private val NeonCyan = Color(0xFF22D3EE)
private val PanelTop = Color(0xFF3A3B3F)
private val PanelBottom = Color(0xFF141518)
private val MetalLight = Color(0xFFE6E7EB)
private val MetalDark = Color(0xFF7E8086)

@Composable
internal fun QtBikeLockPage(args: BikeLockBrandPageArgs) {
    val product = args.vehicleVersion ?: 1
    if (product >= 3) {
        // 保守策略：版本 >=3 的旧 QT 设备规格未知，保留旧实现。
        QtLegacyPage(args)
        return
    }
    val productOne = product == 1
    val versionLabel = "QT" + (args.hostsUpVersion ?: 0) + product

    // 感应距离：1=近 2=中 3=远；离开自动锁车：0=关 1=开。
    var distanceLevel by rememberSaveable { mutableIntStateOf(1) }
    var leaveToLock by rememberSaveable { mutableIntStateOf(0) }

    BikeLockPageFrame(
        args = args,
        pageTitle = "$versionLabel 专属车控",
        settingsContent = {
            BikeLockSliderSection(
                args = args,
                title = "蓝牙感应距离",
                options = listOf("近", "中", "远"),
                selected = distanceLevel - 1,
                onSelect = { index ->
                    val level = index + 1
                    distanceLevel = level
                    // 表中 0x32 的控制字是 1/2/3，不能直接传 UI 索引。
                    args.onSendSetting("reaction", 0x32, level)
                },
            )
            BikeLockChoiceSection(
                args = args,
                title = "离开自动锁车",
                options = listOf("关", "开"),
                selected = leaveToLock,
                onSelect = { value ->
                    leaveToLock = value
                    args.onSendSetting("leaveToLock", 0x36, value)
                },
            )
        },
    ) {
        Column(
            modifier = Modifier.padding(top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QtDashboard(
                args = args,
                versionLabel = versionLabel,
                showPower = productOne,
                showTrunk = productOne,
            )
            QtStatusLine(args)
        }
    }
}

/** 中央控制面板：金属大圆钮 + 霓虹锁/尾箱图标（按用户参考图）。 */
@Composable
private fun QtDashboard(
    args: BikeLockBrandPageArgs,
    versionLabel: String,
    showPower: Boolean,
    showTrunk: Boolean,
) {
    val poweredOn = args.poweredOn == true
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.74f)
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.verticalGradient(listOf(PanelTop, PanelBottom)))
            .border(1.dp, NeonCyan.copy(alpha = 0.30f), RoundedCornerShape(30.dp))
            .padding(18.dp),
    ) {
        // 左右霓虹边条（参考图两侧的蓝色光带）
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(3.dp)
                .fillMaxHeight(0.62f)
                .clip(RoundedCornerShape(2.dp))
                .background(NeonCyan.copy(alpha = 0.55f)),
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(3.dp)
                .fillMaxHeight(0.62f)
                .clip(RoundedCornerShape(2.dp))
                .background(NeonCyan.copy(alpha = 0.55f)),
        )

        // 左：关锁　右：开锁
        QtNeonIconButton(
            modifier = Modifier.align(Alignment.TopStart).size(46.dp),
            onClick = { args.onSendCommand(0x21, 0) },
        ) {
            Icon(Icons.Default.Lock, contentDescription = "关锁", tint = NeonCyan, modifier = Modifier.size(24.dp))
        }
        QtNeonIconButton(
            modifier = Modifier.align(Alignment.TopEnd).size(46.dp),
            onClick = { args.onSendCommand(0x21, 1) },
        ) {
            Icon(Icons.Default.LockOpen, contentDescription = "开锁", tint = NeonCyan, modifier = Modifier.size(24.dp))
        }

        if (showPower) {
            QtEngineStartButton(
                poweredOn = poweredOn,
                modifier = Modifier.align(Alignment.Center),
                onClick = {
                    if (poweredOn) args.onSendCommand(0x23, 1) else args.onSendCommand(0x24, 1)
                },
            )
        } else {
            // 产品 2 没有上/下电：中央只放版本标（不出现无效按钮）。
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(PanelTop, PanelBottom)))
                    .border(1.5.dp, NeonCyan.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = versionLabel,
                    color = NeonCyan.copy(alpha = 0.75f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        if (showTrunk) {
            QtNeonIconButton(
                modifier = Modifier.align(Alignment.BottomEnd).size(46.dp),
                onClick = { args.onSendCommand(0x22, 1) },
            ) {
                VehicleControlSvgIcon(
                    icon = VehicleControlSvg.RearTrunk,
                    active = args.tailgateOpen == true,
                    tint = "#22D3EE",
                    modifier = Modifier.size(30.dp),
                )
            }
        }
    }
}

/** 中央金属质感大圆钮（ENGINE START），点击执行上电/下电。 */
@Composable
private fun QtEngineStartButton(
    poweredOn: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .size(118.dp)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(MetalLight, MetalDark)))
            .border(2.5.dp, NeonCyan.copy(alpha = 0.85f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "ENGINE",
                color = Color(0xFF1B1C1E),
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.5.sp,
            )
            Text(
                text = "START",
                color = Color(0xFF1B1C1E),
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.5.sp,
            )
            Text(
                text = when (poweredOn) {
                    true -> "已上电"
                    false -> "已下电"
                },
                color = if (poweredOn) Color(0xFF0F7A3D) else Color(0xFF8A1F1F),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** 霓虹圆形图标按钮（半透明黑底 + 青色描边）。 */
@Composable
private fun QtNeonIconButton(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.35f))
            .border(1.dp, NeonCyan.copy(alpha = 0.55f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** 面板下方的状态行：上/下电状态 + 刷新（0x14/0x1F 查询）。 */
@Composable
private fun QtStatusLine(args: BikeLockBrandPageArgs) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = when (args.poweredOn) {
                true -> "当前已上电"
                false -> "当前已下电"
                null -> if (args.vehicleStateRefreshing) "正在查询状态" else "状态未知"
            },
            color = when (args.poweredOn) {
                true -> Color(0xFF16A34A)
                false -> Color(0xFFDC2626)
                null -> HtmlReplicaColors.Primary
            },
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = {
                // 表中“查询整体”：主机状态 0x14/01、主机设置项 0x1F/01。
                args.onSendCommand(0x14, 1)
                args.onSendCommand(0x1F, 1)
            },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, tint = HtmlReplicaColors.Primary, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("刷新", fontSize = 12.sp, color = HtmlReplicaColors.Primary)
        }
    }
}

/**
 * 旧版（version >= 3）QT 页面：规格未知，保留原实现，行为不变。
 * 表中没有寻车/震动灵敏度；等确认旧设备是否还存在后再决定是否删除。
 */
@Composable
private fun QtLegacyPage(args: BikeLockBrandPageArgs) {
    var leaveToLock by rememberSaveable { mutableIntStateOf(0) }
    var reaction by rememberSaveable { mutableIntStateOf(0) }
    var shakeLv by rememberSaveable { mutableIntStateOf(0) }
    BikeLockPageFrame(
        args = args,
        pageTitle = "QT 专属车控 · 版本 ${args.vehicleVersion ?: 1}",
        settingsContent = {
            BikeLockChoiceSection(args, "自动解锁", listOf("关", "开"), leaveToLock) {
                leaveToLock = it
                args.onSendSetting("leaveToLock", 0x36, it)
            }
            BikeLockSliderSection(args, "蓝牙感应距离", listOf("近", "中", "远"), reaction) {
                reaction = it
                args.onSendSetting("reaction", 0x32, it)
            }
            BikeLockSliderSection(args, "震动灵敏度", listOf("关", "低", "高"), shakeLv) {
                shakeLv = it
                args.onSendSetting("shakeLv", 0x31, it)
            }
        },
    ) {
        BikeLockDoorStateButton(args)
        BikeLockPowerStateButton(args)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BikeLockActionButton(args, "寻车", 0x29, 1, Icons.Default.Search, Modifier.weight(1f))
            BikeLockActionButton(args, "尾箱锁", 0x22, 1, Icons.Default.Lock, Modifier.weight(1f))
        }
    }
}
