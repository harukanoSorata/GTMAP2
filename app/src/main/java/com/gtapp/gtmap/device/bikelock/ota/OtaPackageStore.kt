/**
 * 固件包读取（SAF Uri → 字节）。
 *
 * 边界：车锁 BLE 模组 OTA 设备域；只负责"把用户选的文件读出来"，解析与校验在
 * [com.gtapp.gtmap.device.bikelock.ota.packagefmt.OtaPackageParser]。
 *
 * 用 `ACTION_OPEN_DOCUMENT` 得到的 content Uri 直接读流，不依赖文件路径
 * （旧 Uniapp 工具用 `_data` 转路径，在 Android 10+ 上不可靠）。
 */
package com.gtapp.gtmap.device.bikelock.ota

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.InputStream

object OtaPackageStore {

    const val MAX_PACKAGE_BYTES: Int = 16 * 1024 * 1024

    /** 读取 SAF 显示名；读不到就退回 Uri 最后一段。 */
    fun displayName(context: Context, uri: Uri): String? {
        val queried = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                }
            }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    /** 读取整包（上限 [MAX_PACKAGE_BYTES]）；失败/超限返回 null。 */
    fun readBytes(context: Context, uri: Uri): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            input.readAllCapped(MAX_PACKAGE_BYTES)
        }
    }.getOrNull()
}

private fun InputStream.readAllCapped(maxBytes: Int): ByteArray? {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var total = 0
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) return null
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}
