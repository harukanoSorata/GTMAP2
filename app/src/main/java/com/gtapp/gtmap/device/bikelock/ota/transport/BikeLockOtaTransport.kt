/**
 * OTA 传输层实现：把车锁已认证的 GATT 会话（[BikeLockGattClient.Session]）适配成
 * [OtaGattTransport]，供 [com.gtapp.gtmap.device.bikelock.ota.engine.OtaSession] 使用。
 *
 * 边界：车锁 BLE 模组 OTA 设备域。
 * - **复用**现有连接（不新开 GATT）：DFU 服务 `11110001` 与 NUS 业务服务在同一条连接上；
 * - CC = Write Request + Notify（单包 ≤20B，写后间隔 25ms）；
 * - RC = Write Without Response（单包 ≤247B，包间隔 35ms）；
 * - 通知粘性：ack 在 `awaitNotification` 挂起之前到达也不会丢。
 *
 * 这些时序/写类型来自旧 Uniapp 工具实测（`Bluetooth.js` 的 25/35ms、MTU 131），
 * 详细依据见 `docs/2026-10-20_车锁BLE模组OTA_旧版工具架构分析.md`。
 */
package com.gtapp.gtmap.device.bikelock.ota.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGattCharacteristic
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockGattClient
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaNotification
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaProtocol
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

class BikeLockOtaTransport(
    private val session: BikeLockGattClient.Session,
    private val ccWriteGapMillis: Long = 25L,
    private val rcWriteGapMillis: Long = 35L,
) : OtaGattTransport {

    private var cc: BluetoothGattCharacteristic? = null
    private var rc: BluetoothGattCharacteristic? = null

    override val isConnected: Boolean
        get() = session.isConnected

    private val inbox = Channel<OtaNotification>(Channel.UNLIMITED)
    private var lastNotification: OtaNotification? = null

    init {
        session.onCharacteristicNotification = { uuid, bytes -> onNotification(uuid, bytes) }
    }

    override suspend fun ensureMtu(target: Int): Int {
        val negotiated = session.requestMtu(target)
        GtLog.i(TAG, "requestMtu(target=$target) -> $negotiated")
        return negotiated
    }

    @SuppressLint("MissingPermission")
    override suspend fun discoverChannels(): Boolean {
        var service = session.findService(OtaProtocol.DFU_SERVICE_PREFIX)
        if (service == null) {
            GtLog.i(TAG, "DFU 服务不在缓存里，二次 discoverServices")
            if (!session.rediscoverServices()) {
                GtLog.w(TAG, "二次 discoverServices 失败")
                return false
            }
            service = session.findService(OtaProtocol.DFU_SERVICE_PREFIX)
        }
        if (service == null) {
            GtLog.w(TAG, "未找到 NS-IUS 服务（${OtaProtocol.DFU_SERVICE_PREFIX}）")
            return false
        }
        val characteristics = service.characteristics.orEmpty()
        characteristics.forEach {
            GtLog.i(TAG, "DFU char uuid=${it.uuid} properties=0x%02X".format(it.properties))
        }
        cc = characteristics.firstOrNull {
            OtaProtocol.isCcCharacteristicUuid(it.uuid.toString()) &&
                it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
        } ?: characteristics.firstOrNull {
            it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
        }
        rc = characteristics.firstOrNull {
            OtaProtocol.isRcCharacteristicUuid(it.uuid.toString())
        } ?: characteristics.firstOrNull {
            it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 && it.uuid != cc?.uuid
        }
        if (cc == null || rc == null) {
            GtLog.w(TAG, "DFU 特征缺失 cc=${cc?.uuid} rc=${rc?.uuid}")
            return false
        }
        GtLog.i(TAG, "DFU channels cc=${cc?.uuid} rc=${rc?.uuid}")
        return true
    }

    override suspend fun subscribeCc(): Boolean {
        val characteristic = cc ?: return false
        return session.enableNotifications(characteristic)
    }

    override suspend fun writeCc(frame: ByteArray): Boolean {
        val characteristic = cc ?: return false
        val writeType = if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        GtLog.d(TAG, "CC  ${frame.toHex()}")
        val written = session.writeRaw(characteristic, frame, writeType)
        if (written) delay(ccWriteGapMillis)
        return written
    }

    override suspend fun writeRc(bytes: ByteArray): Boolean {
        val characteristic = rc ?: return false
        val writeType = if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        val written = session.writeRaw(characteristic, bytes, writeType)
        if (written) delay(rcWriteGapMillis)
        return written
    }

    override suspend fun awaitNotification(command: Int, timeoutMillis: Long): OtaNotification? {
        val sticky = synchronized(this) {
            val pending = lastNotification
            if (pending != null && pending.command == command) {
                lastNotification = null
                pending
            } else {
                null
            }
        }
        if (sticky != null) return sticky
        return withTimeoutOrNull(timeoutMillis) {
            while (true) {
                val notification = inbox.receiveCatching().getOrNull() ?: return@withTimeoutOrNull null
                if (notification.command == command) return@withTimeoutOrNull notification
                GtLog.d(TAG, "忽略非目标通知 cmd=0x%02X status=${notification.status}".format(notification.command))
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }
    }

    /** 释放监听（不关闭 GATT：会话归 Coordinator 所有）。 */
    override fun close() {
        session.onCharacteristicNotification = null
        inbox.close()
    }

    private fun onNotification(uuid: UUID, bytes: ByteArray) {
        val ccUuid = cc?.uuid ?: return
        if (uuid != ccUuid) return
        val notification = OtaProtocol.parseNotification(bytes)
        if (notification == null) {
            GtLog.w(TAG, "无法解析的 CC 通知: ${bytes.toHex()}")
            return
        }
        GtLog.d(TAG, "CC<- cmd=0x%02X status=${notification.status} selection=${notification.selection}".format(notification.command))
        synchronized(this) { lastNotification = notification }
        inbox.trySend(notification)
    }

    private fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }

    private companion object {
        const val TAG = "BikeLockOta"
    }
}
