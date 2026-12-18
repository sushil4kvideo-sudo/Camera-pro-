package com.hinnka.mycamera.ml

import kotlin.math.max

/**
 * Refines the salient subject silhouette with a dedicated hair confidence channel.
 * Hair adds edge detail, but cannot turn a missing person mask into a full-frame blur.
 */
fun mergeCinematicSubjectMasks(
    salientMask: SubjectMask,
    hairMask: SubjectMask?,
): SubjectMask {
    if (hairMask == null) return salientMask.copy(values = salientMask.values.copyOf())
    val width = salientMask.width
    val height = salientMask.height
    val merged = FloatArray(width * height)
    for (y in 0 until height) {
        val v = (y + 0.5f) / height
        for (x in 0 until width) {
            val index = y * width + x
            val u = (x + 0.5f) / width
            val subject = salientMask.sample(u, v)
            val hair = smoothStep(0.22f, 0.72f, hairMask.sample(u, v)) * 0.94f
            merged[index] = max(subject, hair).coerceIn(0f, 1f)
        }
    }
    return SubjectMask(width, height, merged, SubjectMaskRegion.FULL)
}

private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
    val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
