package com.hinnka.mycamera.ml

import kotlin.math.abs

/**
 * Adaptive temporal stabilization for sparse monocular depth inference.
 * Small frame-to-frame noise is damped; large depth changes are followed quickly
 * to avoid trails when the camera pans or a subject crosses the frame.
 */
class TemporalRelativeDepthFilter(
    private val stableAlpha: Float = 0.24f,
    private val fastAlpha: Float = 0.88f,
    private val changeThreshold: Float = 0.16f,
) {
    private var previous: RelativeDepthMap? = null

    init {
        require(stableAlpha in 0f..1f)
        require(fastAlpha in 0f..1f)
        require(changeThreshold > 0f)
    }

    fun reset() {
        previous = null
    }

    fun update(current: RelativeDepthMap): RelativeDepthMap {
        val prior = previous
        if (prior == null || prior.width != current.width || prior.height != current.height) {
            val first = current.copy(values = current.values.copyOf())
            previous = first
            return first
        }

        val filtered = FloatArray(current.values.size)
        for (index in filtered.indices) {
            val next = current.values[index].takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.5f
            val old = prior.values[index].takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: next
            val delta = abs(next - old)
            val change = (delta / changeThreshold).coerceIn(0f, 1f)
            val alpha = stableAlpha + (fastAlpha - stableAlpha) * change
            filtered[index] = old + (next - old) * alpha
        }
        return RelativeDepthMap(current.width, current.height, filtered).also { previous = it }
    }
}
