/**
 * BLE RSSI proximity ranking for the pairing sheet.
 *
 * Absolute meters are deliberately not shown: a single BLE RSSI cannot provide
 * reliable absolute distance. The product only needs nearby locks to be
 * clearly ordered relative to the strongest one.
 *
 * Pipeline:
 * 1. keep a short per-address sample window;
 * 2. reject outliers with MAD, then compute a trimmed mean;
 * 3. smooth with a 1-D adaptive Kalman filter (measurement noise from MAD);
 * 4. map the dB gap to the strongest device onto 5 signal bars and four
 *    relative labels (最近 / 近 / 中 / 远).
 */
package com.gtapp.gtmap.device.bikelock.pairing

import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class BikeLockSignalPresentation(
    val bars: Int,
    val distanceLabel: String,
)

internal class BikeLockProximityTracker(
    private val nowProvider: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private data class State(
        var estimate: Float,
        var variance: Float,
        var lastSeenAt: Long,
        val samples: ArrayDeque<Int>,
    )

    private val states = mutableMapOf<String, State>()

    fun clear() = states.clear()

    fun observe(address: String, rssi: Int): Int {
        val key = address.uppercase()
        val now = nowProvider()
        val state = states[key]
        if (state == null || now - state.lastSeenAt > SAMPLE_RESET_MS) {
            states[key] = State(
                estimate = rssi.toFloat(),
                variance = INITIAL_VARIANCE,
                lastSeenAt = now,
                samples = ArrayDeque<Int>(MAX_SAMPLES).apply { addLast(rssi) },
            )
            return rssi
        }

        state.lastSeenAt = now
        state.samples.addLast(rssi)
        while (state.samples.size > MAX_SAMPLES) state.samples.removeFirst()

        val sorted = state.samples.sorted()
        val median = sorted[sorted.size / 2]
        val deviations = sorted.map { abs(it - median) }.sorted()
        val mad = deviations[deviations.size / 2].toFloat()
        val threshold = max(MIN_OUTLIER_DB, 3f * mad)
        val inliers = sorted.filter { abs(it - median) <= threshold }
        val measured = if (inliers.isEmpty()) median.toFloat() else inliers.average().toFloat()

        // Adaptive 1-D Kalman update. Measurement noise grows with MAD;
        // process noise controls how quickly a real RSSI move is followed.
        val measurementNoise = min(MAX_MEASUREMENT_NOISE, max(MIN_MEASUREMENT_NOISE, 1.4826f * mad))
        val predictedVariance = state.variance + PROCESS_NOISE
        val gain = predictedVariance / (predictedVariance + measurementNoise)
        state.estimate += gain * (measured - state.estimate)
        state.variance = (1f - gain) * predictedVariance
        return state.estimate.roundToInt()
    }

    companion object {
        private const val MAX_SAMPLES = 12
        private const val SAMPLE_RESET_MS = 3_000L
        private const val MIN_OUTLIER_DB = 6f
        private const val PROCESS_NOISE = 2f
        private const val INITIAL_VARIANCE = 16f
        private const val MIN_MEASUREMENT_NOISE = 4f
        private const val MAX_MEASUREMENT_NOISE = 25f

        /**
         * Relative gap to the strongest device:
         * 0..2 dB => 5 bars, 3..5 => 4, 6..8 => 3, 9..11 => 2, >=12 => 1.
         */
        fun signalBars(rssi: Int?, strongestRssi: Int?): Int {
            if (rssi == null || strongestRssi == null) return 0
            val delta = max(0, strongestRssi - rssi)
            return when {
                delta <= 2 -> 5
                delta <= 5 -> 4
                delta <= 8 -> 3
                delta <= 11 -> 2
                else -> 1
            }
        }

        fun presentation(rssi: Int?, strongestRssi: Int?): BikeLockSignalPresentation {
            val bars = signalBars(rssi, strongestRssi)
            return BikeLockSignalPresentation(
                bars = bars,
                distanceLabel = when (bars) {
                    5 -> "最近"
                    4 -> "近"
                    3 -> "中"
                    2, 1 -> "远"
                    else -> "扫描中"
                },
            )
        }
    }
}
