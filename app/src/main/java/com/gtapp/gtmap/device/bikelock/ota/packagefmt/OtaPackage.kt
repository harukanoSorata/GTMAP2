/**
 * OTA 固件包模型与包内一致性校验。
 *
 * 边界：BLE 模组 OTA 设备域；只描述"包长什么样、是否自洽"，不做 IO（IO 在 OtaPackageParser）。
 *
 * 包格式来自设备端 `ns_dfu_ble.h` 的 `Dfu_setting_t` 与 `config.txt`：
 * - `config.txt`：9 行 `KEY : 0xVALUE`（APP1/APP2/ImageUpdate 各 start/version/size）
 * - `dfu_setting.dat`：116B = crc(4,小端) + 3×bank(16B,小端) + signature(64)
 * - `APP1.bin` / `APP2.bin` / `ImageUpdate.bin`：真实镜像
 */
package com.gtapp.gtmap.device.bikelock.ota.packagefmt

import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaCrc32
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** `config.txt` 解析结果。 */
data class OtaConfig(
    val app1Start: Long,
    val app1Version: Int,
    val app1Size: Int,
    val app2Start: Long,
    val app2Version: Int,
    val app2Size: Int,
    val imageUpdateStart: Long,
    val imageUpdateVersion: Int,
    val imageUpdateSize: Int,
)

/** `dfu_setting.dat` 里的单个镜像条目（小端）。 */
data class OtaBankMeta(
    val startAddress: Long,
    val size: Int,
    val crc32: Long,
    val version: Int,
)

/** `dfu_setting.dat`（116B）解析结果；签名只保留原始字节，App 侧不验签（设备端验）。 */
class OtaDfuSetting(
    val crc32: Long,
    val app1: OtaBankMeta,
    val app2: OtaBankMeta,
    val imageUpdate: OtaBankMeta,
    val signature: ByteArray,
) {
    companion object {
        const val SIZE = 116
        private const val SIGNATURE_SIZE = 64
        private const val BANK_COUNT = 3
        private const val HEADER_SIZE = 4
        private const val BANK_SIZE = 16

        /**
         * 解析并校验 116 字节的 `dfu_setting.dat`。
         *
         * 校验项：长度、头部 CRC（= 其后 112 字节的 CRC-32/MPEG-2）。
         * 返回 null 表示结构非法。
         */
        fun parse(bytes: ByteArray): OtaDfuSetting? {
            if (bytes.size != SIZE) return null
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val headerCrc = buffer.getInt(0).toLong() and 0xFFFFFFFFL
            val actualCrc = OtaCrc32.of(bytes, HEADER_SIZE, SIZE - HEADER_SIZE)
            if (headerCrc != actualCrc) return null

            val banks = ArrayList<OtaBankMeta>(BANK_COUNT)
            var offset = HEADER_SIZE
            repeat(BANK_COUNT) {
                val startAddress = buffer.getInt(offset).toLong() and 0xFFFFFFFFL
                val size = buffer.getInt(offset + 4)
                val crc32 = buffer.getInt(offset + 8).toLong() and 0xFFFFFFFFL
                val version = buffer.getInt(offset + 12)
                banks += OtaBankMeta(startAddress, size, crc32, version)
                offset += BANK_SIZE
            }
            val signature = bytes.copyOfRange(offset, offset + SIGNATURE_SIZE)
            return OtaDfuSetting(
                crc32 = headerCrc,
                app1 = banks[0],
                app2 = banks[1],
                imageUpdate = banks[2],
                signature = signature,
            )
        }
    }
}

