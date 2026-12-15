/**
 * BLE RSSI proximity ranking for the pairing sheet.
 *
 * A single BLE RSSI cannot provide reliable absolute distance. To avoid the
 * "only one far device is therefore the strongest => full bars / nearest"
 * failure, bars use an absolute RSSI ceiling plus a relative penalty.
 *
 * Pipeline:
 * 1. keep a short per-address sample window;
 * 2. reject outliers with MAD, then compute a trimmed mean;
 * 3. smooth with a 1-D adaptive Kalman filter (measurement noise from MAD);
 * 4. map absolute RSSI to a ceiling, subtract the dB gap to the strongest
 *    device, and derive approximate distance labels capped at 20 m.
 */
package com.gtapp.gtmap.device.bikelock.pairing

import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

internal data class BikeLockSignalPresentation(
    val bars: Int,
    val distanceLabel: String,
    val estimatedMeters: Double,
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
        private const val MAX_SAMPLES = 20
        private const val SAMPLE_RESET_MS = 3_000L
        private const val MIN_OUTLIER_DB = 6f
        private const val PROCESS_NOISE = 2f
        private const val INITIAL_VARIANCE = 16f
        private const val MIN_MEASUREMENT_NOISE = 4f
        private const val MAX_MEASUREMENT_NOISE = 25f

        private const val DEFAULT_TX_POWER_DBM = -59.0
        private const val PATH_LOSS_EXPONENT = 2.0
        const val MAX_DISTANCE_METERS = 20.0

        /**
         * Absolute RSSI ceiling so a far device cannot be shown as full bars
         * just because it is the only/strongest result in the list.
         */
        fun absoluteBars(rssi: Int): Int = when {
            rssi >= -60 -> 5
            rssi >= -67 -> 4
            rssi >= -75 -> 3
            rssi >= -85 -> 2
            else -> 1
        }

        /**
         * Confirmed relative bands: 0..2 dB => 5, 3..5 => 4, 6..8 => 3,
         * 9..11 => 2, >=12 => 1. The relative result is capped by the
         * absolute RSSI ceiling, then a relative penalty is applied.
         */
        fun signalBars(rssi: Int?, strongestRssi: Int?): Int {
            if (rssi == null || strongestRssi == null) return 0
            val ceiling = absoluteBars(rssi)
            val delta = max(0, strongestRssi - rssi)
            val penalty = when {
                delta <= 2 -> 0
                delta <= 5 -> 1
                delta <= 8 -> 2
                delta <= 11 -> 3
                else -> 4
            }
            return (ceiling - penalty).coerceIn(1, ceiling)
        }

        fun estimatedDistanceMeters(rssi: Int, txPower: Int?): Double {
            val reference = txPower?.toDouble()?.takeIf { it in -100.0..-30.0 } ?: DEFAULT_TX_POWER_DBM
            val meters = 10.0.pow((reference - rssi) / (10.0 * PATH_LOSS_EXPONENT))
            return meters.coerceIn(0.05, MAX_DISTANCE_METERS)
        }

        fun distanceLabel(meters: Double): String = when {
            meters < 1.0 -> "<1米"
            meters < 2.0 -> "<2米"
            meters < 3.0 -> "<3米"
            meters >= MAX_DISTANCE_METERS -> "最大20米"
            else -> "约 ${meters.roundToInt().coerceIn(4, 20)}米"
        }

        fun presentation(
            rssi: Int?,
            txPower: Int?,
            strongestRssi: Int?,
        ): BikeLockSignalPresentation {
            if (rssi == null) {
                return BikeLockSignalPresentation(bars = 0, distanceLabel = "扫描中", estimatedMeters = 0.0)
            }
            val meters = estimatedDistanceMeters(rssi, txPower)
            return BikeLockSignalPresentation(
                bars = signalBars(rssi, strongestRssi),
                distanceLabel = distanceLabel(meters),
                estimatedMeters = meters,
            )
        }
    }
}
