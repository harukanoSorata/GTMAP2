package com.gtapp.gtmap.device.bikelock.connection.internal
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import com.gtapp.gtmap.core.GtLog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import com.gtapp.gtmap.device.bikelock.connection.*

private const val IDENTITY_TAG = "BikeLockTarget"

internal fun BikeLockCoordinator.scheduleIdentityRefresh(address: String, persistLegacy: Boolean = legacyPersistenceEnabled) {
    identityRefreshJob?.cancel()
    identityRefreshJob = scope.launch {
        identityRetryDelaysMs.forEach { delayMillis ->
            delay(delayMillis)
            val active = _state.value.activeDevice
            if (!_state.value.isReady || active?.address?.equals(address, ignoreCase = true) != true) return@launch
            if (active.hasConfirmedIdentity()) return@launch

            _state.value = _state.value.copy(isRefreshingIdentity = true, error = null)
            val refreshed = refreshActiveDeviceIdentityInternal(persistLegacy)
            _state.value = _state.value.copy(isRefreshingIdentity = false)
            if (refreshed) return@launch
        }
    }
}

internal suspend fun BikeLockCoordinator.ensureBonded(device: BluetoothDevice): Boolean {
    if (device.bondState == BluetoothDevice.BOND_BONDED) return true
    return suspendCancellableCoroutine { continuation ->
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                val changed = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                if (changed?.address != device.address) return
                val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                if (state == BluetoothDevice.BOND_BONDED || state == BluetoothDevice.BOND_NONE) {
                    runCatching { context.unregisterReceiver(this) }
                    if (continuation.isActive) continuation.resume(state == BluetoothDevice.BOND_BONDED)
                }
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            if (!device.createBond()) {
                context.unregisterReceiver(receiver)
                continuation.resume(false)
            }
        }.onFailure {
            runCatching { context.unregisterReceiver(receiver) }
            continuation.resume(false)
        }
        continuation.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
    }
}

internal fun BikeLockCoordinator.savedDevices(): List<BikeLockSavedDevice> {
    return if (legacyPersistenceEnabled) store.load() else _state.value.savedDevices
}

internal fun BikeLockCoordinator.savedDevicesByAddress(): Map<String, BikeLockSavedDevice> {
    return savedDevices().associateBy { it.address.uppercase() }
}

internal fun BikeLockCoordinator.isSystemBonded(address: String): Boolean {
    return runCatching {
        context.getSystemService(android.bluetooth.BluetoothManager::class.java)
            ?.adapter
            ?.getRemoteDevice(address)
            ?.bondState == BluetoothDevice.BOND_BONDED
    }.getOrDefault(false)
}

internal fun BikeLockCoordinator.controlFrameForActiveVehicle(command: Int, payload: ByteArray): ByteArray {
    val brand = _state.value.activeDevice?.vehicleBrand?.trim()?.uppercase()
    return if (brand == "BN" || brand == "WS") {
        BikeLockProtocol.shortControlFrame(command, payload)
    } else {
        BikeLockProtocol.controlFrame(command, payload)
    }
}

internal fun BikeLockCoordinator.normalize(device: BikeLockDevice): BikeLockDevice {
    val stored = savedDevicesByAddress()[device.address.uppercase()]
    return if (stored == null) device else device.copy(name = stored.name, profile = stored.profile)
}

internal suspend fun BikeLockCoordinator.connectGattFast(
    device: BluetoothDevice,
    reconnecting: Boolean = false
): BikeLockGattClient.Session {
    var lastError: Throwable? = null
    val maxAttempts = if (reconnecting) 1 else 2
    val timeoutMillis = if (reconnecting) RECONNECT_GATT_TIMEOUT_MS else 4_000L
    repeat(maxAttempts) { attempt ->
        try {
            return client.connect(device, timeoutMillis)
        } catch (error: Throwable) {
            lastError = error
            val code = (error as? BikeLockGattException)?.errorCode
            val transient = code in setOf("GATT_133", "GATT_8", "GATT_19", "GATT_22")
            if (!transient || attempt == maxAttempts - 1) throw error
            delay(250L)
        }
    }
    throw lastError ?: BikeLockGattException("GATT_CONNECT_FAILED", "无法建立车锁蓝牙连接")
}

