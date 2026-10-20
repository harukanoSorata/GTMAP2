/**
 * 车锁 BLE 模组 OTA 的独立扫描（车厂工具模式）。
 *
 * 边界：车锁设备域。与车控/车库/配对链路**无关**——不要求设备已保存、已绑定、已连接；
 * 靠近即可扫描到并直接升级（对应旧 Uniapp 工具的行为）。
 */
package com.gtapp.gtmap.device.bikelock.ota

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

data class OtaScanDevice(
    val address: String,
    val name: String,
    val rssi: Int,
) {
    /** 旧工具的命名约定：DEV- / CAR- / YAKA- 前缀；只用于 UI 排序/高亮，不强制过滤。 */
    val looksLikeLock: Boolean
        get() = name.uppercase().let {
            it.startsWith("DEV-") || it.startsWith("CAR-") || it.startsWith("YAKA-")
        }
}

class OtaScanner(private val context: Context) {

    /** 扫描附近有名字的 BLE 设备（持续到超时/取消）。 */
    @SuppressLint("MissingPermission")
    fun scan(timeoutMillis: Long = 15_000L): Flow<OtaScanDevice> = callbackFlow {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val scanner = adapter?.bluetoothLeScanner
        if (adapter?.isEnabled != true || scanner == null) {
            close(IllegalStateException("蓝牙未开启或不可用"))
            return@callbackFlow
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = runCatching { result.scanRecord?.deviceName ?: result.device.name }
                    .getOrNull()
                    .orEmpty()
                if (name.isBlank()) return
                if (result.rssi < MIN_RSSI) return
                trySend(OtaScanDevice(result.device.address, name, result.rssi))
            }

            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("扫描失败：$errorCode"))
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        runCatching { scanner.startScan(null, settings, callback) }
            .onFailure { close(it) }
        val timeoutJob = launch {
            delay(timeoutMillis)
            close()
        }
        awaitClose {
            timeoutJob.cancel()
            runCatching { scanner.stopScan(callback) }
        }
    }

    private companion object {
        const val MIN_RSSI = -90
    }
}
