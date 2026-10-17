/**
 * KY 厂商车锁页（独立）。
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
internal fun KyBikeLockPage(args: BikeLockBrandPageArgs) {
    val versionTwo = (args.vehicleVersion ?: 1) >= 2
    var reaction by rememberSaveable { mutableIntStateOf(0) }
    BikeLockPageFrame(
        args = args,
        pageTitle = "KY 专属车控 · 版本 ${args.vehicleVersion ?: 1}",
        settingsContent = {
            BikeLockSliderSection(args, "蓝牙感应距离", listOf("近", "中", "远"), reaction) {
                reaction = it
                args.onSendSetting("reaction", 0x32, it)
            }
        }
    ) {
        if (versionTwo) {
            BikeLockDoorStateButton(
                args = args,
                unlock = BikeLockCommandSpec(0x28, 2),
                lock = BikeLockCommandSpec(0x28, 1)
            )
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BikeLockActionButton(args, "左门开锁", 0x28, 1, Icons.Default.Lock, Modifier.weight(1f), prominent = true)
                BikeLockActionButton(args, "右门开锁", 0x28, 2, Icons.Default.Lock, Modifier.weight(1f), prominent = true)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BikeLockActionButton(args, "断电", 0x23, 1, Icons.Default.PowerSettingsNew, Modifier.weight(1f))
            BikeLockActionButton(args, "货箱门开锁", 0x22, 1, Icons.Default.Lock, Modifier.weight(1f))
        }
    }
}
