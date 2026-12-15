/**
 * 车锁配对底部弹层 UI。
 *
 * 边界：车锁设备域；禁止与仪表/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.bikelock.pairing

import android.annotation.SuppressLint
import android.app.Dialog
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.gtapp.gtmap.R
import com.gtapp.gtmap.SettingsStore
import com.gtapp.gtmap.device.bikelock.connection.BikeLockDevice
import com.gtapp.gtmap.device.bikelock.connection.BikeLockSavedDevice
import com.gtapp.gtmap.device.bikelock.connection.internal.BikeLockGattClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val SCAN_WINDOW_MS = 5_000L
private const val SCAN_PAUSE_MS = 8_000L

/**
 * The original BLE app's add-vehicle flow is a bottom sheet that scans first and then
 * delegates the actual confirmation to Android through BluetoothDevice.createBond().
 * Keeping that boundary here avoids mixing the add flow with the GATT authentication client.
 */
class BikeLockPairingBottomSheet(
    context: Context,
    private val onBonded: (BikeLockDevice) -> Unit
) : Dialog(context) {
    private val scanClient = BikeLockGattClient(context.applicationContext)
    private val pairingAdapter = BikeLockPairingAdapter()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var scanJob: Job? = null
    private var scanning = false
    private var receiverRegistered = false
    private var selectedAddress: String? = null
    private val devices = linkedMapOf<String, BikeLockDevice>()
    private val proximity = BikeLockProximityTracker()
    private val darkMode = SettingsStore.isDarkModeEnabled(context)
    private val primaryColor = Color.rgb(0, 102, 255)
    private val sheetColor = if (darkMode) Color.rgb(26, 28, 32) else Color.WHITE
    // Match the garage and add-device surfaces exactly in both themes.
    private val cardColor = if (darkMode) Color.rgb(32, 34, 38) else Color.WHITE
    private val titleColor = if (darkMode) Color.WHITE else Color.rgb(17, 24, 39)
    private val secondaryColor = if (darkMode) Color.rgb(156, 163, 175) else Color.rgb(107, 114, 128)
    private val inactiveBarColor = if (darkMode) Color.rgb(75, 85, 99) else Color.rgb(209, 213, 219)

    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var listContainer: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var scanButton: TextView

    private val bondReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            val device = intent.bluetoothDeviceExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
            if (!device.address.equals(selectedAddress, ignoreCase = true)) return

            when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                BluetoothDevice.BOND_BONDING -> {
                    context?.getString(R.string.bike_lock_pairing_in_progress, displayName(device.address))?.let { statusText.text = it }
                    renderDevices()
                }

                BluetoothDevice.BOND_BONDED -> {
                    val selected = devices[device.address.uppercase()]
                        ?: pairingAdapter.supportedSystemDevice(device, assumeBikeLock = true)
                    selectedAddress = null
                    stopScan()
                    if (selected != null) {
                        onBonded(selected)
                        dismiss()
                    } else {
                        statusText.text = "系统配对成功，但无法读取设备信息，请点击重新扫描。"
                        renderDevices()
                    }
                }

                BluetoothDevice.BOND_NONE -> {
                    selectedAddress = null
                    statusText.text = "系统配对未完成，请让车锁保持配对模式后重试。"
                    renderDevices()
                }
            }
        }
    }

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(createContentView(context))
        setCanceledOnTouchOutside(true)
        setOnDismissListener {
            stopScan()
            unregisterBondReceiver()
            scope.cancel()
        }
    }

    override fun onStart() {
        super.onStart()
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.38f)
            setWindowAnimations(R.style.GTMAP_BottomSheetAnimation)
            navigationBarColor = sheetColor
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                isNavigationBarContrastEnforced = false
                navigationBarDividerColor = sheetColor
            }
            val targetHeight = (context.resources.displayMetrics.heightPixels * 0.68f).toInt()
            attributes = attributes.apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = targetHeight
            }
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, targetHeight)
        }
        registerBondReceiver()
        startScan()
    }

    override fun onStop() {
        stopScan()
        unregisterBondReceiver()
        super.onStop()
    }

    private fun createContentView(context: Context): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(11), dp(18), dp(22))
            clipChildren = false
            clipToPadding = false
            background = topRounded(sheetColor, 28f)
        }

        val handle = View(context).apply {
            background = rounded(if (darkMode) Color.rgb(74, 74, 74) else Color.rgb(209, 213, 219), 4f)
        }
        root.addView(handle, LinearLayout.LayoutParams(dp(44), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(18)
        })

        val title = TextView(context).apply {
            text = "配对蓝牙车锁"
            setTextColor(titleColor)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(title, matchWrap().apply { bottomMargin = dp(7) })

        statusText = TextView(context).apply {
            text = "正在准备扫描..."
            setTextColor(secondaryColor)
            textSize = 14f
        }
        root.addView(statusText, matchWrap().apply { bottomMargin = dp(12) })

        progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(primaryColor)
        }
        root.addView(progress, matchWrap().apply { height = dp(3); bottomMargin = dp(14) })

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
        }
        listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(8))
        }
        scroll.addView(listContainer, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(scroll, matchWrap().apply { height = 0; weight = 1f })

        emptyText = TextView(context).apply {
            text = "请让设备进入配对模式。"
            setTextColor(secondaryColor)
            textSize = 14f
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(emptyText, matchWrap().apply { topMargin = dp(12); bottomMargin = dp(12) })

        scanButton = TextView(context).apply {
            text = "停止扫描"
            gravity = Gravity.CENTER
            setTextColor(primaryColor)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(cardColor, 18f)
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            stateListAnimator = null
            elevation = if (darkMode) 0f else dp(1).toFloat()
            setOnClickListener {
                if (scanning) stopScan() else startScan()
            }
        }
        root.addView(scanButton, matchWrap().apply {
            height = dp(58)
            topMargin = dp(12)
        })
        return root
    }

    private fun startScan() {
        if (scanning) return
        scanning = true
        selectedAddress = null
        devices.clear()
        proximity.clear()
        renderDevices()
        statusText.text = "正在扫描附近的蓝牙车锁..."
        progress.visibility = View.VISIBLE
        scanButton.text = "停止扫描"
        scanJob?.cancel()
        scanJob = scope.launch {
            while (isActive && scanning) {
                runCatching {
                    scanClient.scan(timeoutMillis = SCAN_WINDOW_MS).collect { device ->
                        val rssi = device.rssi ?: return@collect
                        val smoothed = proximity.observe(device.address, rssi)
                        val distance = BikeLockProximityTracker.estimatedDistanceMeters(
                            smoothed,
                            device.txPower,
                        )
                        com.gtapp.gtmap.core.GtLog.i(
                            "BikeLockPairing",
                            "device=${device.address} rawRssi=$rssi smoothed=$smoothed " +
                                "distance=${"%.1f".format(distance)}m"
                        )
                        devices[device.address.uppercase()] = device.copy(rssi = smoothed)
                        renderDevices()
                    }
                }.onFailure { error ->
                    if (scanning) statusText.text = error.message ?: "蓝牙扫描失败，等待自动重试。"
                }
                if (!scanning) break
                // Duty-cycle the radio: a short scan window followed by a
                // longer idle gap avoids continuous-scan throttling/killing.
                statusText.text = if (devices.isEmpty()) {
                    "等待下次自动刷新..."
                } else {
                    "扫描间隔中，稍后自动刷新..."
                }
                progress.visibility = View.GONE
                delay(SCAN_PAUSE_MS)
                if (!scanning) break
                statusText.text = "正在扫描附近的蓝牙车锁..."
                progress.visibility = View.VISIBLE
            }
        }
    }

    private fun stopScan() {
        scanning = false
        scanJob?.cancel()
        scanJob = null
        if (::progress.isInitialized) progress.visibility = View.GONE
        if (::scanButton.isInitialized) scanButton.text = "重新扫描"
    }

    @SuppressLint("MissingPermission")
    private fun pair(device: BikeLockDevice) {
        if (pairingAdapter.productState.value.savedDevices.any {
                it.address.equals(device.address, ignoreCase = true)
            }) {
            context?.getString(R.string.bike_lock_already_in_garage, device.name)?.let { statusText.text = it }
            return
        }
        val bluetoothDevice = runCatching {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(device.address)
        }.getOrNull()
        if (bluetoothDevice == null) {
            context?.getString(R.string.bike_lock_device_unavailable)?.let { statusText.text = it }
            return
        }
        if (bluetoothDevice.bondState == BluetoothDevice.BOND_BONDED) {
            selectedAddress = device.address
            onBonded(device)
            dismiss()
            return
        }

        selectedAddress = device.address
        val started = runCatching { bluetoothDevice.createBond() }.getOrDefault(false)
        if (started || bluetoothDevice.bondState == BluetoothDevice.BOND_BONDING) {
            statusText.text = "正在请求系统配对，请在系统提示中确认。"
            renderDevices()
        } else {
            selectedAddress = null
            statusText.text = "无法发起配对，请让车锁保持配对模式后重试。"
            renderDevices()
        }
    }

    private fun renderDevices() {
        if (!::listContainer.isInitialized) return
        listContainer.removeAllViews()
        emptyText.visibility = if (devices.isEmpty()) View.VISIBLE else View.GONE
        val ranked = devices.values.sortedWith(
            compareByDescending<BikeLockDevice> { it.rssi ?: Int.MIN_VALUE }
                .thenBy { it.name.lowercase() }
        )
        val strongestRssi = ranked.firstOrNull { it.rssi != null }?.rssi
        ranked.forEach { device ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18), dp(16), dp(18), dp(16))
                background = rounded(cardColor, 18f)
                elevation = if (darkMode) 0f else dp(1).toFloat()
                setOnClickListener { pair(device) }
            }
            val icon = ImageView(context).apply {
                setImageResource(R.drawable.ic_pairing_bluetooth)
                setColorFilter(primaryColor)
                contentDescription = "蓝牙设备"
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(30), dp(30)).apply {
                marginEnd = dp(16)
            })
            val textColumn = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
            val name = TextView(context).apply {
                text = device.name
                setTextColor(titleColor)
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
            }
            val address = TextView(context).apply {
                val rssiSuffix = device.rssi?.let { "  $it dBm" }.orEmpty()
                text = "${device.address}$rssiSuffix"
                setTextColor(secondaryColor)
                textSize = 13f
            }
            val state = TextView(context).apply {
                text = when {
                    selectedAddress.equals(device.address, ignoreCase = true) -> "正在请求系统配对..."
                    pairingAdapter.productState.value.savedDevices.any {
                        it.address.equals(device.address, ignoreCase = true)
                    } -> "已在车库"
                    else -> "点击开始配对"
                }
                setTextColor(
                    if (pairingAdapter.productState.value.savedDevices.any {
                            it.address.equals(device.address, ignoreCase = true)
                        }
                    ) secondaryColor else primaryColor
                )
                textSize = 13f
            }
            textColumn.addView(name, matchWrap())
            textColumn.addView(address, matchWrap().apply { topMargin = dp(4) })
            textColumn.addView(state, matchWrap().apply { topMargin = dp(8) })
            row.addView(textColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val signal = BikeLockProximityTracker.presentation(
                rssi = device.rssi,
                txPower = device.txPower,
                strongestRssi = strongestRssi,
            )
            val signalColumn = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }
            val barsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.BOTTOM
            }
            for (index in 0 until 5) {
                val active = index < signal.bars
                val bar = View(context).apply {
                    background = rounded(if (active) primaryColor else inactiveBarColor, 2f)
                }
                barsRow.addView(bar, LinearLayout.LayoutParams(dp(4), dp(6 + index * 3)).apply {
                    marginStart = if (index == 0) 0 else dp(2)
                })
            }
            signalColumn.addView(barsRow, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.END })
            val distance = TextView(context).apply {
                text = signal.distanceLabel
                setTextColor(if (signal.bars >= 4) primaryColor else secondaryColor)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
            }
            signalColumn.addView(distance, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.END
                topMargin = dp(6)
            })
            row.addView(signalColumn, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(12)
                gravity = Gravity.CENTER_VERTICAL
            })
            listContainer.addView(row, matchWrap().apply { bottomMargin = dp(14) })
        }
    }

    private fun registerBondReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.registerReceiver(context, bondReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(bondReceiver, filter)
            }
            receiverRegistered = true
        }
    }

    private fun unregisterBondReceiver() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(bondReceiver) }
        receiverRegistered = false
    }

    private fun displayName(address: String): String = devices[address.uppercase()]?.name ?: address

    private fun Intent.bluetoothDeviceExtra(key: String): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(key, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(key)
        }
    }

    private fun rounded(fill: Int, radius: Float, stroke: Int? = null): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
            stroke?.let { setStroke(dp(1), it) }
        }
    }

    private fun topRounded(fill: Int, radius: Float): GradientDrawable {
        val corner = dp(radius).toFloat()
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadii = floatArrayOf(corner, corner, corner, corner, 0f, 0f, 0f, 0f)
        }
    }

    private fun matchWrap(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private fun dp(value: Float): Int = (value * context.resources.displayMetrics.density).toInt()
}