/** 通过一致性校验的固件包。 */
class OtaPackage(
    val displayName: String,
    val sha256: String,
    val config: OtaConfig,
    val dfuSettingBytes: ByteArray,
    val dfuSetting: OtaDfuSetting,
    val app1: ByteArray,
    val app2: ByteArray,
    val imageUpdate: ByteArray,
) {
    fun bytesForSelection(selection: Int): ByteArray? = when (selection) {
        1 -> app1
        2 -> app2
        3 -> imageUpdate
        else -> null
    }

    fun versionForSelection(selection: Int): Int? = when (selection) {
        1 -> config.app1Version
        2 -> config.app2Version
        3 -> config.imageUpdateVersion
        else -> null
    }

    fun sizeForSelection(selection: Int): Int? = when (selection) {
        1 -> config.app1Size
        2 -> config.app2Size
        3 -> config.imageUpdateSize
        else -> null
    }

    /**
     * 包内自洽性校验：
     * 1. `config.txt` 的三个 size 必须与三个 bin 实际长度一致；
     * 2. `dfu_setting.dat` 三个 bank 的 start/size/version 必须与 `config.txt` 一致；
     * 3. `dfu_setting.dat` 三个 bank 的 crc 必须等于对应 bin 的实测 CRC（CRC-32/MPEG-2）。
     */
    fun validate(): OtaPackageValidation {
        val sizeChecks = listOf(
            Triple("APP1", config.app1Size, app1.size),
            Triple("APP2", config.app2Size, app2.size),
            Triple("IMAGE_UPDATE", config.imageUpdateSize, imageUpdate.size),
        )
        sizeChecks.forEach { (name, declared, actual) ->
            if (declared != actual) {
                return OtaPackageValidation.Failure(
                    OtaPackageError.SIZE_MISMATCH,
                    "$name 声明 $declared 字节，实际 $actual 字节",
                )
            }
        }

        val metaChecks = listOf(
            Triple("APP1", dfuSetting.app1, config.app1Start to config.app1Version),
            Triple("APP2", dfuSetting.app2, config.app2Start to config.app2Version),
            Triple("IMAGE_UPDATE", dfuSetting.imageUpdate, config.imageUpdateStart to config.imageUpdateVersion),
        )
        metaChecks.forEach { (name, meta, expected) ->
            if (meta.startAddress != expected.first) {
                return OtaPackageValidation.Failure(
                    OtaPackageError.META_MISMATCH,
                    "$name 起始地址不一致: dfu_setting=0x%08X, config=0x%08X"
                        .format(meta.startAddress, expected.first),
                )
            }
            if (meta.version != expected.second) {
                return OtaPackageValidation.Failure(
                    OtaPackageError.META_MISMATCH,
                    "$name 版本不一致: dfu_setting=${meta.version}, config=${expected.second}",
                )
            }
        }

        val crcChecks = listOf(
            Triple("APP1", dfuSetting.app1, app1),
            Triple("APP2", dfuSetting.app2, app2),
            Triple("IMAGE_UPDATE", dfuSetting.imageUpdate, imageUpdate),
        )
        crcChecks.forEach { (name, meta, bytes) ->
            val actual = OtaCrc32.of(bytes)
            if (meta.crc32 != actual) {
                return OtaPackageValidation.Failure(
                    OtaPackageError.CRC_MISMATCH,
                    "$name CRC 不一致: dfu_setting=0x%08X, 实测=0x%08X".format(meta.crc32, actual),
                )
            }
        }
        return OtaPackageValidation.Ok
    }
}

sealed interface OtaPackageValidation {
    data object Ok : OtaPackageValidation
    data class Failure(val error: OtaPackageError, val detail: String) : OtaPackageValidation
}

enum class OtaPackageError {
    EMPTY_INPUT,
    TOO_LARGE,
    NOT_ZIP,
    MISSING_FILE,
    DUPLICATE_FILE,
    INVALID_CONFIG,
    INVALID_DFU_SETTING,
    SIZE_MISMATCH,
    META_MISMATCH,
    CRC_MISMATCH,
}

sealed interface OtaParseResult {
    data class Success(val pkg: OtaPackage) : OtaParseResult
    data class Failure(val error: OtaPackageError, val detail: String) : OtaParseResult
}
