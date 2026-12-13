package com.hinnka.mycamera.camera

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sign

/**
 * Spatially-aware preview AE guidance.
 *
 * Camera2 still owns the sensor's ISO/shutter loop. This controller contributes a
 * bounded exposure-compensation bias, using a 3x3 scene-luminance map so a bright
 * upper frame (often sky/backlight) does not automatically force a dark foreground.
 */
internal class SceneAdaptiveExposureController(
    private val smoothingAlpha: Double = 0.48,
    private val responseGain: Double = 0.34,
    private val updateIntervalMs: Long = 120L,
) {
    data class Decision(
        val biasEv: Float,
        val subjectLuma: Float,
        val upperLuma: Float,
        val p50: Int,
        val p95: Int,
        val highlightCoverage: Float,
        val backlitUpperFrame: Boolean,
        val changed: Boolean,
    )

    private var biasEv = 0f
    private var filteredErrorEv: Double? = null
    private var lastUpdateElapsedMs = 0L
    private var lastDirection = 0
    private var stableFrames = 0
    private var contextKey: String? = null

    fun currentBiasEv(): Float = biasEv

    fun reset() {
        biasEv = 0f
        filteredErrorEv = null
        lastUpdateElapsedMs = 0L
        lastDirection = 0
        stableFrames = 0
        contextKey = null
    }

    fun update(
        histogram: IntArray,
        zoneMeanLuma: FloatArray,
        zoneHighlightCoverage: FloatArray,
        focusPoint: Pair<Float, Float>?,
        nowElapsedMs: Long,
        contextKey: String,
        exposureCompensationStepEv: Double,
    ): Decision? {
        if (histogram.size < HISTOGRAM_BINS ||
            zoneMeanLuma.size < ZONE_COUNT ||
            zoneHighlightCoverage.size < ZONE_COUNT ||
        ) return null

        var totalPixels = 0L
        var highlightPixels = 0L
        var histogramLumaSum = 0.0
        for (index in 0 until HISTOGRAM_BINS) {
            val count = histogram[index].coerceAtLeast(0).toLong()
            totalPixels += count
            histogramLumaSum += index * count.toDouble()
            if (index >= HIGHLIGHT_START_BIN) highlightPixels += count
        }
        if (totalPixels < MIN_SAMPLES) return null
        if (zoneMeanLuma.take(ZONE_COUNT).any { !it.isFinite() || it < 0f }) return null
        if (zoneHighlightCoverage.take(ZONE_COUNT).any { !it.isFinite() }) return null

        if (this.contextKey != contextKey) {
            reset()
            this.contextKey = contextKey
        }

        val safeZones = FloatArray(ZONE_COUNT) { zoneMeanLuma[it].coerceIn(0f, 255f) }
        val safeCoverage = FloatArray(ZONE_COUNT) {
            zoneHighlightCoverage[it].coerceIn(0f, 1f)
        }
        val p50 = percentile(histogram, totalPixels, 0.50)
        val p95 = percentile(histogram, totalPixels, 0.95)
        val globalMeanLuma = histogramLumaSum / totalPixels.toDouble()
        val highlightCoverage = (highlightPixels.toDouble() / totalPixels).toFloat()

        val upperLuma = (safeZones[0] + safeZones[1] + safeZones[2]) / 3f
        val upperCoverage = (safeCoverage[0] + safeCoverage[1] + safeCoverage[2]) / 3f
        val focusIndex = focusPoint?.let { (x, y) ->
            if (!x.isFinite() || !y.isFinite()) null else {
                val column = (x.coerceIn(0f, 0.9999f) * 3f).toInt().coerceIn(0, 2)
                val row = (y.coerceIn(0f, 0.9999f) * 3f).toInt().coerceIn(0, 2)
                row * 3 + column
            }
        }
        val subjectLuma = if (focusIndex != null) {
            safeZones[focusIndex]
        } else {
            // Without an explicit focus/metering anchor, bias the lower centre and
            // centre of the frame rather than allowing a bright sky to dominate.
            safeZones[7] * 0.68f + safeZones[4] * 0.32f
        }

        val upperFrameIsBright = upperLuma >= UPPER_BRIGHT_LUMA &&
            (upperCoverage >= MIN_UPPER_HIGHLIGHT_COVERAGE ||
                p95 >= UPPER_P95_TRIGGER ||
                upperLuma >= STRONG_UPPER_LUMA)
        val backlitUpperFrame = upperFrameIsBright &&
            upperLuma - subjectLuma >= BACKLIGHT_ZONE_GAP

        val globalErrorEv = log2(TARGET_GLOBAL_LUMA / globalMeanLuma.coerceIn(1.0, 255.0))
        val subjectErrorEv = log2(TARGET_SUBJECT_LUMA / subjectLuma.toDouble().coerceAtLeast(1.0))
        var errorEv = if (backlitUpperFrame) {
            globalErrorEv * 0.18 + subjectErrorEv * 0.82
        } else {
            globalErrorEv * 0.46 + subjectErrorEv * 0.54
        }

        // A broad highlight mass deserves protection; a tiny lamp/reflection does not.
        val broadHighlights = p95 >= BROAD_HIGHLIGHT_P95 &&
            highlightCoverage >= MIN_BROAD_HIGHLIGHT_COVERAGE
        val highlightStrength = (
            (highlightCoverage - MIN_BROAD_HIGHLIGHT_COVERAGE) /
                (FULL_BROAD_HIGHLIGHT_COVERAGE - MIN_BROAD_HIGHLIGHT_COVERAGE)
            ).coerceIn(0f, 1f)
        val highlightDemandEv = (
            ((p95 - BROAD_HIGHLIGHT_P95).coerceAtLeast(0) / 35.0) *
                MAX_HIGHLIGHT_CUT_EV * highlightStrength
            ).coerceIn(0.0, MAX_HIGHLIGHT_CUT_EV)

        // Do not let a bright sky overwrite the darker subject priority.
        if (broadHighlights && !backlitUpperFrame) {
            errorEv = minOf(errorEv, -highlightDemandEv)
        }
        if (backlitUpperFrame && subjectLuma < DARK_SUBJECT_LUMA) {
            errorEv = maxOf(errorEv, -MAX_BACKLIGHT_FOREGROUND_CUT_EV)
        }

        val previousError = filteredErrorEv
        val filtered = if (previousError == null) {
            errorEv
        } else {
            previousError + (errorEv - previousError) * smoothingAlpha
        }
        filteredErrorEv = filtered

        val oldBias = biasEv
        val direction = sign(filtered).toInt()
        if (abs(filtered) < MIN_ERROR_EV) {
            lastDirection = 0
            stableFrames = 0
        } else {
            if (direction == lastDirection) stableFrames++ else {
                lastDirection = direction
                stableFrames = 1
            }
            if (stableFrames >= REQUIRED_STABLE_FRAMES &&
                nowElapsedMs - lastUpdateElapsedMs >= updateIntervalMs
            ) {
                val safeStep = exposureCompensationStepEv
                    .takeIf { it.isFinite() && it > 0.0 }
                    ?: DEFAULT_EV_STEP
                val maxStep = if (oldBias == 0f) FIRST_STEP_LIMIT_EV else FOLLOWUP_STEP_LIMIT_EV
                var delta = (filtered * responseGain).coerceIn(-maxStep, maxStep)
                // Make the A/B toggle visible immediately even on devices with coarse EV steps.
                val minimumVisibleDelta = (safeStep * MIN_VISIBLE_STEP_FRACTION)
                    .coerceAtMost(maxStep)
                if (oldBias == 0f && abs(filtered) >= MIN_INITIAL_ERROR_EV &&
                    abs(delta) < minimumVisibleDelta
                ) {
                    delta = sign(filtered) * minimumVisibleDelta
                }
                biasEv = (biasEv + delta.toFloat()).coerceIn(MIN_BIAS_EV, MAX_BIAS_EV)
                lastUpdateElapsedMs = nowElapsedMs
                stableFrames = 0
            }
        }

        return Decision(
            biasEv = biasEv,
            subjectLuma = subjectLuma,
            upperLuma = upperLuma,
            p50 = p50,
            p95 = p95,
            highlightCoverage = highlightCoverage,
            backlitUpperFrame = backlitUpperFrame,
            changed = abs(biasEv - oldBias) >= 0.005f,
        )
    }

    private fun percentile(histogram: IntArray, total: Long, fraction: Double): Int {
        val target = (total * fraction).toLong().coerceAtLeast(1L)
        var sum = 0L
        for (index in 0 until HISTOGRAM_BINS) {
            sum += histogram[index].coerceAtLeast(0).toLong()
            if (sum >= target) return index
        }
        return HISTOGRAM_BINS - 1
    }

    private fun log2(value: Double): Double = ln(value) / LN_2

    private companion object {
        const val HISTOGRAM_BINS = 256
        const val ZONE_COUNT = 9
        const val MIN_SAMPLES = 32L
        const val HIGHLIGHT_START_BIN = 228
        const val TARGET_GLOBAL_LUMA = 112.0
        const val TARGET_SUBJECT_LUMA = 118.0
        const val UPPER_BRIGHT_LUMA = 142f
        const val MIN_UPPER_HIGHLIGHT_COVERAGE = 0.035f
        const val UPPER_P95_TRIGGER = 222
        const val STRONG_UPPER_LUMA = 168f
        const val BACKLIGHT_ZONE_GAP = 32f
        const val DARK_SUBJECT_LUMA = 108f
        const val BROAD_HIGHLIGHT_P95 = 224
        const val MIN_BROAD_HIGHLIGHT_COVERAGE = 0.055f
        const val FULL_BROAD_HIGHLIGHT_COVERAGE = 0.18f
        const val MAX_HIGHLIGHT_CUT_EV = 0.20
        const val MAX_BACKLIGHT_FOREGROUND_CUT_EV = 0.045
        const val MIN_ERROR_EV = 0.075
        const val MIN_INITIAL_ERROR_EV = 0.16
        const val REQUIRED_STABLE_FRAMES = 1
        const val FIRST_STEP_LIMIT_EV = 0.22
        const val FOLLOWUP_STEP_LIMIT_EV = 0.16
        const val MIN_VISIBLE_STEP_FRACTION = 0.62
        const val DEFAULT_EV_STEP = 1.0 / 6.0
        const val MIN_BIAS_EV = -0.80f
        const val MAX_BIAS_EV = 0.75f
        const val LN_2 = 0.6931471805599453
    }
}
