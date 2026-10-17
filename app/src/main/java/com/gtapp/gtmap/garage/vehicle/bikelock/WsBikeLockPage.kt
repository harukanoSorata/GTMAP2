/**
 * WS 厂商车锁页（独立）。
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun WsBikeLockPage(args: BikeLockBrandPageArgs) {
    var leaveToLock by rememberSaveable { mutableIntStateOf(0) }
    var reaction by rememberSaveable { mutableIntStateOf(0) }
    BikeLockPageFrame(
        args = args,
        pageTitle = "WS 专属车控",
        settingsContent = {
            BikeLockChoiceSection(args, "离开自动锁车", listOf("关", "开"), leaveToLock) {
                leaveToLock = it
                args.onSendSetting("leaveToLock", 0x36, it)
            }
            BikeLockSliderSection(args, "蓝牙感应距离", listOf("超近", "近", "中", "远", "超远"), reaction) {
                reaction = it
                args.onSendSetting("reaction", 0x32, it)
            }
        }
    ) {
        BikeLockDoorStateButton(args)
        BikeLockPowerStateButton(
            args = args,
            powerOn = BikeLockCommandSpec(0x23, 1),
            powerOff = BikeLockCommandSpec(0x23, 0)
        )
        BikeLockActionButton(args, "开尾箱锁", 0x22, 1, Icons.Default.Lock, Modifier.fillMaxWidth())
    }
}
