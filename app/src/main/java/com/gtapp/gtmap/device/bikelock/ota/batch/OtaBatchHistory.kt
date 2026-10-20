/**
 * 批量循环 OTA 的「已刷记录」：纯逻辑 + 行式编码（不依赖 Android，可 JVM 单测）。
 *
 * 目标场景：产线用一台手机连续给 200~300 个车锁蓝牙模组刷同一个固件包，
 * 每成功一台就落盘一条记录；后续扫描时**自动跳过已经成功的**（同 MAC + 同固件包 SHA）。
 *
 * 文件格式（UTF-8，Tab 分隔，首行版本号）：
 * ```text
 * v1
 * <timestampMillis>\t<address>\t<name>\t<packageSha256>\t<packageName>\t<ok|fail>\t<detail>
 * ```
 * 字段内的 Tab/换行会被替换成空格，保证一行一条记录。
 *
 * 边界：车锁 BLE 模组 OTA 设备域；与云端/车库/车辆容器无关。
 */
package com.gtapp.gtmap.device.bikelock.ota.batch

import java.util.Locale

/** 单台设备的批量刷入结果。 */
enum class OtaBatchOutcome {
    SUCCESS,
    FAILED,
}

/**
 * 一条批量刷入记录。
 *
 * 判重键 = [address]（忽略大小写）+ [packageSha256]：同一个包刷成功过就跳过；
 * 换新固件包（SHA 变化）允许再刷。
 */
data class OtaBatchRecord(
    val address: String,
    val name: String,
    val packageSha256: String,
    val packageName: String,
    val outcome: OtaBatchOutcome,
    val timestampMillis: Long,
    val detail: String = "",
) {
    fun sameDeviceAndPackage(other: OtaBatchRecord): Boolean =
        address.equals(other.address, ignoreCase = true) &&
            packageSha256.equals(other.packageSha256, ignoreCase = true)
}

/** 行式编码/解码；用纯字符串实现，避免 Android `org.json` 在 JVM 单测里不可用。 */
object OtaBatchHistoryCodec {

    const val HEADER = "v1"
    private const val FIELD_DELIMITER = '\t'
    private const val FIELD_COUNT = 7

    fun encode(records: List<OtaBatchRecord>): String = buildString {
        append(HEADER).append('\n')
        records.forEach { record ->
            append(record.timestampMillis).append(FIELD_DELIMITER)
            append(sanitize(record.address)).append(FIELD_DELIMITER)
            append(sanitize(record.name)).append(FIELD_DELIMITER)
            append(sanitize(record.packageSha256)).append(FIELD_DELIMITER)
            append(sanitize(record.packageName)).append(FIELD_DELIMITER)
            append(if (record.outcome == OtaBatchOutcome.SUCCESS) "ok" else "fail").append(FIELD_DELIMITER)
            append(sanitize(record.detail)).append('\n')
        }
    }

    fun decode(text: String): List<OtaBatchRecord> {
        if (text.isBlank()) return emptyList()
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return emptyList()
        val body = if (lines.first().trim() == HEADER) lines.drop(1) else lines
        return body.mapNotNull(::decodeLine)
    }

    private fun decodeLine(line: String): OtaBatchRecord? {
        val fields = line.split(FIELD_DELIMITER, limit = FIELD_COUNT)
        if (fields.size != FIELD_COUNT) return null
        val timestamp = fields[0].trim().toLongOrNull() ?: return null
        val outcome = when (fields[5].trim()) {
            "ok" -> OtaBatchOutcome.SUCCESS
            "fail" -> OtaBatchOutcome.FAILED
            else -> return null
        }
        return OtaBatchRecord(
            address = fields[1].trim(),
            name = fields[2].trim(),
            packageSha256 = fields[3].trim(),
            packageName = fields[4].trim(),
            outcome = outcome,
            timestampMillis = timestamp,
            detail = fields[6].trim(),
        )
    }

    private fun sanitize(value: String): String = value
        .replace('\t', ' ')
        .replace('\n', ' ')
        .replace('\r', ' ')
        .trim()
}

/** 该设备是否已用**同一个固件包**刷成功过（成功记录才跳过；失败记录允许重试）。 */
fun List<OtaBatchRecord>.isAlreadyUpgraded(address: String, packageSha256: String): Boolean =
    any {
        it.outcome == OtaBatchOutcome.SUCCESS &&
            it.address.equals(address, ignoreCase = true) &&
            it.packageSha256.equals(packageSha256, ignoreCase = true)
    }

/** 同设备同包只保留最新一条（成功/失败都覆盖），最新记录排在最前。 */
fun List<OtaBatchRecord>.upsertBatchRecord(record: OtaBatchRecord): List<OtaBatchRecord> {
    val filtered = filterNot { it.sameDeviceAndPackage(record) }
    return (listOf(record) + filtered).sortedByDescending { it.timestampMillis }
}

/** 最近记录（供 UI 展示），默认按时间倒序。 */
fun List<OtaBatchRecord>.recentBatchRecords(limit: Int): List<OtaBatchRecord> =
    sortedByDescending { it.timestampMillis }.take(limit)

internal fun String.normalizedBatchKey(): String = trim().uppercase(Locale.ROOT)
