/**
 * 车锁 BLE 模组 OTA 的独立扫描（车厂工具模式）。
 *
 * 边界：车锁设备域。与车控/车库/配对链路**无关**——不要求设备已保存、已绑定、已连接；
 * 靠近即可扫描到并直接升级（对应旧 Uniapp 工具的行为）。
 *
 * 过滤规则严格对齐旧工具（`gt_tool/pages/index/index.vue:504-529`、`common/js/Bluetooth.js:218-224`）：
 * 1. **名称必须 `DEV-` 开头**（旧工具还有 `name.split('-')[0] === 'DEV'` 的写法，等价于 DEV- 前缀）；
 * 2. **RSSI ≥ -70 dBm** 才显示；
 * 3. 列表 TTL **约 4.8s**（旧工具 status=40 × 120ms tick）：设备停止广播后从列表消失。
 *
 * 说明：旧工具还传了 `services: ['1521']` 的扫描过滤；本工程车锁广播的是自定义 128-bit NUS 服务
 *（`6E401521-…`），16-bit 0x1521 过滤在部分机型上会直接扫不到设备，因此这里**不加系统级 service filter**，
 * 改用"名称 + RSSI"这组旧工具真正依赖的过滤条件（结果等价、且不会漏设备）。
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
)

class OtaScanner(
    private val context: Context,
    /** 旧工具：新设备要求 RSSI ≥ -70。 */
    private val minRssi: Int = -70,
    /** 旧工具：只接受 `DEV-` 开头的广播名。 */
    private val namePrefix: String = "DEV-",
) {

    /** 扫描附近符合旧工具过滤规则的 BLE 设备（持续到超时/取消）。 */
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
                // 过滤 1：广播名必须是旧工具认识的 DEV- 车锁。
                if (!name.startsWith(namePrefix, ignoreCase = true)) return
                // 过滤 2：信号必须足够近。
                if (result.rssi < minRssi) return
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
}
