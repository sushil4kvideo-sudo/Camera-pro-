package com.hinnka.mycamera.camera

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sign

/**
 * Scene-aware, shadow-priority exposure guidance for Camera2 auto exposure.
 *
 * This controller never takes ownership of sensor ISO/shutter. It produces a small,
 * rate-limited AE compensation bias which is added to the user's own compensation
 * while ADAPTIVE_BALANCED_PRO is selected.
 */
internal class AdaptiveBalancedExposureController(
    private val smoothingAlpha: Double = 0.24,
    private val minimumErrorEv: Double = 0.14,
    private val maximumStepEv: Double = 0.08,
    private val updateIntervalMs: Long = 450L,
) {
    data class Decision(
        val biasEv: Float,
        val p10: Int,
        val p18: Int,
        val p50: Int,
        val p98: Int,
        val shadowPriority: Boolean,
        val timePriorEv: Float,
        val changed: Boolean,
    )

    private var filteredLogLuma: Double? = null
    private var biasEv = 0f
    private var stableDirection = 0
    private var stableFrames = 0
    private var lastUpdateElapsedMs = 0L
    private var contextKey: String? = null

    init {
        require(smoothingAlpha.isFinite() && smoothingAlpha > 0.0 && smoothingAlpha <= 1.0)
        require(minimumErrorEv.isFinite() && minimumErrorEv >= 0.0)
        require(maximumStepEv.isFinite() && maximumStepEv > 0.0)
        require(updateIntervalMs >= 0L)
    }

    fun currentBiasEv(): Float = biasEv

    fun reset() {
        filteredLogLuma = null
        biasEv = 0f
        stableDirection = 0
        stableFrames = 0
        lastUpdateElapsedMs = 0L
        contextKey = null
    }

    fun update(
        histogram: IntArray,
        weightedLuminance: Double,
        nowElapsedMs: Long,
        localHour: Int,
        contextKey: String,
    ): Decision? {
        if (histogram.size < HISTOGRAM_BINS ||
            !weightedLuminance.isFinite() ||
            weightedLuminance <= 0.0
        ) return null

        val total = histogram.take(HISTOGRAM_BINS).sumOf { it.coerceAtLeast(0).toLong() }
        if (total < MIN_SAMPLES) return null

        if (this.contextKey != contextKey) {
            reset()
            this.contextKey = contextKey
        }

        val p10 = percentile(histogram, total, 0.10)
        val p18 = percentile(histogram, total, 0.18)
        val p50 = percentile(histogram, total, 0.50)
        val p98 = percentile(histogram, total, 0.98)
        val measured = weightedLuminance.coerceIn(1.0, 255.0)
        val measuredLog = ln(measured)
        val previous = filteredLogLuma
        val filtered = if (previous == null) {
            measuredLog
        } else {
            // Limit one-sample jumps before applying the temporal low-pass filter.
            val bounded = measuredLog.coerceIn(previous - MAX_INPUT_STEP_LOG, previous + MAX_INPUT_STEP_LOG)
            previous + (bounded - previous) * smoothingAlpha
        }
        filteredLogLuma = filtered

        val timePriorEv = timePrior(localHour)
        val targetLuma = BASE_TARGET_LUMA * 2.0.pow(timePriorEv.toDouble())
        var errorEv = (ln(targetLuma) - filtered) / LN_2
        val shadowPriority = p98 >= HIGH_HIGHLIGHT_PERCENTILE &&
            p18 <= LOW_SHADOW_PERCENTILE &&
            p10 <= VERY_DARK_PERCENTILE

        if (shadowPriority) {
            // Do not darken the entire image just to save a small bright sky region.
            // Permit gentle shadow lift, but heavily constrain negative exposure moves.
            errorEv = if (errorEv < 0.0) errorEv * 0.12 else errorEv.coerceAtMost(0.22)
        } else if (p98 >= CLIPPED_HIGHLIGHT_PERCENTILE && p50 >= BRIGHT_MIDTONE_PERCENTILE) {
            // A broadly bright scene can accept a small highlight-protective adjustment.
            errorEv = minOf(errorEv, -0.12)
        }

        val oldBias = biasEv
        if (abs(errorEv) < minimumErrorEv) {
            stableDirection = 0
            stableFrames = 0
        } else {
            val direction = sign(errorEv).toInt()
            if (direction == stableDirection) {
                stableFrames++
            } else {
                stableDirection = direction
                stableFrames = 1
            }

            if (stableFrames >= REQUIRED_STABLE_FRAMES &&
                nowElapsedMs - lastUpdateElapsedMs >= updateIntervalMs
            ) {
                var delta = (errorEv * RESPONSE_GAIN).coerceIn(-maximumStepEv, maximumStepEv)
                if (localHour in NIGHT_START_HOUR..23 || localHour in 0..NIGHT_END_HOUR) {
                    // Keep night and blue-hour scenes intentionally dark; do not auto-lift them.
                    delta = delta.coerceIn(-0.08, 0.04)
                } else if (localHour in GOLDEN_HOUR_START..GOLDEN_HOUR_END) {
                    delta = delta.coerceIn(-0.06, 0.06)
                }
                if (shadowPriority && delta < 0.0) delta = 0.0
                val timeLimitedMaxBias = when {
                    localHour in NIGHT_START_HOUR..23 || localHour in 0..NIGHT_END_HOUR -> 0.08f
                    localHour in GOLDEN_HOUR_START..GOLDEN_HOUR_END -> 0.18f
                    else -> MAX_BIAS_EV
                }
                biasEv = (biasEv + delta.toFloat()).coerceIn(MIN_BIAS_EV, timeLimitedMaxBias)
                lastUpdateElapsedMs = nowElapsedMs
                stableFrames = 0
            }
        }

        return Decision(
            biasEv = biasEv,
            p10 = p10,
            p18 = p18,
            p50 = p50,
            p98 = p98,
            shadowPriority = shadowPriority,
            timePriorEv = timePriorEv.toFloat(),
            changed = abs(biasEv - oldBias) >= 0.005f,
        )
    }

    private fun percentile(histogram: IntArray, total: Long, quantile: Double): Int {
        val threshold = (total * quantile).toLong().coerceAtLeast(1L)
        var cumulative = 0L
        for (index in 0 until HISTOGRAM_BINS) {
            cumulative += histogram[index].coerceAtLeast(0).toLong()
            if (cumulative >= threshold) return index
        }
        return HISTOGRAM_BINS - 1
    }

    private fun timePrior(hour: Int): Double {
        val normalizedHour = hour.coerceIn(0, 23)
        return when (normalizedHour) {
            in 10..15 -> -0.05
            in GOLDEN_HOUR_START..GOLDEN_HOUR_END -> -0.08
            in NIGHT_START_HOUR..23, in 0..NIGHT_END_HOUR -> -0.10
            else -> 0.0
        }
    }

    private companion object {
        const val HISTOGRAM_BINS = 256
        const val MIN_SAMPLES = 32L
        const val BASE_TARGET_LUMA = 116.0
        const val LN_2 = 0.6931471805599453
        const val MAX_INPUT_STEP_LOG = 0.45
        const val RESPONSE_GAIN = 0.18
        const val REQUIRED_STABLE_FRAMES = 3
        const val MIN_BIAS_EV = -0.55f
        const val MAX_BIAS_EV = 0.55f
        const val HIGH_HIGHLIGHT_PERCENTILE = 232
        const val LOW_SHADOW_PERCENTILE = 68
        const val VERY_DARK_PERCENTILE = 38
        const val CLIPPED_HIGHLIGHT_PERCENTILE = 245
        const val BRIGHT_MIDTONE_PERCENTILE = 145
        const val GOLDEN_HOUR_START = 16
        const val GOLDEN_HOUR_END = 19
        const val NIGHT_START_HOUR = 20
        const val NIGHT_END_HOUR = 4
    }
}
