/**
 * 车控按钮振动反馈。
 *
 * 边界：厂商车锁页公共交互；不含设备协议。
 *
 * 约定：1 下 = 上电类动作；2 下 = 开锁/断电；3 下 = 锁车。
 */
package com.gtapp.gtmap.garage.vehicle.bikelock

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** 单次震动时长与间隔（毫秒）。 */
private const val PULSE_ON_MILLIS = 60L
private const val PULSE_OFF_MILLIS = 80L

/** 按次数震动：1 下 / 2 下 / 3 下。 */
internal fun Context.performTapVibration(pulses: Int) {
    if (pulses <= 0) return
    val timings = LongArray(pulses * 2).also { pattern ->
        for (index in pattern.indices) {
            pattern[index] = when {
                index == 0 -> 0L
                index % 2 == 1 -> PULSE_ON_MILLIS
                else -> PULSE_OFF_MILLIS
            }
        }
    }
    runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(timings, -1)
        }
    }
}

/** 组合内可直接调用的震动回调：(1..3) 下。 */
@Composable
internal fun rememberTapVibration(): (Int) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { pulses: Int -> context.performTapVibration(pulses) }
    }
}
