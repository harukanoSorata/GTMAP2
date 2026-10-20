/**
 * NS-IUS DFU（国民技术 N32WB03x）协议常量、CC 帧编码与通知解析。
 *
 * 边界：BLE 模组 OTA 设备域；不依赖 Android，可在 JVM 单测中逐字节断言。
 *
 * 字节序：**CC 帧多字节字段全部大端**（设备端 `input[1] << 24 | ...` 解析）。
 * 注意 `dfu_setting.dat` / bootsetting 是设备 C 结构体，**小端**，不要与本文件的编码混用。
 *
 * 帧来源（设备端参考实现）：
 * `...\Nationstech\ble_library\ns_library\dfu\ns_dfu_ble.c` 的 `ns_dfu_ble_handler_cc()`。
 */
package com.gtapp.gtmap.device.bikelock.ota.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

object OtaProtocol {

    /** 旧工具按 uuid 前 8 位匹配；这里同时给出完整 UUID 与前缀判断，便于兼容不同 Android 栈的字符串格式。 */
    const val DFU_SERVICE_PREFIX = "11110001"
    const val DFU_SERVICE_UUID = "11110001-1111-1111-1111-111111111111"
    const val RC_CHARACTERISTIC_UUID = "11110002-1111-1111-1111-111111111111"
    const val CC_CHARACTERISTIC_UUID = "11110003-1111-1111-1111-111111111111"

    /** ATT MTU：必须 131，才能让 ATT 载荷 = 131 - 3 = 128 字节。 */
    const val GATT_MTU = 131
    const val MIN_MTU = 131
    const val PAYLOAD_SIZE = GATT_MTU - 3
    const val BLOCK_SIZE = 2048
    const val DFU_SETTING_SIZE = 116

    const val CMD_SET_GAP = 0x01
    const val CMD_SET_MTU = 0x02
    const val CMD_SYNC_INFO = 0x03
    const val CMD_SIGNATURE_SIZE = 0x04
    const val CMD_BLOCK_HEADER = 0x05
    const val CMD_VALIDATE = 0x06
    const val CMD_ACTIVATE = 0x07

    /** v1 不支持，仅保留枚举位（设备端 `OTA_CMD_JUMP_IMAGE_UPDATE`）。 */
    const val CMD_JUMP_IMAGE_UPDATE = 0x08

    /** 旧工具默认值（G3 已把 maxInterval 改为 0x0009 = 11.25ms）。 */
    const val GAP_MIN_INTERVAL = 0x0006
    const val GAP_MAX_INTERVAL = 0x0009
    const val GAP_SLAVE_LATENCY = 0x0003
    const val GAP_SUPERVISION_TIMEOUT = 0x03E8

    fun isDfuServiceUuid(uuid: String): Boolean =
        uuid.replace("-", "").startsWith(DFU_SERVICE_PREFIX, ignoreCase = true)

    fun isCcCharacteristicUuid(uuid: String): Boolean =
        uuid.replace("-", "").startsWith("11110003", ignoreCase = true)

    fun isRcCharacteristicUuid(uuid: String): Boolean =
        uuid.replace("-", "").startsWith("11110002", ignoreCase = true)

    fun dfuServiceUuid(): java.util.UUID = java.util.UUID.fromString(DFU_SERVICE_UUID)

    /** `01` + intvMin(2) + intvMax(2) + latency(2) + timeout(2)，共 9 字节。 */
    fun gapFrame(
        minInterval: Int = GAP_MIN_INTERVAL,
        maxInterval: Int = GAP_MAX_INTERVAL,
        slaveLatency: Int = GAP_SLAVE_LATENCY,
        supervisionTimeout: Int = GAP_SUPERVISION_TIMEOUT,
    ): ByteArray = ByteBuffer.allocate(9)
        .order(ByteOrder.BIG_ENDIAN)
        .put(CMD_SET_GAP.toByte())
        .putShort(minInterval.toShort())
        .putShort(maxInterval.toShort())
        .putShort(slaveLatency.toShort())
        .putShort(supervisionTimeout.toShort())
        .array()

