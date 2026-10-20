/**
 * 批量循环 OTA 记录落盘：App 私有目录下的 `ota_batch_history.tsv`。
 *
 * - 原子写（先写 `.tmp` 再 rename），避免刷机途中进程被杀导致记录文件损坏；
 * - 不依赖云端/账号；卸载 App 才会丢；
 * - 读取失败时退回空列表并保留原文件（下次成功写入会覆盖）。
 *
 * 边界：车锁 BLE 模组 OTA 设备域。
 */
package com.gtapp.gtmap.device.bikelock.ota.batch

import android.content.Context
import com.gtapp.gtmap.core.GtLog
import java.io.File

class OtaBatchStore(context: Context) {

    private val file = File(context.filesDir, FILE_NAME)
    private val lock = Any()
    private var cached: List<OtaBatchRecord> = emptyList()

    init {
        cached = runCatching {
            if (file.exists()) OtaBatchHistoryCodec.decode(file.readText()) else emptyList()
        }.onFailure {
            GtLog.w(TAG, "读取批量记录失败：${it.message}")
        }.getOrDefault(emptyList())
        GtLog.i(TAG, "批量记录已加载 count=${cached.size} file=${file.absolutePath}")
    }

    fun records(): List<OtaBatchRecord> = synchronized(lock) { cached }

    fun record(record: OtaBatchRecord): List<OtaBatchRecord> {
        synchronized(lock) {
            cached = cached.upsertBatchRecord(record)
            persistLocked()
            return cached
        }
    }

    fun clear() {
        synchronized(lock) {
            cached = emptyList()
            runCatching { file.delete() }
                .onFailure { GtLog.w(TAG, "清空批量记录失败：${it.message}") }
        }
    }

    private fun persistLocked() {
        runCatching {
            val temp = File(file.parentFile, "$FILE_NAME.tmp")
            temp.writeText(OtaBatchHistoryCodec.encode(cached))
            if (file.exists() && !file.delete()) {
                // 极少数文件系统删除失败时，退化为直接覆盖，避免丢记录。
                file.writeText(OtaBatchHistoryCodec.encode(cached))
                temp.delete()
            } else if (!temp.renameTo(file)) {
                file.writeText(OtaBatchHistoryCodec.encode(cached))
                temp.delete()
            }
        }.onFailure {
            GtLog.w(TAG, "写入批量记录失败：${it.message}")
        }
    }

    private companion object {
        const val TAG = "BikeLockOta"
        const val FILE_NAME = "ota_batch_history.tsv"
    }
}
