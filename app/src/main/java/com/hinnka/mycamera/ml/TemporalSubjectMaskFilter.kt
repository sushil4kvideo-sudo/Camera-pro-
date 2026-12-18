package com.hinnka.mycamera.ml

import kotlin.math.abs

/**
 * Confidence-change-aware temporal smoothing for the small salient-subject mask.
 * Large per-pixel changes are accepted quickly so occlusion and movement do not leave trails.
 */
class TemporalSubjectMaskFilter {
    private var previous: SubjectMask? = null

    fun reset() {
        previous = null
    }

    fun update(current: SubjectMask): SubjectMask {
        val prior = previous
        if (prior == null || prior.width != current.width || prior.height != current.height ||
            prior.region != current.region
        ) {
            return current.copy(values = current.values.copyOf()).also { previous = it }
        }

        val values = FloatArray(current.values.size)
        for (index in values.indices) {
            val oldValue = prior.values[index]
            val newValue = current.values[index]
            val change = abs(newValue - oldValue)
            // Smooth stable edges while following fast motion and newly visible regions.
            val response = if (change > 0.16f) 0.82f else 0.38f
            values[index] = (oldValue + (newValue - oldValue) * response).coerceIn(0f, 1f)
        }
        return SubjectMask(current.width, current.height, values, current.region)
            .also { previous = it }
    }
}

/** Robust per-frame focus reference computed from pixels covered by the primary subject mask. */
fun resolveCinematicFocusDepth(depth: RelativeDepthMap, mask: SubjectMask): Float {
    // Keep the hot path unboxed: a boxed ArrayList<Float> here creates hundreds of
    // thousands of short-lived objects on every AI update.
    val samples = FloatArray(depth.values.size)
    var sampleCount = 0
    for (y in 0 until depth.height) {
        val v = (y + 0.5f) / depth.height
        for (x in 0 until depth.width) {
            val index = y * depth.width + x
            val value = depth.values[index]
            if (value.isFinite() && mask.sample((x + 0.5f) / depth.width, v) >= 0.65f) {
                samples[sampleCount++] = value.coerceIn(0f, 1f)
            }
        }
    }
    if (sampleCount < 12) return 0.5f
    samples.sort(0, sampleCount)
    return samples[sampleCount / 2]
}
