/**
 * BN 厂商车锁页（独立）。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

@Composable
internal fun BnBikeLockPage(args: BikeLockBrandPageArgs) {
    val version = args.vehicleVersion ?: 1
    var reaction by rememberSaveable { mutableIntStateOf(0) }
    var shakeToScan by rememberSaveable { mutableIntStateOf(0) }
    var leavePowerOut by rememberSaveable { mutableIntStateOf(0) }
    var lockAlarm by rememberSaveable { mutableIntStateOf(0) }
    var shakeLv by rememberSaveable { mutableIntStateOf(0) }

    BikeLockPageFrame(
        args = args,
        pageTitle = "BN 专属车控 · 版本 $version",
        settingsContent = {
            BikeLockSliderSection(args, "蓝牙感应距离", listOf("近", "中", "远"), reaction) {
                reaction = it
                args.onSendSetting("reaction", 0x32, it)
            }
            if (version >= 3) {
                BikeLockChoiceSection(args, "震动上电", listOf("关", "开"), shakeToScan) {
                    shakeToScan = it
                    args.onSendSetting("shakeToScan", 0x38, it)
                }
                BikeLockChoiceSection(args, "离开断电", listOf("关", "开"), leavePowerOut) {
                    leavePowerOut = it
                    args.onSendSetting("leavePowerOut", 0x37, it)
                }
                BikeLockChoiceSection(args, "自动设防", listOf("关", "开"), lockAlarm) {
                    lockAlarm = it
                    args.onSendSetting("lockAlarm", 0x33, it)
                }
                BikeLockSliderSection(args, "震动灵敏度", listOf("关", "低", "中", "高"), shakeLv) {
                    shakeLv = it
                    args.onSendSetting("shakeLv", 0x31, it)
                }
            }
            BikeLockReconfigurationRow(args, "绑定 NFC 卡", 0x35, 1, Icons.Default.CreditCard)
            BikeLockReconfigurationRow(args, "清除 NFC 卡", 0x35, 0, Icons.Default.CreditCard)
        }
    ) {
        when (version) {
            1 -> BikeLockPowerStateButton(
                args = args,
                powerOn = BikeLockCommandSpec(0x23, 1),
                powerOff = BikeLockCommandSpec(0x23, 0)
            )
            2 -> BikeLockActionButton(args, "启动", 0x23, 1, Icons.Default.PowerSettingsNew, Modifier.fillMaxWidth(), prominent = true)
            else -> BikeLockPowerStateButton(
                args = args,
                powerOn = BikeLockCommandSpec(0x23, 1),
                powerOff = BikeLockCommandSpec(0x23, 0)
            )
        }

    }
}
