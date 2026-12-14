package com.hinnka.mycamera.ml

import kotlin.math.abs

/**
 * Confidence-adaptive temporal filter for sparse monocular depth maps.
 * Suppresses small inference jitter but follows large depth changes quickly, limiting trails
 * during pans and when subjects move across the frame.
 */
class TemporalRelativeDepthFilter(
    private val stableAlpha: Float = 0.22f,
    // Keep large scene/subject depth changes responsive; stableAlpha still smooths small jitter.
    private val fastAlpha: Float = 0.86f,
    private val changeThreshold: Float = 0.20f,
) {
    private var previous: RelativeDepthMap? = null

    init {
        require(stableAlpha in 0f..1f && fastAlpha in 0f..1f)
        require(changeThreshold > 0f)
    }

    fun reset() {
        previous = null
    }

    fun update(current: RelativeDepthMap): RelativeDepthMap {
        val prior = previous
        if (prior == null || prior.width != current.width || prior.height != current.height) {
            val sanitized = FloatArray(current.values.size) { index ->
                current.values[index].takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f
            }
            return RelativeDepthMap(current.width, current.height, sanitized).also { previous = it }
        }

        val filtered = FloatArray(current.values.size)
        for (index in filtered.indices) {
            val next = current.values[index].takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f
            val old = prior.values[index].takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: next
            val change = (abs(next - old) / changeThreshold).coerceIn(0f, 1f)
            val alpha = stableAlpha + (fastAlpha - stableAlpha) * change
            filtered[index] = old + (next - old) * alpha
        }
        return RelativeDepthMap(current.width, current.height, filtered).also { previous = it }
    }
}
