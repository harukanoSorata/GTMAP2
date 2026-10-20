/**
 * CRC-32/MPEG-2（非反射）实现。
 *
 * 边界：BLE 模组 OTA 设备域；仅用于 NS-IUS DFU 的块校验与 dfu_setting.dat 头部校验。
 *
 * 注意：**不能**用 [java.util.zip.CRC32] 替代。后者是反射式 IEEE 变体
 * （refin/refout=true、xorout=0xFFFFFFFF），与设备端 `dfu_crc32()` 的结果不同；
 * 用错会让每个 0x05 数据块都被设备判 CRC 错（回 `05 02`）。
 *
 * 参数（与设备端一致）：
 * - polynomial = 0x04C11DB7
 * - init       = 0xFFFFFFFF
 * - refin/refout = false
 * - xorout     = 0x00000000
 */
package com.gtapp.gtmap.device.bikelock.ota.protocol

object OtaCrc32 {

    private val TABLE: IntArray = IntArray(256) { index ->
        var crc = index shl 24
        repeat(8) {
            crc = if (crc and 0x80000000.toInt() != 0) {
                (crc shl 1) xor POLYNOMIAL
            } else {
                crc shl 1
            }
        }
        crc
    }

    private const val POLYNOMIAL = 0x04C11DB7

    /** 计算 [bytes] 中 `[offset, offset + length)` 区间的 CRC-32/MPEG-2，返回无符号 32 位值。 */
    fun of(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): Long {
        require(offset >= 0 && length >= 0 && offset + length <= bytes.size) {
            "非法区间: offset=$offset length=$length size=${bytes.size}"
        }
        var crc = -1 // 0xFFFFFFFF
        var index = offset
        val end = offset + length
        while (index < end) {
            crc = (crc shl 8) xor TABLE[((crc ushr 24) xor bytes[index].toInt()) and 0xFF]
            index++
        }
        return crc.toLong() and 0xFFFFFFFFL
    }

    /** 便于测试/日志的十六进制表示。 */
    fun ofHex(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): String =
        "%08X".format(of(bytes, offset, length).toInt())
}
