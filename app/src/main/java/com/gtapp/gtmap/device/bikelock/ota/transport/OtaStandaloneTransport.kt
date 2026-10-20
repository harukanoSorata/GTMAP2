/**
 * 车锁 BLE 模组 OTA 的**独立 GATT 传输**（车厂工具模式）。
 *
 * 边界：车锁设备域。与 `BikeLockCoordinator` 的已认证/已保存链路完全解耦：
 * 自己 `connectGatt`、自己发现服务、自己订阅 DFU 通知，不需要 NUS 鉴权、不需要系统配对、
 * 不需要设备在车库里（对应旧 Uniapp 工具的行为）。
 *
 * 协议要点：
 * - NS-IUS 服务 `11110001`，CC=`…11110003`（Write Request + Notify），RC=`…11110002`（Write NR）；
 * - MTU 131 → ATT 载荷 128；
 * - CC 写后 25ms、RC 每包 35ms（旧工具实测值）。
 */
package com.gtapp.gtmap.device.bikelock.ota.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.util.Log
import com.gtapp.gtmap.core.GtLog
import com.gtapp.gtmap.device.bikelock.connection.BikeLockProfile
import com.gtapp.gtmap.device.bikelock.connection.BikeLockProtocol
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaNotification
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaProtocol
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class OtaStandaloneTransport(
    private val context: Context,
    private val device: BluetoothDevice,
    private val displayName: String,
    private val ccWriteGapMillis: Long = 25L,
    private val rcWriteGapMillis: Long = 35L,
) : OtaGattTransport {

    private var gatt: BluetoothGatt? = null
    private var cc: BluetoothGattCharacteristic? = null
    private var rc: BluetoothGattCharacteristic? = null
    private var negotiatedMtu: Int = -1
    private var ccSubscribed: Boolean = false

    private val inbox = Channel<OtaNotification>(Channel.UNLIMITED)
    private var lastNotification: OtaNotification? = null

    @Volatile
    private var connected = false

    private var pendingConnect: CancellableContinuation<Boolean>? = null
    private var pendingMtu: CancellableContinuation<Int>? = null
    private var pendingNotify: CancellableContinuation<Boolean>? = null
    private var pendingWrite: CancellableContinuation<Boolean>? = null

    override val isConnected: Boolean get() = connected

    val deviceAddress: String get() = device.address

    val deviceDisplayName: String get() = displayName

    /** 建立连接并发现服务；成功返回 true（同时已定位 CC/RC 特征）。 */
    @SuppressLint("MissingPermission")
    suspend fun connect(timeoutMillis: Long = 20_000L): Boolean = withTimeoutOrNull(timeoutMillis) {
        suspendCancellableCoroutine { continuation ->
            pendingConnect = continuation
            val created = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
                } else {
                    device.connectGatt(context, false, callback)
                }
            }.getOrNull()
            if (created == null) {
                pendingConnect = null
                if (continuation.isActive) continuation.resume(false)
            } else {
                gatt = created
            }
            continuation.invokeOnCancellation { runCatching { created?.close() } }
        }
    } ?: false

    @SuppressLint("MissingPermission")
    override suspend fun ensureMtu(target: Int): Int {
        // 连接阶段已协商过就直接复用，避免 OtaSession.PREPARE 重复 requestMtu 被某些栈拒绝。
        if (negotiatedMtu >= target) return negotiatedMtu
        val mtu = withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine { continuation ->
                pendingMtu = continuation
                val current = gatt
                val started = current != null && runCatching { current.requestMtu(target) }.getOrDefault(false)
                if (!started) {
                    pendingMtu = null
                    if (continuation.isActive) continuation.resume(-1)
                }
            }
        } ?: -1
        if (mtu >= target) negotiatedMtu = mtu
        return mtu
    }

    override suspend fun discoverChannels(): Boolean = resolveChannels()

    private fun resolveChannels(): Boolean {
        val service: BluetoothGattService = gatt?.getService(OtaProtocol.dfuServiceUuid()) ?: return false
        val characteristics = service.characteristics.orEmpty()
        cc = characteristics.firstOrNull {
            OtaProtocol.isCcCharacteristicUuid(it.uuid.toString()) &&
                it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
        } ?: characteristics.firstOrNull {
            it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
        }
        rc = characteristics.firstOrNull { OtaProtocol.isRcCharacteristicUuid(it.uuid.toString()) }
            ?: characteristics.firstOrNull {
                it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                    BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 && it.uuid != cc?.uuid
            }
        Log.i(TAG, "channels cc=${cc?.uuid} rc=${rc?.uuid}")
        return cc != null && rc != null
    }

    @SuppressLint("MissingPermission")
    override suspend fun subscribeCc(): Boolean {
        if (ccSubscribed) return true
        val characteristic = cc ?: return false
        val current = gatt ?: return false
        if (!runCatching { current.setCharacteristicNotification(characteristic, true) }.getOrDefault(false)) {
            return false
        }
        val descriptor = characteristic.getDescriptor(CLIENT_CONFIG_UUID) ?: run {
            ccSubscribed = true
            return true
        }
        descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val ok = withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine { continuation ->
                pendingNotify = continuation
                val started = runCatching { current.writeDescriptor(descriptor) }.getOrDefault(false)
                if (!started) {
                    pendingNotify = null
                    if (continuation.isActive) continuation.resume(false)
                }
                continuation.invokeOnCancellation { synchronized(this) { pendingNotify = null } }
            }
        } ?: false
        if (ok) ccSubscribed = true
        return ok
    }

    /**
     * 旧 Uniapp OTA 工具同款前置步骤：在 NUS 通道发送鉴权帧，先建立 **App 级认证**
     *（免系统配对、免 Bond），之后才允许 DFU。
     *
     * 旧工具 `CarDev.sendKey()` 发的是 `getKeyArray(6)`（8B 时间戳 + 4B HOTP，帧
     * `05 00 01 … 0a`）；本工程等价实现为 `BikeLockProtocol.authenticationFrames(STATIC_THEN_DYNAMIC)`。
     * 旧工具不校验回执，但**必须把这个帧发出去**；不发时设备侧会拒绝后续 OTA。
     */
    @SuppressLint("MissingPermission")
    suspend fun authenticate(): Boolean {
        val current = gatt ?: return false
        val nusService = current.services.orEmpty().firstOrNull { service ->
            val normalized = service.uuid.toString().replace("-", "")
            normalized.equals(BikeLockProtocol.SERVICE_UUID.replace("-", ""), ignoreCase = true) ||
                normalized.startsWith("6E401521", ignoreCase = true)
        } ?: run {
            Log.w(TAG, "AUTH: 未找到 NUS 服务（${BikeLockProtocol.SERVICE_UUID}）")
            return false
        }
        val writeChar = nusService.characteristics.orEmpty().firstOrNull {
            it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        } ?: run {
            Log.w(TAG, "AUTH: NUS 没有可写特征")
            return false
        }
        nusService.characteristics.orEmpty().firstOrNull {
            it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
        }?.let { notifyChar -> runCatching { enableNotify(notifyChar) } }

        val frames = BikeLockProtocol.authenticationFrames(
            profile = BikeLockProfile.STATIC_THEN_DYNAMIC,
            epochMillis = System.currentTimeMillis(),
            systemBonded = false,
        )
        frames.forEachIndexed { index, frame ->
            Log.i(TAG, "AUTH[${index + 1}/${frames.size}] ${frame.toHex()}")
            if (!write(writeChar, frame, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)) {
                Log.w(TAG, "AUTH: 第 ${index + 1} 帧写入失败")
                return false
            }
            delay(150L)
        }
        // 旧工具 sendKey 固定等 ~200ms 后认为成功；这里给足设备处理时间。
        delay(300L)
        Log.i(TAG, "AUTH: 鉴权帧已发送（免配对 HOTP）")
        return true
    }

    @SuppressLint("MissingPermission")
    private suspend fun enableNotify(characteristic: BluetoothGattCharacteristic): Boolean {
        val current = gatt ?: return false
        if (!runCatching { current.setCharacteristicNotification(characteristic, true) }.getOrDefault(false)) {
            return false
        }
        val descriptor = characteristic.getDescriptor(CLIENT_CONFIG_UUID) ?: return true
        descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return withTimeoutOrNull(2_000L) {
            suspendCancellableCoroutine { continuation ->
                pendingNotify = continuation
                val started = runCatching { current.writeDescriptor(descriptor) }.getOrDefault(false)
                if (!started) {
                    pendingNotify = null
                    if (continuation.isActive) continuation.resume(false)
                }
                continuation.invokeOnCancellation { synchronized(this) { pendingNotify = null } }
            }
        } ?: false
    }

    @SuppressLint("MissingPermission")
    override suspend fun writeCc(frame: ByteArray): Boolean {
        val characteristic = cc ?: return false
        val writeType = if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        Log.d(TAG, "CC  ${frame.toHex()}")
        val written = write(characteristic, frame, writeType)
        if (written) delay(ccWriteGapMillis)
        return written
    }

    @SuppressLint("MissingPermission")
    override suspend fun writeRc(bytes: ByteArray): Boolean {
        val characteristic = rc ?: return false
        val writeType = if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        val written = write(characteristic, bytes, writeType)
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
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }
    }

    @SuppressLint("MissingPermission")
    override fun close() {
        connected = false
        pendingConnect?.let { if (it.isActive) it.resume(false) }
        pendingConnect = null
        pendingMtu?.let { if (it.isActive) it.resume(-1) }
        pendingMtu = null
        pendingNotify?.let { if (it.isActive) it.resume(false) }
        pendingNotify = null
        pendingWrite?.let { if (it.isActive) it.resume(false) }
        pendingWrite = null
        inbox.close()
        val current = gatt
        gatt = null
        runCatching { current?.disconnect() }
        runCatching { current?.close() }
    }

    // ------------------------------------------------------------------ GATT 实现

    private val callback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gattValue: BluetoothGatt, status: Int, newState: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false
                pendingConnect?.let { if (it.isActive) it.resume(false) }
                pendingConnect = null
                runCatching { gattValue.close() }
                return
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected = true
                runCatching {
                    gattValue.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                }
                if (!runCatching { gattValue.discoverServices() }.getOrDefault(false)) {
                    pendingConnect?.let { if (it.isActive) it.resume(false) }
                    pendingConnect = null
                }
            }
        }

        override fun onServicesDiscovered(gattValue: BluetoothGatt, status: Int) {
            val ok = status == BluetoothGatt.GATT_SUCCESS
            if (ok) {
                // 服务发现完成后再定位特征（也可等到 discoverChannels 再做，避免重复）。
                resolveChannels()
            }
            pendingConnect?.let { if (it.isActive) it.resume(ok) }
            pendingConnect = null
        }

        override fun onMtuChanged(gattValue: BluetoothGatt, mtu: Int, status: Int) {
            pendingMtu?.let {
                if (it.isActive) it.resume(if (status == BluetoothGatt.GATT_SUCCESS) mtu else -1)
            }
            pendingMtu = null
        }

        override fun onDescriptorWrite(
            gattValue: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            pendingNotify?.let { if (it.isActive) it.resume(status == BluetoothGatt.GATT_SUCCESS) }
            pendingNotify = null
        }

        override fun onCharacteristicWrite(
            gattValue: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            pendingWrite?.let { if (it.isActive) it.resume(status == BluetoothGatt.GATT_SUCCESS) }
            pendingWrite = null
        }

        override fun onCharacteristicChanged(
            gattValue: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            handleNotification(characteristic.uuid, characteristic.value)
        }

        override fun onCharacteristicChanged(
            gattValue: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleNotification(characteristic.uuid, value)
        }
    }

    private fun handleNotification(uuid: java.util.UUID, bytes: ByteArray) {
        val ccUuid = cc?.uuid ?: return
        if (uuid != ccUuid) return
        val notification = OtaProtocol.parseNotification(bytes.copyOf()) ?: return
        Log.d(
            TAG,
            "CC<- cmd=0x%02X status=${notification.status} selection=${notification.selection}"
                .format(notification.command),
        )
        synchronized(this) { lastNotification = notification }
        inbox.trySend(notification)
    }

    @SuppressLint("MissingPermission")
    private suspend fun write(
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray,
        writeType: Int,
    ): Boolean = withTimeoutOrNull(2_000L) {
        suspendCancellableCoroutine { continuation ->
            val current = gatt
            if (current == null || !connected) {
                if (continuation.isActive) continuation.resume(false)
                return@suspendCancellableCoroutine
            }
            val awaitingCallback = writeType == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            if (awaitingCallback && pendingWrite != null) {
                if (continuation.isActive) continuation.resume(false)
                return@suspendCancellableCoroutine
            }
            if (awaitingCallback) pendingWrite = continuation
            val payload = bytes.copyOf()
            val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                current.writeCharacteristic(characteristic, payload, writeType) == BluetoothGatt.GATT_SUCCESS
            } else {
                characteristic.writeType = writeType
                characteristic.value = payload
                current.writeCharacteristic(characteristic)
            }
            if (!started) {
                if (awaitingCallback) pendingWrite = null
                if (continuation.isActive) continuation.resume(false)
            } else if (!awaitingCallback) {
                if (continuation.isActive) continuation.resume(true)
            }
            continuation.invokeOnCancellation {
                synchronized(this) { if (pendingWrite === continuation) pendingWrite = null }
            }
        }
    } ?: false

    private fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }

    private companion object {
        const val TAG = "BikeLockOta"
        val CLIENT_CONFIG_UUID: java.util.UUID =
            java.util.UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
