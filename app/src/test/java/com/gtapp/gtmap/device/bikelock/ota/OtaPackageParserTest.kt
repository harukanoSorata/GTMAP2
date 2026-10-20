package com.gtapp.gtmap.device.bikelock.ota

import com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaPackageError
import com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaPackageParser
import com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaParseResult
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaCrc32
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 固件包解析与包内一致性校验测试。
 *
 * 用内存里构造的"合成包"覆盖正常与异常路径（不把厂商固件二进制提交进仓库）；
 * 若设置了环境变量 `GT_OTA_TEST_PACKAGE` 指向真实包，则额外跑一次真实包解析。
 */
class OtaPackageParserTest {

    private val parser = OtaPackageParser()

    @Test
    fun parsesSyntheticPackage() {
        val builder = PackageBuilder()
        val result = parser.parse(builder.zip(), "synthetic.zip")
        val pkg = (result as OtaParseResult.Success).pkg

        assertEquals("synthetic.zip", pkg.displayName)
        assertEquals(64, pkg.sha256.length)
        assertEquals(builder.app1.size, pkg.config.app1Size)
        assertEquals(builder.app2.size, pkg.config.app2Size)
        assertEquals(builder.imageUpdate.size, pkg.config.imageUpdateSize)
        assertEquals(2, pkg.config.app1Version)
        assertEquals(2, pkg.config.app2Version)
        assertEquals(1, pkg.config.imageUpdateVersion)
        assertEquals(116, pkg.dfuSettingBytes.size)
        assertEquals(64, pkg.dfuSetting.signature.size)
        assertTrue(pkg.validate() is com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaPackageValidation.Ok)

        assertArrayEquals(builder.app1, pkg.bytesForSelection(1))
        assertArrayEquals(builder.app2, pkg.bytesForSelection(2))
        assertArrayEquals(builder.imageUpdate, pkg.bytesForSelection(3))
        assertEquals(null, pkg.bytesForSelection(4))
        assertEquals(2, pkg.versionForSelection(1))
        assertEquals(1, pkg.versionForSelection(3))
        assertEquals(builder.app1.size, pkg.sizeForSelection(1))
    }

    @Test
    fun acceptsConfigKeysInAnyOrderAndExtraWhitespace() {
        val builder = PackageBuilder()
        val config = """
            IMAGE_UPDATE_SIZE : 0x${builder.imageUpdate.size.toString(16)}
            
              APP2_SIZE:0x${builder.app2.size.toString(16)}
            APP1_SIZE : 0x${builder.app1.size.toString(16)}
            APP2_VERSION : 0x2
            APP1_VERSION : 0x2
            IMAGE_UPDATE_VERSION : 0x1
            APP1_START_ADDRESS : 0x01004000
            APP2_START_ADDRESS : 0x01020000
            IMAGE_UPDATE_START_ADDRESS : 0x0103C000
        """.trimIndent()
        val result = parser.parse(builder.zip(config = config), "unordered.zip")
        assertTrue(result is OtaParseResult.Success)
    }

    @Test
    fun acceptsNestedEntryPaths() {
        val builder = PackageBuilder()
        val result = parser.parse(builder.zip(nested = true), "nested.zip")
        assertTrue(result is OtaParseResult.Success)
    }

    @Test
    fun reportsMissingFile() {
        val builder = PackageBuilder()
        val result = parser.parse(builder.zip(omit = setOf("ImageUpdate.bin")), "missing.zip")
        assertEquals(OtaPackageError.MISSING_FILE, (result as OtaParseResult.Failure).error)
    }

    @Test
    fun reportsDuplicateFile() {
        val builder = PackageBuilder()
        val result = parser.parse(builder.zip(duplicate = "APP1.bin"), "duplicate.zip")
        assertEquals(OtaPackageError.DUPLICATE_FILE, (result as OtaParseResult.Failure).error)
    }

    @Test
    fun reportsSizeMismatch() {
        val builder = PackageBuilder()
        val config = builder.configText(app1SizeOverride = builder.app1.size + 1)
        val result = parser.parse(builder.zip(config = config), "size.zip")
        assertEquals(OtaPackageError.SIZE_MISMATCH, (result as OtaParseResult.Failure).error)
    }

    @Test
    fun reportsMetaMismatch() {
        val builder = PackageBuilder()
        val dfu = builder.dfuSetting(app1StartOverride = 0x01005000L)
        val result = parser.parse(builder.zip(dfuSetting = dfu), "meta.zip")
        assertEquals(OtaPackageError.META_MISMATCH, (result as OtaParseResult.Failure).error)
    }

    @Test
    fun reportsCrcMismatch() {
        val builder = PackageBuilder()
        val dfu = builder.dfuSetting(app1CrcOverride = 0xDEADBEEFL)
        val result = parser.parse(builder.zip(dfuSetting = dfu), "crc.zip")
        assertEquals(OtaPackageError.CRC_MISMATCH, (result as OtaParseResult.Failure).error)
    }

    @Test
    fun rejectsCorruptedDfuSetting() {
        val builder = PackageBuilder()
        val dfu = builder.dfuSetting().copyOf()
        dfu[dfu.lastIndex] = (dfu[dfu.lastIndex].toInt() xor 0xFF).toByte()
        val result = parser.parse(builder.zip(dfuSetting = dfu), "dfu-corrupt.zip")
        assertEquals(OtaPackageError.INVALID_DFU_SETTING, (result as OtaParseResult.Failure).error)
    }

