/**
 * 固件包（zip）解析器：把用户选择的 zip 解析成 [OtaPackage] 并做包内一致性校验。
 *
 * 边界：BLE 模组 OTA 设备域；只做"字节 → 模型"，不碰 Android `Uri`/`Context`
 * （上层负责把 Uri 读成 InputStream）。
 *
 * 安全约束：
 * - 整个 zip 读入内存前有上限（默认 16MB），单条目/解压总量同样受限，防 zip 炸弹；
 * - 只认 5 个固定文件名（大小写不敏感、允许带目录前缀），其余条目忽略；
 * - 任一必需文件缺失、重复、结构非法都返回明确错误码，不做"尽力解析"。
 */
package com.gtapp.gtmap.device.bikelock.ota.packagefmt

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

class OtaPackageParser(
    /** 允许读取的 zip 上限；量产包约 80~130KB，16MB 足够且能挡住 zip 炸弹。 */
    private val maxPackageBytes: Int = 16 * 1024 * 1024,
) {

    private val requiredFiles = listOf(
        FILE_CONFIG,
        FILE_DFU_SETTING,
        FILE_APP1,
        FILE_APP2,
        FILE_IMAGE_UPDATE,
    )

    fun parse(file: File): OtaParseResult = try {
        file.inputStream().use { parse(it, file.name) }
    } catch (e: IOException) {
        OtaParseResult.Failure(OtaPackageError.EMPTY_INPUT, "读取文件失败: ${e.message}")
    }

    fun parse(bytes: ByteArray, displayName: String): OtaParseResult = parse(
        ByteArrayInputStream(bytes),
        displayName,
    )

    fun parse(input: InputStream, displayName: String): OtaParseResult {
        val raw = try {
            input.readAllCapped(maxPackageBytes.toLong() + 1)
        } catch (e: IOException) {
            return OtaParseResult.Failure(OtaPackageError.EMPTY_INPUT, "读取固件包失败: ${e.message}")
        } ?: return OtaParseResult.Failure(
            OtaPackageError.TOO_LARGE,
            "固件包超过上限 ${maxPackageBytes / 1024 / 1024}MB",
        )
        if (raw.isEmpty()) {
            return OtaParseResult.Failure(OtaPackageError.EMPTY_INPUT, "固件包为空")
        }
        if (raw.size > maxPackageBytes) {
            return OtaParseResult.Failure(
                OtaPackageError.TOO_LARGE,
                "固件包超过上限 ${maxPackageBytes / 1024 / 1024}MB",
            )
        }
        if (!raw.looksLikeZip()) {
            return OtaParseResult.Failure(OtaPackageError.NOT_ZIP, "不是 zip 文件（缺少 PK 头）")
        }

        val files = when (val result = readEntries(raw)) {
            is EntryResult.Failure -> return OtaParseResult.Failure(result.error, result.detail)
            is EntryResult.Success -> result.files
        }
        requiredFiles.firstOrNull { it !in files }?.let { missing ->
            return OtaParseResult.Failure(OtaPackageError.MISSING_FILE, "缺少必需文件: $missing")
        }

        val config = parseConfig(files.getValue(FILE_CONFIG))
            ?: return OtaParseResult.Failure(OtaPackageError.INVALID_CONFIG, "config.txt 解析失败或字段缺失")

        val dfuSettingBytes = files.getValue(FILE_DFU_SETTING)
        if (dfuSettingBytes.size != OtaDfuSetting.SIZE) {
            return OtaParseResult.Failure(
                OtaPackageError.INVALID_DFU_SETTING,
                "dfu_setting.dat 长度应为 ${OtaDfuSetting.SIZE}，实际 ${dfuSettingBytes.size}",
            )
        }
        val dfuSetting = OtaDfuSetting.parse(dfuSettingBytes)
            ?: return OtaParseResult.Failure(
                OtaPackageError.INVALID_DFU_SETTING,
                "dfu_setting.dat 头部 CRC 校验失败（文件被截断或篡改）",
            )

        val pkg = OtaPackage(
            displayName = displayName,
            sha256 = raw.sha256Hex(),
            config = config,
            dfuSettingBytes = dfuSettingBytes,
            dfuSetting = dfuSetting,
            app1 = files.getValue(FILE_APP1),
            app2 = files.getValue(FILE_APP2),
            imageUpdate = files.getValue(FILE_IMAGE_UPDATE),
        )
        return when (val validation = pkg.validate()) {
            is OtaPackageValidation.Ok -> OtaParseResult.Success(pkg)
            is OtaPackageValidation.Failure -> OtaParseResult.Failure(validation.error, validation.detail)
        }
    }

    private fun readEntries(raw: ByteArray): EntryResult {
        val files = HashMap<String, ByteArray>(requiredFiles.size * 2)
        var totalBytes = 0L
        try {
            ZipInputStream(ByteArrayInputStream(raw)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val name = canonicalName(entry.name) ?: continue
                    if (files.containsKey(name)) {
                        return EntryResult.Failure(OtaPackageError.DUPLICATE_FILE, "重复文件: $name")
                    }
                    val bytes = zip.readAllCapped(maxPackageBytes.toLong() - totalBytes) ?: return EntryResult.Failure(
                        OtaPackageError.TOO_LARGE,
                        "解压后总大小超过上限",
                    )
                    totalBytes += bytes.size
                    if (totalBytes > maxPackageBytes) {
                        return EntryResult.Failure(OtaPackageError.TOO_LARGE, "解压后总大小超过上限")
                    }
                    files[name] = bytes
                }
            }
        } catch (e: IOException) {
            return EntryResult.Failure(OtaPackageError.NOT_ZIP, "不是有效的 zip: ${e.message}")
        } catch (e: IllegalArgumentException) {
            return EntryResult.Failure(OtaPackageError.NOT_ZIP, "不是有效的 zip: ${e.message}")
        }
        return EntryResult.Success(files)
    }

    private fun canonicalName(rawName: String): String? = when (rawName.substringAfterLast('/').lowercase()) {
        "config.txt" -> FILE_CONFIG
        "dfu_setting.dat" -> FILE_DFU_SETTING
        "app1.bin" -> FILE_APP1
        "app2.bin" -> FILE_APP2
        "imageupdate.bin" -> FILE_IMAGE_UPDATE
        else -> null
    }

    private fun parseConfig(bytes: ByteArray): OtaConfig? {
        val values = HashMap<String, Long>(16)
        val text = String(bytes, Charsets.UTF_8)
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val separator = line.indexOf(':')
            if (separator <= 0) continue
            val key = line.substring(0, separator).trim().uppercase()
            val valueText = line.substring(separator + 1).trim()
                .removePrefix("0x")
                .removePrefix("0X")
            val value = valueText.toLongOrNull(16) ?: continue
            values[key] = value
        }
        val app1Start = values[KEY_APP1_START] ?: return null
        val app1Version = values[KEY_APP1_VERSION] ?: return null
        val app1Size = values[KEY_APP1_SIZE] ?: return null
        val app2Start = values[KEY_APP2_START] ?: return null
        val app2Version = values[KEY_APP2_VERSION] ?: return null
        val app2Size = values[KEY_APP2_SIZE] ?: return null
        val imageUpdateStart = values[KEY_IMAGE_UPDATE_START] ?: return null
        val imageUpdateVersion = values[KEY_IMAGE_UPDATE_VERSION] ?: return null
        val imageUpdateSize = values[KEY_IMAGE_UPDATE_SIZE] ?: return null
        if (app1Size > Int.MAX_VALUE || app2Size > Int.MAX_VALUE || imageUpdateSize > Int.MAX_VALUE) return null
        return OtaConfig(
            app1Start = app1Start,
            app1Version = app1Version.toInt(),
            app1Size = app1Size.toInt(),
            app2Start = app2Start,
            app2Version = app2Version.toInt(),
            app2Size = app2Size.toInt(),
            imageUpdateStart = imageUpdateStart,
            imageUpdateVersion = imageUpdateVersion.toInt(),
            imageUpdateSize = imageUpdateSize.toInt(),
        )
    }

    private sealed interface EntryResult {
        data class Success(val files: Map<String, ByteArray>) : EntryResult
        data class Failure(val error: OtaPackageError, val detail: String) : EntryResult
    }

    private companion object {
        const val FILE_CONFIG = "config.txt"
        const val FILE_DFU_SETTING = "dfu_setting.dat"
        const val FILE_APP1 = "app1.bin"
        const val FILE_APP2 = "app2.bin"
        const val FILE_IMAGE_UPDATE = "imageupdate.bin"

        const val KEY_APP1_START = "APP1_START_ADDRESS"
        const val KEY_APP1_VERSION = "APP1_VERSION"
        const val KEY_APP1_SIZE = "APP1_SIZE"
        const val KEY_APP2_START = "APP2_START_ADDRESS"
        const val KEY_APP2_VERSION = "APP2_VERSION"
        const val KEY_APP2_SIZE = "APP2_SIZE"
        const val KEY_IMAGE_UPDATE_START = "IMAGE_UPDATE_START_ADDRESS"
        const val KEY_IMAGE_UPDATE_VERSION = "IMAGE_UPDATE_VERSION"
        const val KEY_IMAGE_UPDATE_SIZE = "IMAGE_UPDATE_SIZE"
    }
}

/** 读满或读到 cap 字节为止；超出返回 null（由调用方转成 TOO_LARGE/EMPTY）。 */
private fun InputStream.readAllCapped(cap: Long): ByteArray? {
    if (cap <= 0) return null
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var total = 0L
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        total += read
        if (total > cap) return null
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

private fun ByteArray.sha256Hex(): String =
    MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }

/** 粗略识别 zip：本地文件头 `PK\x03\x04` 或空包结束记录 `PK\x05\x06`。 */
private fun ByteArray.looksLikeZip(): Boolean {
    if (size < 4) return false
    if (this[0] != 'P'.code.toByte() || this[1] != 'K'.code.toByte()) return false
    val third = this[2].toInt() and 0xFF
    val fourth = this[3].toInt() and 0xFF
    return (third == 0x03 && fourth == 0x04) || (third == 0x05 && fourth == 0x06)
}
