/**
 * OTA 进度快照。
 *
 * 边界：BLE 模组 OTA 设备域；由 [OtaSession] 产生，UI 只读。
 */
package com.gtapp.gtmap.device.bikelock.ota.engine

/**
 * @param step 当前阶段
 * @param percent 0..100，按"已 ack 的块"推进（不是旧工具那种硬编码 +3%）
 * @param sentBytes 已发送的镜像字节数
 * @param totalBytes 目标镜像总字节数（由设备 0x03 的 selection 决定用 APP1 还是 APP2）
 * @param blockIndex 已完成的块序号（从 0 开始，当前块完成后递增）
 * @param blockCount 总块数
 */
data class OtaProgress(
    val step: OtaStep,
    val percent: Int,
    val sentBytes: Int,
    val totalBytes: Int,
    val blockIndex: Int,
    val blockCount: Int,
)
