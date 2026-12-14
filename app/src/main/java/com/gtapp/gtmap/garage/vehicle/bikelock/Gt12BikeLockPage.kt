/**
 * GT12 页面入口。
 *
 * 当前版本按产品要求直接复用 DW01 的界面与交互作为模板；
 * 后续 GT12 有独立差异时只改本文件。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import androidx.compose.runtime.Composable

@Composable
internal fun Gt12BikeLockPage(args: BikeLockBrandPageArgs) {
    DwBikeLockPageContent(
        args = args.copy(vehicleBrand = "DW"),
        pageTitle = "GT12 专属车控",
    )
}
