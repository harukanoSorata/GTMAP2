/**
 * QT 厂商车锁页（独立）。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun QtBikeLockPage(args: BikeLockBrandPageArgs) {
    val versionThree = (args.vehicleVersion ?: 1) >= 3
    var leaveToLock by rememberSaveable { mutableIntStateOf(0) }
    var reaction by rememberSaveable { mutableIntStateOf(0) }
    var shakeLv by rememberSaveable { mutableIntStateOf(0) }
    BikeLockPageFrame(
        args = args,
        pageTitle = "QT 专属车控 · 版本 ${args.vehicleVersion ?: 1}",
        settingsContent = {
            BikeLockChoiceSection(args, if (versionThree) "自动解锁" else "离开自动锁车", listOf("关", "开"), leaveToLock) {
                leaveToLock = it
                args.onSendSetting("leaveToLock", 0x36, it)
            }
            if (versionThree) {
                BikeLockSliderSection(args, "蓝牙感应距离", listOf("近", "中", "远"), reaction) {
                    reaction = it
                    args.onSendSetting("reaction", 0x32, it)
                }
                BikeLockSliderSection(args, "震动灵敏度", listOf("关", "低", "高"), shakeLv) {
                    shakeLv = it
                    args.onSendSetting("shakeLv", 0x31, it)
                }
            }
        }
    ) {
        BikeLockDoorStateButton(args)
        BikeLockPowerStateButton(args)
        if (versionThree) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BikeLockActionButton(args, "寻车", 0x29, 1, Icons.Default.Search, Modifier.weight(1f))
                BikeLockActionButton(args, "尾箱锁", 0x22, 1, Icons.Default.Lock, Modifier.weight(1f))
            }
        } else {
            BikeLockActionButton(args, "开尾箱锁", 0x22, 1, Icons.Default.Lock, Modifier.fillMaxWidth())
        }
    }
}
