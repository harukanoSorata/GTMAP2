package com.gtapp.gtmap.device.bikelock.ota

import com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchHistoryCodec
import com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchOutcome
import com.gtapp.gtmap.device.bikelock.ota.batch.OtaBatchRecord
import com.gtapp.gtmap.device.bikelock.ota.batch.isAlreadyUpgraded
import com.gtapp.gtmap.device.bikelock.ota.batch.recentBatchRecords
import com.gtapp.gtmap.device.bikelock.ota.batch.upsertBatchRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 批量循环「已刷记录」的纯逻辑断言：
 * - 同 MAC + 同固件包 SHA 才算已刷，换新包允许重刷；
 * - 失败记录不算"已刷"（允许重试）；
 * - 行式编码可往返、坏行跳过、字段里的 Tab/换行不破坏格式。
 */
class OtaBatchHistoryTest {

    private fun success(
        address: String = "A1:B8:00:16:36:30",
        sha: String = "sha-aaa",
        at: Long = 1_000L,
    ) = OtaBatchRecord(
        address = address,
        name = "DEV-208058",
        packageSha256 = sha,
        packageName = "JC187-250213a.zip",
        outcome = OtaBatchOutcome.SUCCESS,
        timestampMillis = at,
        detail = "selection=2",
    )

    private fun failure(address: String = "A1:B8:00:16:36:30", at: Long = 2_000L) = OtaBatchRecord(
        address = address,
        name = "DEV-208058",
        packageSha256 = "sha-aaa",
        packageName = "JC187-250213a.zip",
        outcome = OtaBatchOutcome.FAILED,
        timestampMillis = at,
        detail = "设备拒绝（状态 2）",
    )

    @Test
    fun codecRoundTripKeepsAllFields() {
        val records = listOf(success(), failure(at = 2_000L))
        val decoded = OtaBatchHistoryCodec.decode(OtaBatchHistoryCodec.encode(records))
        assertEquals(2, decoded.size)
        assertEquals("A1:B8:00:16:36:30", decoded[0].address)
        assertEquals("DEV-208058", decoded[0].name)
        assertEquals("sha-aaa", decoded[0].packageSha256)
        assertEquals("JC187-250213a.zip", decoded[0].packageName)
        assertEquals(OtaBatchOutcome.SUCCESS, decoded[0].outcome)
        assertEquals(1_000L, decoded[0].timestampMillis)
        assertEquals("selection=2", decoded[0].detail)
        assertEquals(OtaBatchOutcome.FAILED, decoded[1].outcome)
    }

    @Test
    fun codecToleratesMissingHeaderAndBadLines() {
        val text = """
            1000	A1:B8:00:16:36:30	DEV-1	sha-a	pkg.zip	ok	ok
            this-is-not-a-record
            2000	A1:B8:00:16:36:31	DEV-2	sha-b	pkg.zip	fail	timeout
        """.trimIndent()
        val decoded = OtaBatchHistoryCodec.decode(text)
        assertEquals(2, decoded.size)
        assertEquals("A1:B8:00:16:36:30", decoded[0].address)
        assertEquals("A1:B8:00:16:36:31", decoded[1].address)
    }

    @Test
    fun codecSanitizesTabsAndNewlinesInFields() {
        val record = success().copy(name = "DEV\tX\nY", detail = "line1\tline2")
        val encoded = OtaBatchHistoryCodec.encode(listOf(record))
        assertFalse(encoded.drop(OtaBatchHistoryCodec.HEADER.length).contains("\tDEV\t"))
        val decoded = OtaBatchHistoryCodec.decode(encoded)
        assertEquals(1, decoded.size)
        assertFalse(decoded[0].name.contains('\t'))
        assertFalse(decoded[0].detail.contains('\t'))
    }

    @Test
    fun successRecordSkipsSamePackageOnly() {
        val records = listOf(success(sha = "sha-aaa"))
        assertTrue(records.isAlreadyUpgraded("a1:b8:00:16:36:30", "sha-aaa"))
        // 大小写不同的 MAC 仍判为同一台
        assertTrue(records.isAlreadyUpgraded("A1:B8:00:16:36:30", "SHA-AAA"))
        // 换了新固件包 → 允许重刷
        assertFalse(records.isAlreadyUpgraded("A1:B8:00:16:36:30", "sha-bbb"))
        // 新设备 → 不算已刷
        assertFalse(records.isAlreadyUpgraded("D2:AC:10:0B:33:36", "sha-aaa"))
    }

    @Test
    fun failedRecordDoesNotSkipDevice() {
        val records = listOf(failure())
        assertFalse(records.isAlreadyUpgraded("A1:B8:00:16:36:30", "sha-aaa"))
    }

    @Test
    fun upsertReplacesSameDeviceAndPackageAndKeepsNewestFirst() {
        val older = success(at = 1_000L)
        val newer = success(at = 5_000L, sha = "sha-aaa").copy(outcome = OtaBatchOutcome.FAILED)
        val otherPackage = success(at = 3_000L, sha = "sha-bbb")
        val merged = listOf(older, otherPackage).upsertBatchRecord(newer)
        assertEquals(2, merged.size)
        // 最新时间在最前
        assertEquals(5_000L, merged[0].timestampMillis)
        assertEquals(OtaBatchOutcome.FAILED, merged[0].outcome)
        // 不同包保留
        assertTrue(merged.any { it.packageSha256 == "sha-bbb" })
    }

    @Test
    fun recentRecordsLimitsAndSorts() {
        val records = listOf(
            success(at = 1_000L),
            success(address = "B", at = 3_000L),
            success(address = "C", at = 2_000L),
        )
        val recent = records.recentBatchRecords(2)
        assertEquals(2, recent.size)
        assertEquals(3_000L, recent[0].timestampMillis)
        assertEquals(2_000L, recent[1].timestampMillis)
    }
}