    /** `02` + mtu(2)，共 3 字节。 */
    fun mtuFrame(mtu: Int = GATT_MTU): ByteArray = ByteBuffer.allocate(3)
        .order(ByteOrder.BIG_ENDIAN)
        .put(CMD_SET_MTU.toByte())
        .putShort(mtu.toShort())
        .array()

    /**
     * `03` + app1Size(4) + app2Size(4) + imageUpdateSize(4) + imageUpdateVersion(4)，共 17 字节。
     *
     * 旧工具这里写错了（后三个字段重复写在 offset 4），实际下发的是
     * `03 A1 Viu 00000000 00000000`；它靠设备端 `new_app2_size == 0` 分支与 `Viu != 0`
     * 两个巧合才走对路径。新实现必须发正确帧（见分析文档 §7.5）。
     */
    fun syncInfoFrame(
        app1Size: Int,
        app2Size: Int,
        imageUpdateSize: Int,
        imageUpdateVersion: Int,
    ): ByteArray = ByteBuffer.allocate(17)
        .order(ByteOrder.BIG_ENDIAN)
        .put(CMD_SYNC_INFO.toByte())
        .putInt(app1Size)
        .putInt(app2Size)
        .putInt(imageUpdateSize)
        .putInt(imageUpdateVersion)
        .array()

    /** `04` + size(4)，共 5 字节；size 固定为 `dfu_setting.dat` 的 116。 */
    fun signatureSizeFrame(size: Int = DFU_SETTING_SIZE): ByteArray = ByteBuffer.allocate(5)
        .order(ByteOrder.BIG_ENDIAN)
        .put(CMD_SIGNATURE_SIZE.toByte())
        .putInt(size)
        .array()

    /** `05` + offset(4) + length(4) + crc32(4)，共 13 字节；crc32 为**整块** CRC。 */
    fun blockHeaderFrame(offset: Int, length: Int, crc32: Long): ByteArray {
        require(offset >= 0) { "offset 不能为负: $offset" }
        require(length in 1..BLOCK_SIZE) { "块长度非法: $length" }
        return ByteBuffer.allocate(13)
            .order(ByteOrder.BIG_ENDIAN)
            .put(CMD_BLOCK_HEADER.toByte())
            .putInt(offset)
            .putInt(length)
            .putInt(crc32.toInt())
            .array()
    }

    /** `06`，共 1 字节。 */
    fun validateFrame(): ByteArray = byteArrayOf(CMD_VALIDATE.toByte())

    /** `07`，共 1 字节；设备回 `07 00` 后约 1000ms 复位。 */
    fun activateFrame(): ByteArray = byteArrayOf(CMD_ACTIVATE.toByte())

    /** `08`，v1 不使用。 */
    fun jumpImageUpdateFrame(): ByteArray = byteArrayOf(CMD_JUMP_IMAGE_UPDATE.toByte())

    /**
     * 解析 CC 通知。
     *
     * - `0x03`：要求 ≥14 字节，`selection = bytes[13]`；status 由 selection 是否合法折算（1..4 → 0）。
     * - 其它：要求 ≥2 字节，`status = bytes[1]`。
     * - 其它情况返回 null（旧工具会静默判失败，新实现交给上层报协议错误）。
     */
    fun parseNotification(bytes: ByteArray): OtaNotification? {
        if (bytes.size < 2) return null
        val command = bytes[0].toInt() and 0xFF
        if (command == CMD_SYNC_INFO) {
            if (bytes.size < 14) return null
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            val app1Version = buffer.getInt(1)
            val app2Version = buffer.getInt(5)
            val imageUpdateVersion = buffer.getInt(9)
            val selection = bytes[13].toInt() and 0xFF
            val status = if (selection in 1..4) 0 else 1
            return OtaNotification(
                command = command,
                status = status,
                selection = selection,
                app1Version = app1Version,
                app2Version = app2Version,
                imageUpdateVersion = imageUpdateVersion,
            )
        }
        return OtaNotification(command = command, status = bytes[1].toInt() and 0xFF)
    }
}
