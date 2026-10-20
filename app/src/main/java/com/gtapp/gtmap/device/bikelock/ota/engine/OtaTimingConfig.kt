/**
 * OTA 时序参数。
 *
 * 边界：BLE 模组 OTA 设备域；默认值**逐项照搬旧工具**（见分析文档 §6.1）。
 *
 * 为什么要保留这些"魔法延时"：
 * - 2500ms：订阅 CC 后设备从 NUS 业务态切到 DFU 就绪，没有 ack 可等；
 * - 1000ms：Android `requestMtu` 回调与协议栈真正生效之间可能有偏差；
 * - 500ms：0x04 之后设备要切 RC 接收状态；
 * - 360ms：每块 0x05 之后设备要擦除/准备缓冲；
 * - 1200ms×2：整包校验与 bank 切换的时间窗。
 *
 * 调优原则：先照搬，实机通过后**一次只压一项**并记录（见实施记录）。
 */
package com.gtapp.gtmap.device.bikelock.ota.engine

data class OtaTimingConfig(
    val afterSubscribeMillis: Long = 2_500,
    val afterSetMtuMillis: Long = 1_000,
    val afterSignatureSizeMillis: Long = 500,
    val afterBlockHeaderMillis: Long = 360,
    val afterValidateMillis: Long = 1_200,
    val afterActivateMillis: Long = 1_200,
    val ackTimeoutMillis: Long = 20_000,
) {
    companion object {
        /** 旧工具实测参数（默认值即安全值）。 */
        val legacySafe: OtaTimingConfig = OtaTimingConfig()
    }
}
