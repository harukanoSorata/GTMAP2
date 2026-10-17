/**
 * GT 厂商车锁页（独立）。
 *
 * 边界：厂商车锁页；各厂商保持独立，DW 为基线。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Lock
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
internal fun GtBikeLockPage(args: BikeLockBrandPageArgs) {
    var reaction by rememberSaveable { mutableIntStateOf(0) }
    BikeLockPageFrame(
        args = args,
        pageTitle = "GT 专属车控",
        settingsContent = {
            BikeLockSliderSection(args, "蓝牙感应距离", listOf("近", "中", "远"), reaction) {
                reaction = it
                args.onSendSetting("reaction", 0x32, it)
            }
            BikeLockReconfigurationRow(args, "绑定遥控器", 0x34, 1, Icons.Default.Key)
            BikeLockReconfigurationRow(args, "绑定 NFC", 0x35, 1, Icons.Default.CreditCard)
        }
    ) {
        BikeLockDoorStateButton(args)
        BikeLockActionButton(args, "寻车", 0x29, 1, Icons.Default.Search, Modifier.fillMaxWidth())
    }
}