    @Test
    fun rejectsNonZipInput() {
        val result = parser.parse(ByteArray(64) { 0x2A }, "not-a-zip.zip")
        assertEquals(OtaPackageError.NOT_ZIP, (result as OtaParseResult.Failure).error)
    }

    @Test
    fun rejectsOversizedInput() {
        val tinyParser = OtaPackageParser(maxPackageBytes = 128)
        val result = tinyParser.parse(PackageBuilder().zip(), "big.zip")
        assertEquals(OtaPackageError.TOO_LARGE, (result as OtaParseResult.Failure).error)
    }

    @Test
    fun parsesRealPackageWhenProvided() {
        val path = System.getenv("GT_OTA_TEST_PACKAGE")
            ?: System.getProperty("ota.packagePath")
        Assume.assumeTrue("未提供 GT_OTA_TEST_PACKAGE，跳过真实包测试", !path.isNullOrBlank())
        val file = File(path)
        Assume.assumeTrue("真实包不存在: $path", file.isFile)

        val result = parser.parse(file)
        val pkg = (result as OtaParseResult.Success).pkg
        assertEquals(47160, pkg.config.app1Size)
        assertEquals(47496, pkg.config.app2Size)
        assertEquals(16300, pkg.config.imageUpdateSize)
        assertEquals(2, pkg.config.app1Version)
        assertEquals(1, pkg.config.imageUpdateVersion)
        assertEquals(0xF49E9838L, OtaCrc32.of(pkg.app1))
        assertEquals(0x53EC7F43L, OtaCrc32.of(pkg.app2))
        assertEquals(0xD6292419L, OtaCrc32.of(pkg.imageUpdate))
        assertEquals(0xD8A133FDL, pkg.dfuSetting.crc32)
        assertTrue(pkg.validate() is com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaPackageValidation.Ok)
    }

    /** 内存里构造一个自洽的固件包。 */
    private class PackageBuilder {
        val app1: ByteArray = ByteArray(300) { ((it * 3 + 11) and 0xFF).toByte() }
        val app2: ByteArray = ByteArray(400) { ((it * 5 + 17) and 0xFF).toByte() }
        val imageUpdate: ByteArray = ByteArray(500) { ((it * 7 + 19) and 0xFF).toByte() }

        fun configText(app1SizeOverride: Int = app1.size): String = """
            APP1_START_ADDRESS : 0x01004000
            APP1_VERSION : 0x00000002
            APP1_SIZE : 0x${app1SizeOverride.toString(16).padStart(8, '0')}
            APP2_START_ADDRESS : 0x01020000
            APP2_VERSION : 0x00000002
            APP2_SIZE : 0x${app2.size.toString(16).padStart(8, '0')}
            IMAGE_UPDATE_START_ADDRESS : 0x0103C000
            IMAGE_UPDATE_VERSION : 0x00000001
            IMAGE_UPDATE_SIZE : 0x${imageUpdate.size.toString(16).padStart(8, '0')}
        """.trimIndent()

        fun dfuSetting(
            app1StartOverride: Long = 0x01004000L,
            app1CrcOverride: Long? = null,
        ): ByteArray {
            val bytes = ByteArray(116)
            var offset = 4
            listOf(
                longArrayOf(app1StartOverride, app1.size.toLong(), app1CrcOverride ?: OtaCrc32.of(app1), 2),
                longArrayOf(0x01020000L, app2.size.toLong(), OtaCrc32.of(app2), 2),
                longArrayOf(0x0103C000L, imageUpdate.size.toLong(), OtaCrc32.of(imageUpdate), 1),
            ).forEach { bank ->
                putIntLe(bytes, offset, bank[0].toInt())
                putIntLe(bytes, offset + 4, bank[1].toInt())
                putIntLe(bytes, offset + 8, bank[2].toInt())
                putIntLe(bytes, offset + 12, bank[3].toInt())
                offset += 16
            }
            // 签名区（offset 52..115）保持全 0；头部 CRC 覆盖后 112 字节。
            putIntLe(bytes, 0, OtaCrc32.of(bytes, 4, 112).toInt())
            return bytes
        }

        fun zip(
            config: String = configText(),
            dfuSetting: ByteArray = dfuSetting(),
            omit: Set<String> = emptySet(),
            duplicate: String? = null,
            nested: Boolean = false,
        ): ByteArray {
            val entries = linkedMapOf(
                "config.txt" to config.toByteArray(Charsets.UTF_8),
                "dfu_setting.dat" to dfuSetting,
                "APP1.bin" to app1,
                "APP2.bin" to app2,
                "ImageUpdate.bin" to imageUpdate,
            )
            omit.forEach { entries.remove(it) }
            val output = ByteArrayOutputStream()
            ZipOutputStream(output).use { zip ->
                entries.forEach { (name, bytes) ->
                    val entryName = if (nested) "ota/$name" else name
                    zip.putNextEntry(ZipEntry(entryName))
                    zip.write(bytes)
                    zip.closeEntry()
                    if (duplicate == name) {
                        zip.putNextEntry(ZipEntry("ota-2/$name"))
                        zip.write(bytes)
                        zip.closeEntry()
                    }
                }
            }
            return output.toByteArray()
        }

        private fun putIntLe(bytes: ByteArray, offset: Int, value: Int) {
            bytes[offset] = (value and 0xFF).toByte()
            bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
        }
    }
}
