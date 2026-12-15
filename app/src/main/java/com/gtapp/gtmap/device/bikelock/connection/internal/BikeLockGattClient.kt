/**
 * 车锁 GATT 客户端与特征读写。
 *
 * 边界：车锁设备域；禁止与仪表/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.bikelock.connection.internal

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import com.gtapp.gtmap.core.GtLog
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import com.gtapp.gtmap.device.bikelock.connection.*
import com.gtapp.gtmap.device.core.BluetoothOperationGate

private val CLIENT_CONFIG_UUID: java.util.UUID = java.util.UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
private val NUS_NOTIFY_UUID: java.util.UUID = java.util.UUID.fromString(BikeLockProtocol.NOTIFY_UUID)

class BikeLockGattException(
    val errorCode: String,
    reason: String
) : IllegalStateException("$reason（错误代码：$errorCode）")

class BikeLockGattClient(private val context: Context) {
    private val adapter: BluetoothAdapter?
        get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    @SuppressLint("MissingPermission")
    fun bondedDevices(knownAddresses: Set<String> = emptySet()): List<BikeLockDevice> = runCatching {
        adapter?.bondedDevices.orEmpty().mapNotNull { device ->
            val name = runCatching { device.name ?: device.address }.getOrDefault(device.address)
            val profile = BikeLockProtocol.profileFor(name, serviceMatched = false)
            profile.takeIf { it != BikeLockProfile.UNSUPPORTED || knownAddresses.any { address -> address.equals(device.address, ignoreCase = true) } }
                ?.let { BikeLockDevice(device.address, name, it) }
        }
    }.getOrDefault(emptyList())

    @SuppressLint("MissingPermission")
    fun connectedDevices(knownAddresses: Set<String> = emptySet()): List<BikeLockDevice> = runCatching {
        val connected = context.getSystemService(BluetoothManager::class.java)
            ?.getConnectedDevices(BluetoothProfile.GATT)
            .orEmpty()
        connected.mapNotNull { device ->
            val name = runCatching { device.name ?: device.address }.getOrDefault(device.address)
            val profile = BikeLockProtocol.profileFor(name, serviceMatched = false)
            profile.takeIf { it != BikeLockProfile.UNSUPPORTED || knownAddresses.any { address -> address.equals(device.address, ignoreCase = true) } }
                ?.let { BikeLockDevice(device.address, name, it) }
        }
    }.getOrDefault(emptyList())

    @SuppressLint("MissingPermission")
    fun scan(timeoutMillis: Long = 10_000L): Flow<BikeLockDevice> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            close(IllegalStateException("蓝牙不可用"))
            return@callbackFlow
        }
        val lastEmitAt = HashMap<String, Long>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device
                val name = runCatching { result.scanRecord?.deviceName ?: device.name ?: device.address }.getOrDefault(device.address)
                val serviceMatched = result.scanRecord?.serviceUuids?.any { it.uuid == java.util.UUID.fromString(BikeLockProtocol.SERVICE_UUID) } == true
                val profile = BikeLockProtocol.profileFor(name, serviceMatched)
                if (profile == BikeLockProfile.UNSUPPORTED) return
                // Keep RSSI fresh: 100 ms updates still avoid per-advertisement
                // storms while giving the proximity filter enough samples.
                val now = SystemClock.elapsedRealtime()
                if (now - (lastEmitAt[device.address] ?: 0L) < 100L) return
                lastEmitAt[device.address] = now
                val txPower = result.scanRecord?.txPowerLevel?.takeIf { it != 127 }
                trySend(
                    BikeLockDevice(
                        address = device.address,
                        name = name,
                        profile = profile,
                        rssi = result.rssi,
                        txPower = txPower,
                        lastSeenAt = System.currentTimeMillis(),
                    )
                )
            }

            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("蓝牙扫描失败：$errorCode"))
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        runCatching { scanner.startScan(null, settings, callback) }.onFailure { close(it) }
        val timer = launch {
            delay(timeoutMillis)
            close()
        }
        awaitClose {
            timer.cancel()
            runCatching { scanner.stopScan(callback) }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun connect(device: BluetoothDevice, timeoutMillis: Long = 20_000L): Session = try {
        withTimeout(timeoutMillis) {
            suspendCancellableCoroutine { continuation ->
            var session: Session? = null
            var gatt: BluetoothGatt? = null
            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gattValue: BluetoothGatt, status: Int, newState: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothGatt.STATE_DISCONNECTED) {
                        session?.markDisconnected(status)
                        if (status == 133) refreshGattCache(gattValue)
                        if (continuation.isActive) {
                            continuation.resumeWith(
                                Result.failure(
                                    BikeLockGattException(
                                        errorCode = if (status == BluetoothGatt.GATT_SUCCESS) "GATT_DISCONNECTED" else "GATT_$status",
                                        reason = gattFailureReason(status)
                                    )
                                )
                            )
                        }
                        runCatching { gattValue.close() }
                        return
                    }
                    if (newState != BluetoothGatt.STATE_CONNECTED) return
                    // Ask for the fastest connection interval before service
                    // discovery. Most Android stacks finish discovery much faster
                    // this way; some OEM stacks reject the request, so keep it
                    // best-effort and never let it break the connection.
                    runCatching {
                        gattValue.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                    }.onFailure {
                        GtLog.d("BikeLockGatt", "requestConnectionPriority(HIGH) failed: ${it.message}")
                    }
                    gattValue.discoverServices()
                }

                override fun onServicesDiscovered(gattValue: BluetoothGatt, status: Int) {
                    // 连接建立后的第一次发现走下面的完整流程；之后的二次发现
                    // （OTA 需要找 NS-IUS 服务）只完成等待者，不能重跑连接初始化。
                    val existing = session
                    if (existing != null) {
                        existing.completeServiceDiscovery(status == BluetoothGatt.GATT_SUCCESS)
                        return
                    }
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        if (continuation.isActive) continuation.resumeWith(
                            Result.failure(BikeLockGattException("SERVICE_$status", "读取车锁蓝牙服务失败"))
                        )
                        runCatching { gattValue.close() }
                        return
                    }
                    val service = gattValue.getService(java.util.UUID.fromString(BikeLockProtocol.SERVICE_UUID))
                    val write = service?.getCharacteristic(java.util.UUID.fromString(BikeLockProtocol.WRITE_UUID))
                        ?: service?.characteristics?.firstOrNull {
                            it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                        }
                    val notify = service?.getCharacteristic(java.util.UUID.fromString(BikeLockProtocol.NOTIFY_UUID))
                        ?: service?.characteristics?.firstOrNull { it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 }
                    if (service == null || write == null || notify == null) {
                        // Drop the cached service list: some Android stacks keep an
                        // incomplete cache after an interrupted discovery, which
                        // makes every following attempt fail instantly with the
                        // same SERVICE_CHARACTERISTIC_MISSING error.
                        refreshGattCache(gattValue)
                        if (continuation.isActive) continuation.resumeWith(
                            Result.failure(BikeLockGattException("SERVICE_CHARACTERISTIC_MISSING", "设备缺少车锁通信特征"))
                        )
                        runCatching { gattValue.close() }
                        return
                    }
                    session = Session(gattValue, write)
                    if (!gattValue.setCharacteristicNotification(notify, true)) {
                        if (continuation.isActive) continuation.resumeWith(
                            Result.failure(BikeLockGattException("NOTIFICATION_ENABLE_FAILED", "无法开启车锁数据通知"))
                        )
                        runCatching { gattValue.close() }
                        return
                    }
                    val descriptor = notify.getDescriptor(CLIENT_CONFIG_UUID)
                    if (descriptor == null) {
                        if (continuation.isActive) continuation.resume(session!!)
                    } else {
                        descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        session?.pendingNotificationContinuation = continuation
                        if (!gattValue.writeDescriptor(descriptor)) {
                            session?.pendingNotificationContinuation = null
                            continuation.resumeWith(
                                Result.failure(BikeLockGattException("NOTIFICATION_CONFIG_FAILED", "无法配置车锁数据通知"))
                            )
                        }
                    }
                    gatt = gattValue
                }

                override fun onDescriptorWrite(gattValue: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                    session?.completeCharacteristicConfig(status == BluetoothGatt.GATT_SUCCESS)
                    val pending = session?.pendingNotificationContinuation
                    session?.pendingNotificationContinuation = null
                    if (pending?.isActive == true) {
                        if (status == BluetoothGatt.GATT_SUCCESS) pending.resume(session!!)
                        else pending.resumeWith(
                            Result.failure(BikeLockGattException("NOTIFICATION_$status", "配置车锁数据通知失败"))
                        )
                    }
                }

                override fun onMtuChanged(gattValue: BluetoothGatt, mtu: Int, status: Int) {
                    session?.completeMtu(mtu, status == BluetoothGatt.GATT_SUCCESS)
                }

                override fun onCharacteristicWrite(gattValue: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                    session?.completeWrite(status == BluetoothGatt.GATT_SUCCESS)
                }

                override fun onCharacteristicChanged(gattValue: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                    session?.dispatchNotification(characteristic.uuid, characteristic.value.copyOf())
                }

                // Android 13+ dispatches notifications through this overload. Keep the
                // legacy overload above for older devices and OEM Bluetooth stacks.
                override fun onCharacteristicChanged(
                    gattValue: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray
                ) {
                    session?.dispatchNotification(characteristic.uuid, value.copyOf())
                }
            }
            gatt = runCatching {
                // Serialize only the instant GATT creation. Discovery and
                // authentication run concurrently with the instrument.
                BluetoothOperationGate.withConnectionStart {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
                    } else {
                        device.connectGatt(context, false, callback)
                    }
                }
            }.getOrElse {
                continuation.resumeWith(Result.failure(it))
                null
            }
            continuation.invokeOnCancellation { runCatching { gatt?.close() } }
            }
        }
    } catch (_: TimeoutCancellationException) {
        throw BikeLockGattException("GATT_CONNECT_TIMEOUT", "连接车锁超时，请确认车辆在附近")
    }

    class Session internal constructor(
        private val gatt: BluetoothGatt,
        private val writeCharacteristic: BluetoothGattCharacteristic
    ) {
        internal val notifications = Channel<ByteArray>(Channel.BUFFERED)
        internal var pendingNotificationContinuation: CancellableContinuation<Session>? = null
        private var pendingWrite: CancellableContinuation<Boolean>? = null
        private var pendingMtu: CancellableContinuation<Int>? = null
        private var pendingServiceDiscovery: CancellableContinuation<Boolean>? = null
        private var pendingCharacteristicConfig: CancellableContinuation<Boolean>? = null
        @Volatile
        var isConnected: Boolean = true
            private set
        var onDisconnected: ((String) -> Unit)? = null
        var onNotification: ((ByteArray) -> Unit)? = null

        /**
         * 按特征分流的原始通知回调（UUID + 字节）。
         *
         * OTA（NS-IUS）用它在 CC 特征上收 ack；车锁业务帧仍走 [notifications]/[onNotification]，
         * 两边互不污染——[dispatchNotification] 只把 NUS 特征的通知喂给旧通道。
         */
        var onCharacteristicNotification: ((java.util.UUID, ByteArray) -> Unit)? = null
        private var closed = false

        /** 服务列表缓存（连接时已 discoverServices，一般无需二次发现）。 */
        fun findService(uuidPrefix: String): BluetoothGattService? = runCatching {
            gatt.services.orEmpty().firstOrNull { service ->
                service.uuid.toString().replace("-", "").startsWith(uuidPrefix, ignoreCase = true)
            }
        }.getOrNull()

        /** 连接建立后再次发现服务（OTA 需要找 NS-IUS 服务时用；等待 onServicesDiscovered）。 */
        @SuppressLint("MissingPermission")
        suspend fun rediscoverServices(timeoutMillis: Long = 4_000L): Boolean = withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine { continuation ->
                synchronized(this) { pendingServiceDiscovery = continuation }
                val started = runCatching { gatt.discoverServices() }.getOrDefault(false)
                if (!started) {
                    synchronized(this) { if (pendingServiceDiscovery === continuation) pendingServiceDiscovery = null }
                    if (continuation.isActive) continuation.resume(false)
                }
                continuation.invokeOnCancellation {
                    synchronized(this) { if (pendingServiceDiscovery === continuation) pendingServiceDiscovery = null }
                }
            }
        } ?: false

        /** 请求 MTU 并返回实际协商值；失败/超时返回 -1（OTA 会据此直接失败，不偷偷拆包）。 */
        @SuppressLint("MissingPermission")
        suspend fun requestMtu(target: Int, timeoutMillis: Long = 3_000L): Int = withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine { continuation ->
                synchronized(this) { pendingMtu = continuation }
                val started = runCatching { gatt.requestMtu(target) }.getOrDefault(false)
                if (!started) {
                    synchronized(this) { if (pendingMtu === continuation) pendingMtu = null }
                    if (continuation.isActive) continuation.resume(-1)
                }
                continuation.invokeOnCancellation {
                    synchronized(this) { if (pendingMtu === continuation) pendingMtu = null }
                }
            }
        } ?: -1

        /**
         * 在任意特征上写一帧（OTA 的 CC/RC 用）。
         *
         * - `WRITE_TYPE_DEFAULT`：等 `onCharacteristicWrite`，与业务写共用 [pendingWrite] 槽位；
         * - `WRITE_TYPE_NO_RESPONSE`：API 调用即完成（RC 的节流由调用方负责）。
         */
        @SuppressLint("MissingPermission")
        suspend fun writeRaw(
            characteristic: BluetoothGattCharacteristic,
            bytes: ByteArray,
            writeType: Int,
            timeoutMillis: Long = 2_000L,
        ): Boolean = withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine { continuation ->
                synchronized(this) {
                    if (closed || !isConnected) {
                        continuation.resume(false)
                        return@suspendCancellableCoroutine
                    }
                    val awaitingCallback = writeType == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    if (awaitingCallback && pendingWrite != null) {
                        continuation.resume(false)
                        return@suspendCancellableCoroutine
                    }
                    if (awaitingCallback) pendingWrite = continuation
                    val payload = bytes.copyOf()
                    val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeCharacteristic(characteristic, payload, writeType) == BluetoothGatt.GATT_SUCCESS
                    } else {
                        characteristic.writeType = writeType
                        characteristic.value = payload
                        gatt.writeCharacteristic(characteristic)
                    }
                    if (!started) {
                        if (awaitingCallback) pendingWrite = null
                        continuation.resume(false)
                    } else if (!awaitingCallback) {
                        if (continuation.isActive) continuation.resume(true)
                    }
                }
                continuation.invokeOnCancellation {
                    synchronized(this) { if (pendingWrite === continuation) pendingWrite = null }
                }
            }
        } ?: false

        /** 在任意特征上打开 notify（写 CCCD 并等 `onDescriptorWrite`）。 */
        @SuppressLint("MissingPermission")
        suspend fun enableNotifications(
            characteristic: BluetoothGattCharacteristic,
            timeoutMillis: Long = 3_000L,
        ): Boolean {
            if (!runCatching { gatt.setCharacteristicNotification(characteristic, true) }.getOrDefault(false)) {
                return false
            }
            val descriptor = characteristic.getDescriptor(CLIENT_CONFIG_UUID) ?: return true
            return withTimeoutOrNull(timeoutMillis) {
                suspendCancellableCoroutine { continuation ->
                    synchronized(this) { pendingCharacteristicConfig = continuation }
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    // 用旧版 Boolean 重载：它在所有 API 上可用，且和 onDescriptorWrite 回调语义一致。
                    val started = gatt.writeDescriptor(descriptor)
                    if (!started) {
                        synchronized(this) { if (pendingCharacteristicConfig === continuation) pendingCharacteristicConfig = null }
                        if (continuation.isActive) continuation.resume(false)
                    }
                    continuation.invokeOnCancellation {
                        synchronized(this) { if (pendingCharacteristicConfig === continuation) pendingCharacteristicConfig = null }
                    }
                }
            } ?: false
        }

        internal fun completeMtu(mtu: Int, success: Boolean) {
            synchronized(this) {
                val continuation = pendingMtu
                pendingMtu = null
                if (continuation?.isActive == true) continuation.resume(if (success) mtu else -1)
            }
        }

        internal fun completeServiceDiscovery(success: Boolean) {
            synchronized(this) {
                val continuation = pendingServiceDiscovery
                pendingServiceDiscovery = null
                if (continuation?.isActive == true) continuation.resume(success)
            }
        }

        internal fun completeCharacteristicConfig(success: Boolean) {
            synchronized(this) {
                val continuation = pendingCharacteristicConfig
                pendingCharacteristicConfig = null
                if (continuation?.isActive == true) continuation.resume(success)
            }
        }

        @SuppressLint("MissingPermission")
        suspend fun write(bytes: ByteArray): Boolean = withTimeoutOrNull(2_000L) {
            suspendCancellableCoroutine { continuation ->
                synchronized(this) {
                    if (closed || !isConnected || pendingWrite != null) {
                        continuation.resume(false)
                        return@suspendCancellableCoroutine
                    }
                    val writeWithoutResponse =
                        writeCharacteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
                    writeCharacteristic.writeType = if (writeWithoutResponse) {
                        BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    } else {
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    }
                    writeCharacteristic.value = bytes.copyOf()
                    // Write-without-response completes at the Android API call. Some
                    // stacks still emit onCharacteristicWrite afterwards; do not leave
                    // a pending continuation for that optional callback to resume.
                    if (!writeWithoutResponse) {
                        pendingWrite = continuation
                    }
                    if (!gatt.writeCharacteristic(writeCharacteristic)) {
                        if (!writeWithoutResponse) pendingWrite = null
                        continuation.resume(false)
                    } else if (writeWithoutResponse) {
                        if (continuation.isActive) continuation.resume(true)
                    }
                }
                continuation.invokeOnCancellation {
                    synchronized(this) { if (pendingWrite === continuation) pendingWrite = null }
                }
            }
        } ?: false

        internal fun completeWrite(success: Boolean) {
            synchronized(this) {
                val continuation = pendingWrite
                pendingWrite = null
                if (continuation?.isActive == true) continuation.resume(success)
            }
        }

        internal fun markDisconnected(status: Int) {
            if (closed || !isConnected) return
            isConnected = false
            synchronized(this) {
                val continuation = pendingWrite
                pendingWrite = null
                if (continuation?.isActive == true) continuation.resume(false)
                pendingMtu?.let { if (it.isActive) it.resume(-1) }
                pendingMtu = null
                pendingServiceDiscovery?.let { if (it.isActive) it.resume(false) }
                pendingServiceDiscovery = null
                pendingCharacteristicConfig?.let { if (it.isActive) it.resume(false) }
                pendingCharacteristicConfig = null
            }
            val code = if (status == BluetoothGatt.GATT_SUCCESS) "GATT_DISCONNECTED" else "GATT_$status"
            onDisconnected?.invoke(code)
        }

        internal fun dispatchNotification(characteristicUuid: java.util.UUID, bytes: ByteArray) {
            if (closed) return
            // 只有车锁业务（NUS）特征的通知才进入旧通道；OTA 的 NS-IUS 通知走
            // onCharacteristicNotification，避免 DFU ack 污染业务帧解析。
            if (characteristicUuid == NUS_NOTIFY_UUID) {
                notifications.trySend(bytes)
                onNotification?.invoke(bytes)
            }
            onCharacteristicNotification?.invoke(characteristicUuid, bytes)
        }

        suspend fun receive(timeoutMillis: Long = 1_000L): ByteArray? = withTimeoutOrNull(timeoutMillis) {
            notifications.receiveCatching().getOrNull()
        }

        @SuppressLint("MissingPermission")
        fun close() {
            if (closed) return
            closed = true
            isConnected = false
            onDisconnected = null
            onNotification = null
            onCharacteristicNotification = null
            notifications.close()
            synchronized(this) {
                val continuation = pendingWrite
                pendingWrite = null
                if (continuation?.isActive == true) continuation.resume(false)
                pendingMtu?.let { if (it.isActive) it.resume(-1) }
                pendingMtu = null
                pendingServiceDiscovery?.let { if (it.isActive) it.resume(false) }
                pendingServiceDiscovery = null
                pendingCharacteristicConfig?.let { if (it.isActive) it.resume(false) }
                pendingCharacteristicConfig = null
            }
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
    }

    private companion object {
        fun gattFailureReason(status: Int): String = when (status) {
            BluetoothGatt.GATT_SUCCESS -> "车锁蓝牙连接已断开"
            8 -> "车锁超出蓝牙范围或连接超时"
            19 -> "车锁主动结束了蓝牙连接"
            22 -> "本次蓝牙连接被系统终止"
            133 -> "Android 蓝牙通信状态异常，正在重新建立连接"
            else -> "车锁蓝牙连接失败"
        }

        fun refreshGattCache(gatt: BluetoothGatt): Boolean = runCatching {
            val method = gatt.javaClass.getMethod("refresh")
            method.invoke(gatt) as? Boolean ?: false
        }.getOrDefault(false)
    }
}
