/**
 * GT13 页面入口。
 *
 * 当前版本按产品要求直接复用 DW01 的界面与交互作为模板；
 * 后续 GT13 有独立差异时只改本文件。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import androidx.compose.runtime.Composable

@Composable
internal fun Gt13BikeLockPage(args: BikeLockBrandPageArgs) {
    DwBikeLockPageContent(
        args = args.copy(
            vehicleBrand = "DW",
            imageAsset = "vehicle_models/GT13.png",
        ),
        pageTitle = "GT13 专属车控",
        trunkActionAsRefresh = true,
        showLeaveAutoLock = false,
    )
}
