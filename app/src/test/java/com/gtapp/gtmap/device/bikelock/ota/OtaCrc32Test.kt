package com.gtapp.gtmap.device.bikelock.ota

import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaCrc32
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * CRC-32/MPEG-2 基准向量。
 *
 * 期望值由独立 Python 实现（同参数：poly 0x04C11DB7 / init 0xFFFFFFFF / 不反射 / xorout 0）
 * 计算，并与旧工具 `utils.js:getCrc32` 及设备端 `dfu_crc32()` 语义一致。
 */
class OtaCrc32Test {

    @Test
    fun standardCheckValue() {
        assertEquals(0x0376E6E7L, OtaCrc32.of("123456789".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun sequentialBytes() {
        val bytes = ByteArray(256) { it.toByte() }
        assertEquals(0x494A116AL, OtaCrc32.of(bytes))
    }

    @Test
    fun lcgPattern() {
        val bytes = ByteArray(2048) { ((it * 7 + 3) and 0xFF).toByte() }
        assertEquals(0x3230548DL, OtaCrc32.of(bytes))
    }

    @Test
    fun zeroAndAllOnesBlocks() {
        assertEquals(0x86A2E870L, OtaCrc32.of(ByteArray(2048)))
        assertEquals(0x01745503L, OtaCrc32.of(ByteArray(2048) { 0xFF.toByte() }))
    }

    @Test
    fun rangeVariantMatchesFullArray() {
        val bytes = ByteArray(300) { ((it * 13 + 7) and 0xFF).toByte() }
        val slice = bytes.copyOfRange(17, 250)
        assertEquals(OtaCrc32.of(bytes, 17, 233), OtaCrc32.of(slice))
    }

    @Test
    fun hexFormattingIsEightDigits() {
        assertEquals("0376E6E7", OtaCrc32.ofHex("123456789".toByteArray(Charsets.US_ASCII)))
    }
}
