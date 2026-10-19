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
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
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
        val seen = HashSet<String>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device
                val name = runCatching { result.scanRecord?.deviceName ?: device.name ?: device.address }.getOrDefault(device.address)
                val serviceMatched = result.scanRecord?.serviceUuids?.any { it.uuid == java.util.UUID.fromString(BikeLockProtocol.SERVICE_UUID) } == true
                val profile = BikeLockProtocol.profileFor(name, serviceMatched)
                if (profile != BikeLockProfile.UNSUPPORTED && seen.add(device.address)) {
                    trySend(BikeLockDevice(device.address, name, profile))
                }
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
                    val pending = session?.pendingNotificationContinuation
                    session?.pendingNotificationContinuation = null
                    if (pending?.isActive == true) {
                        if (status == BluetoothGatt.GATT_SUCCESS) pending.resume(session!!)
                        else pending.resumeWith(
                            Result.failure(BikeLockGattException("NOTIFICATION_$status", "配置车锁数据通知失败"))
                        )
                    }
                }

                override fun onCharacteristicWrite(gattValue: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                    session?.completeWrite(status == BluetoothGatt.GATT_SUCCESS)
                }

                override fun onCharacteristicChanged(gattValue: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                    session?.dispatchNotification(characteristic.value.copyOf())
                }

                // Android 13+ dispatches notifications through this overload. Keep the
                // legacy overload above for older devices and OEM Bluetooth stacks.
                override fun onCharacteristicChanged(
                    gattValue: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray
                ) {
                    session?.dispatchNotification(value.copyOf())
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
        @Volatile
        var isConnected: Boolean = true
            private set
        var onDisconnected: ((String) -> Unit)? = null
        var onNotification: ((ByteArray) -> Unit)? = null
        private var closed = false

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
            }
            val code = if (status == BluetoothGatt.GATT_SUCCESS) "GATT_DISCONNECTED" else "GATT_$status"
            onDisconnected?.invoke(code)
        }

        internal fun dispatchNotification(bytes: ByteArray) {
            if (closed) return
            notifications.trySend(bytes)
            onNotification?.invoke(bytes)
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
            notifications.close()
            synchronized(this) {
                val continuation = pendingWrite
                pendingWrite = null
                if (continuation?.isActive == true) continuation.resume(false)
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
