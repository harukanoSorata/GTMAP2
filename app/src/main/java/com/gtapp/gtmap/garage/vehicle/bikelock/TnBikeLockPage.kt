/**
 * TN 厂商车锁页（独立）。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun TnBikeLockPage(args: BikeLockBrandPageArgs) {
    val version = args.vehicleVersion ?: 1
    val host = args.hostsUpVersion ?: 0
    val reducedControls = version >= 3
    val hasLeavePowerOut = reducedControls || host >= 1
    val hasBondActions = (version == 2 && host == 1) || (version == 3 && host == 1) || host >= 3
    val shakeOptions = if (version >= 2 || host >= 1) listOf("关", "低", "中", "高") else listOf("关", "低", "高")
    var leaveToLock by rememberSaveable { mutableIntStateOf(0) }
    var leavePowerOut by rememberSaveable { mutableIntStateOf(0) }
    var reaction by rememberSaveable { mutableIntStateOf(0) }
    var shakeLv by rememberSaveable { mutableIntStateOf(0) }
    var shakeToScan by rememberSaveable { mutableIntStateOf(0) }

    BikeLockPageFrame(
        args = args,
        pageTitle = "TN 专属车控 · 版本 $version.$host",
        settingsContent = {
            if (!reducedControls) {
                BikeLockChoiceSection(args, "自动设防时锁车", listOf("关", "开"), leaveToLock) {
                    leaveToLock = it
                    args.onSendSetting("leaveToLock", 0x36, it)
                }
            }
            if (hasLeavePowerOut) {
                BikeLockChoiceSection(args, "离开断电", listOf("关", "开"), leavePowerOut) {
                    leavePowerOut = it
                    args.onSendSetting("leavePowerOut", 0x37, it)
                }
            }
            BikeLockSliderSection(args, "蓝牙感应距离", listOf("超近", "近", "中", "远", "超远"), reaction) {
                reaction = it
                args.onSendSetting("reaction", 0x32, it)
            }
            BikeLockSliderSection(args, "震动灵敏度", shakeOptions, shakeLv) {
                shakeLv = it
                args.onSendSetting("shakeLv", 0x31, it)
            }
            BikeLockChoiceSection(args, "震动触发上电", listOf("关", "开"), shakeToScan) {
                shakeToScan = it
                args.onSendSetting("shakeToScan", 0x38, it)
            }
            if (hasBondActions) {
                BikeLockReconfigurationRow(args, "绑定遥控器", 0x34, 1, Icons.Default.Key)
                BikeLockReconfigurationRow(args, "绑定 NFC", 0x35, 1, Icons.Default.CreditCard)
            }
        }
    ) {
        if (reducedControls) {
            BikeLockPowerStateButton(args)
        } else {
            BikeLockDoorStateButton(args)
            BikeLockPowerStateButton(args)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BikeLockActionButton(args, "开坐垫锁", 0x26, 1, Icons.Default.Lock, Modifier.weight(1f))
            if (reducedControls) {
                BikeLockActionButton(args, "洗车模式", 0x27, 1, Icons.Default.DirectionsCar, Modifier.weight(1f))
            } else {
                BikeLockActionButton(args, "开油箱锁", 0x25, 1, Icons.Default.Lock, Modifier.weight(1f))
            }
        }
        if (!reducedControls) {
            BikeLockActionButton(args, "洗车模式", 0x27, 1, Icons.Default.DirectionsCar, Modifier.fillMaxWidth())
        }

    }
}
