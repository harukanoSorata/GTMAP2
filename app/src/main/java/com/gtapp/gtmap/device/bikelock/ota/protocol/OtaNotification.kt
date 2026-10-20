/**
 * NS-IUS DFU 的通知模型。
 *
 * 边界：BLE 模组 OTA 设备域；由 [OtaProtocol.parseNotification] 产出，供 OTA 状态机消费。
 */
package com.gtapp.gtmap.device.bikelock.ota.protocol

/**
 * 一条 CC 特征通知。
 *
 * - 大多数命令是 `[cmd, status]` 两字节：status=0 成功，2=CRC 错，3=签名/回读校验错。
 * - `0x03` 版本同步是特例：14 字节 `[cmd, app1Version(4), app2Version(4), imageUpdateVersion(4), selection(1)]`，
 *   **没有** status 字节；解析时会按 selection 是否合法折算 status。
 *
 * @param command 命令回显（首字节）
 * @param status 0 表示成功；`0x03` 时由 selection 是否合法折算
 * @param selection 仅 `0x03` 有：1=写 APP1，2=写 APP2，3=写 ImageUpdate，4=无需升级
 */
data class OtaNotification(
    val command: Int,
    val status: Int,
    val selection: Int? = null,
    val app1Version: Int? = null,
    val app2Version: Int? = null,
    val imageUpdateVersion: Int? = null,
) {
    val isOk: Boolean get() = status == 0

    /** 设备明确表示"包不比当前新，不需要升级"。这是合法结果，不是错误。 */
    val isNoUpdateNeeded: Boolean get() = selection == OtaNotification.SELECTION_NO_UPDATE

    /** 设备要求先走 ImageUpdate（小固件）路径；v1 不支持，需要明确报错。 */
    val needsImageUpdate: Boolean get() = selection == OtaNotification.SELECTION_IMAGE_UPDATE

    /** 正常升级的目标 bank：1=APP1，2=APP2；其它返回 null。 */
    val targetSelection: Int?
        get() = selection?.takeIf { it == SELECTION_APP1 || it == SELECTION_APP2 }

    companion object {
        const val SELECTION_APP1 = 1
        const val SELECTION_APP2 = 2
        const val SELECTION_IMAGE_UPDATE = 3
        const val SELECTION_NO_UPDATE = 4
    }
}
