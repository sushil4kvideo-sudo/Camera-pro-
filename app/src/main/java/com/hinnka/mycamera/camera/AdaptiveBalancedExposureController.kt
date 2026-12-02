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
 *
 * Bright transitions use a separate, faster downward response. Highlight protection is
 * based on both the 95th percentile and the fraction of the frame occupied by highlights,
 * so a small specular reflection cannot pull the whole image down while a real bright
 * window gets a useful exposure correction even when the foreground is in shadow.
 */
internal class AdaptiveBalancedExposureController(
    private val smoothingAlpha: Double = 0.24,
    private val minimumErrorEv: Double = 0.12,
    private val maximumStepEv: Double = 0.14,
    private val updateIntervalMs: Long = 360L,
) {
    data class Decision(
        val biasEv: Float,
        val p10: Int,
        val p18: Int,
        val p50: Int,
        val p95: Int,
        val p98: Int,
        val shadowPriority: Boolean,
        val highlightCoverage: Float,
        val urgentHighlightResponse: Boolean,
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
        exposureCompensationStepEv: Double = DEFAULT_EXPOSURE_COMPENSATION_STEP_EV,
    ): Decision? {
        if (histogram.size < HISTOGRAM_BINS ||
            !weightedLuminance.isFinite() ||
            weightedLuminance <= 0.0
        ) return null

        var total = 0L
        var highlightPixels = 0L
        for (index in 0 until HISTOGRAM_BINS) {
            val count = histogram[index].coerceAtLeast(0).toLong()
            total += count
            if (index >= HIGHLIGHT_COVERAGE_START_BIN) highlightPixels += count
        }
        if (total < MIN_SAMPLES) return null

        if (this.contextKey != contextKey) {
            reset()
            this.contextKey = contextKey
        }

        val p10 = percentile(histogram, total, 0.10)
        val p18 = percentile(histogram, total, 0.18)
        val p50 = percentile(histogram, total, 0.50)
        val p95 = percentile(histogram, total, 0.95)
        val p98 = percentile(histogram, total, 0.98)
        val highlightCoverage = (highlightPixels.toDouble() / total.toDouble()).toFloat()

        val measured = weightedLuminance.coerceIn(1.0, 255.0)
        val measuredLog = ln(measured)
        val previous = filteredLogLuma
        val rawBrightRise = previous != null &&
            measuredLog - previous >= FAST_BRIGHT_RISE_LOG
        val inputStepLimit = if (rawBrightRise) MAX_BRIGHT_INPUT_STEP_LOG else MAX_INPUT_STEP_LOG
        val filterAlpha = if (rawBrightRise) FAST_BRIGHT_RISE_ALPHA else smoothingAlpha
        val filtered = if (previous == null) {
            measuredLog
        } else {
            // Keep normal changes damped, but do not make a real bright transition wait
            // through the same slow low-pass filter used to reject ordinary frame noise.
            val bounded = measuredLog.coerceIn(previous - inputStepLimit, previous + inputStepLimit)
            previous + (bounded - previous) * filterAlpha
        }
        filteredLogLuma = filtered

        val timePriorEv = timePrior(localHour)
        val targetLuma = BASE_TARGET_LUMA * 2.0.pow(timePriorEv)
        var errorEv = (ln(targetLuma) - filtered) / LN_2

        val shadowPriority = p98 >= HIGH_HIGHLIGHT_PERCENTILE &&
            p18 <= LOW_SHADOW_PERCENTILE &&
            p10 <= VERY_DARK_PERCENTILE

        // Estimate how much of the image is genuinely highlight-heavy. Coverage is
        // normalized above 4% and reaches full strength around 16%; isolated highlights
        // therefore stay protected from triggering a global exposure drop.
        val coverageStrength = (
            (highlightCoverage - MIN_BROAD_HIGHLIGHT_COVERAGE) /
                (FULL_BROAD_HIGHLIGHT_COVERAGE - MIN_BROAD_HIGHLIGHT_COVERAGE)
            ).toDouble().coerceIn(0.0, 1.0)
        val highlightExcessEv = (
            ln((p95 / HIGHLIGHT_TARGET_P95_LUMA).coerceAtLeast(1.0)) / LN_2
            ).coerceAtLeast(0.0)
        val highlightDemandEv = (
            highlightExcessEv * HIGHLIGHT_CORRECTION_GAIN * coverageStrength
            ).coerceIn(0.0, MAX_HIGHLIGHT_CORRECTION_EV)
        val broadHighlights = p95 >= BROAD_HIGHLIGHT_PERCENTILE &&
            highlightCoverage >= MIN_BROAD_HIGHLIGHT_COVERAGE &&
            highlightDemandEv >= MIN_HIGHLIGHT_CORRECTION_EV

        val urgentHighlightResponse = broadHighlights && (
            (p95 >= URGENT_HIGHLIGHT_PERCENTILE && highlightCoverage >= URGENT_HIGHLIGHT_COVERAGE) ||
                (rawBrightRise && p95 >= BRIGHT_TRANSITION_PERCENTILE) ||
                highlightDemandEv >= URGENT_HIGHLIGHT_DEMAND_EV
            )

        if (shadowPriority) {
            // Do not darken the foreground just to save a tiny sky/light source.
            // A broad window/highlight region is handled separately below with a bounded cut.
            errorEv = if (errorEv < 0.0) errorEv * SHADOW_NEGATIVE_ERROR_SCALE
            else errorEv.coerceAtMost(SHADOW_LIFT_ERROR_LIMIT_EV)
        }

        if (broadHighlights) {
            // Explicit highlight shoulder: unlike the old hard shadow-priority veto, this
            // allows a measured, area-weighted downward correction in high-contrast scenes.
            errorEv = minOf(errorEv, -highlightDemandEv)
            if (shadowPriority) errorEv = errorEv.coerceAtLeast(-MAX_SHADOW_PRIORITY_CUT_EV)
        }

        val oldBias = biasEv
        val effectiveMinimumError = if (broadHighlights) {
            minOf(minimumErrorEv, MIN_HIGHLIGHT_CORRECTION_EV)
        } else {
            minimumErrorEv
        }
        if (abs(errorEv) < effectiveMinimumError) {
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

            val requiredFrames = if (urgentHighlightResponse) 1 else REQUIRED_STABLE_FRAMES
            val interval = if (urgentHighlightResponse) URGENT_UPDATE_INTERVAL_MS else updateIntervalMs
            if (stableFrames >= requiredFrames && nowElapsedMs - lastUpdateElapsedMs >= interval) {
                val safeExposureStep = exposureCompensationStepEv
                    .takeIf { it.isFinite() && it > 0.0 }
                    ?: DEFAULT_EXPOSURE_COMPENSATION_STEP_EV
                val effectiveMaximumStep = maxOf(maximumStepEv, safeExposureStep * 0.85)
                    .coerceAtMost(MAX_ABSOLUTE_STEP_EV)
                val responseGain = if (urgentHighlightResponse) {
                    URGENT_HIGHLIGHT_RESPONSE_GAIN
                } else {
                    RESPONSE_GAIN
                }
                var delta = (errorEv * responseGain).coerceIn(
                    -effectiveMaximumStep,
                    effectiveMaximumStep,
                )

                // Camera2 quantizes compensation to the device's EV step. Ensure an urgent
                // highlight correction can cross half a hardware step in one update instead
                // of accumulating several invisible 0.08 EV nudges.
                if (urgentHighlightResponse && delta < 0.0) {
                    val minimumVisibleDelta = (safeExposureStep * MIN_URGENT_STEP_FRACTION)
                        .coerceAtMost(effectiveMaximumStep)
                    if (abs(delta) < minimumVisibleDelta) delta = -minimumVisibleDelta
                }

                if (localHour in NIGHT_START_HOUR..23 || localHour in 0..NIGHT_END_HOUR) {
                    delta = if (urgentHighlightResponse) {
                        delta.coerceIn(-effectiveMaximumStep, 0.04)
                    } else {
                        delta.coerceIn(-0.08, 0.04)
                    }
                } else if (localHour in GOLDEN_HOUR_START..GOLDEN_HOUR_END) {
                    delta = if (urgentHighlightResponse) {
                        delta.coerceIn(-effectiveMaximumStep, 0.06)
                    } else {
                        delta.coerceIn(-0.06, 0.06)
                    }
                }

                // Keep shadow-priority scenes from accumulating a large global negative bias.
                if (shadowPriority && delta < 0.0 && !broadHighlights) delta = 0.0
                val timeLimitedMaxBias = when {
                    localHour in NIGHT_START_HOUR..23 || localHour in 0..NIGHT_END_HOUR -> 0.08f
                    localHour in GOLDEN_HOUR_START..GOLDEN_HOUR_END -> 0.18f
                    else -> MAX_BIAS_EV
                }
                val minimumBias = if (shadowPriority) -MAX_SHADOW_PRIORITY_CUT_EV.toFloat() else MIN_BIAS_EV
                biasEv = (biasEv + delta.toFloat()).coerceIn(minimumBias, timeLimitedMaxBias)
                lastUpdateElapsedMs = nowElapsedMs
                stableFrames = 0
            }
        }

        return Decision(
            biasEv = biasEv,
            p10 = p10,
            p18 = p18,
            p50 = p50,
            p95 = p95,
            p98 = p98,
            shadowPriority = shadowPriority,
            highlightCoverage = highlightCoverage,
            urgentHighlightResponse = urgentHighlightResponse,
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
        const val MAX_BRIGHT_INPUT_STEP_LOG = 0.90
        const val FAST_BRIGHT_RISE_LOG = 0.14
        const val FAST_BRIGHT_RISE_ALPHA = 0.68
        const val RESPONSE_GAIN = 0.28
        const val URGENT_HIGHLIGHT_RESPONSE_GAIN = 0.95
        const val REQUIRED_STABLE_FRAMES = 2
        const val URGENT_UPDATE_INTERVAL_MS = 90L
        const val DEFAULT_EXPOSURE_COMPENSATION_STEP_EV = 1.0 / 6.0
        const val MIN_URGENT_STEP_FRACTION = 0.55
        const val MAX_ABSOLUTE_STEP_EV = 0.30
        const val MIN_BIAS_EV = -0.55f
        const val MAX_BIAS_EV = 0.55f
        const val MAX_SHADOW_PRIORITY_CUT_EV = 0.28
        const val SHADOW_NEGATIVE_ERROR_SCALE = 0.12
        const val SHADOW_LIFT_ERROR_LIMIT_EV = 0.22
        const val HIGHLIGHT_COVERAGE_START_BIN = 220
        const val MIN_BROAD_HIGHLIGHT_COVERAGE = 0.04
        const val FULL_BROAD_HIGHLIGHT_COVERAGE = 0.16
        const val HIGHLIGHT_TARGET_P95_LUMA = 218.0
        const val HIGHLIGHT_CORRECTION_GAIN = 0.90
        const val MAX_HIGHLIGHT_CORRECTION_EV = 0.24
        const val MIN_HIGHLIGHT_CORRECTION_EV = 0.035
        const val BROAD_HIGHLIGHT_PERCENTILE = 220
        const val URGENT_HIGHLIGHT_PERCENTILE = 240
        const val URGENT_HIGHLIGHT_COVERAGE = 0.08
        const val BRIGHT_TRANSITION_PERCENTILE = 228
        const val URGENT_HIGHLIGHT_DEMAND_EV = 0.11
        const val HIGH_HIGHLIGHT_PERCENTILE = 232
        const val LOW_SHADOW_PERCENTILE = 68
        const val VERY_DARK_PERCENTILE = 38
        const val GOLDEN_HOUR_START = 16
        const val GOLDEN_HOUR_END = 19
        const val NIGHT_START_HOUR = 20
        const val NIGHT_END_HOUR = 4
    }
}
