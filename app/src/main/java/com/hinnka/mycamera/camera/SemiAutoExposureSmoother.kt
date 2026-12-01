package com.hinnka.mycamera.camera

import kotlin.math.ln
import kotlin.math.pow

/**
 * Damps transient viewfinder metering spikes before the semi-auto exposure controller
 * turns them into sensor changes. Values are filtered in stops (log2 luminance), not
 * gamma-encoded brightness space.
 */
internal class SemiAutoExposureSmoother(
    private val alpha: Double = 0.30,
    private val maxInputStepStops: Double = 1.0,
) {
    private var filteredLog2Luminance: Double? = null

    init {
        require(alpha.isFinite() && alpha > 0.0 && alpha <= 1.0)
        require(maxInputStepStops.isFinite() && maxInputStepStops > 0.0)
    }

    fun reset() {
        filteredLog2Luminance = null
    }

    fun update(luminance: Double): Double? {
        if (!luminance.isFinite() || luminance <= 0.0) return null

        val measuredLog2 = ln(luminance) / ln(2.0)
        val previous = filteredLog2Luminance
        val next = if (previous == null) {
            measuredLog2
        } else {
            val bounded = measuredLog2.coerceIn(
                previous - maxInputStepStops,
                previous + maxInputStepStops,
            )
            previous + (bounded - previous) * alpha
        }
        filteredLog2Luminance = next
        return 2.0.pow(next).takeIf { it.isFinite() && it > 0.0 }
    }
}
