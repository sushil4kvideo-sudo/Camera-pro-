package com.hinnka.mycamera.camera

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Maps the scene controller's EV target to real sensor controls.
 * Video mode preserves the current shutter first and only lengthens it when ISO
 * reaches its ceiling; Photo mode favors slower shutter up to the preview limit
 * before raising ISO to avoid unnecessary sensor noise.
 */
internal object SceneAdaptiveExposurePlanner {
    data class SensorExposure(
        val iso: Int,
        val exposureTimeNs: Long,
    )

    fun resolve(
        baseIso: Int,
        baseExposureTimeNs: Long,
        isoRange: IntRange,
        exposureTimeRangeNs: LongRange,
        previewExposureLimitNs: Long,
        videoFps: Int?,
        biasEv: Float,
    ): SensorExposure {
        val minIso = isoRange.first.coerceAtLeast(1)
        val maxIso = isoRange.last.coerceAtLeast(minIso)
        val minTime = exposureTimeRangeNs.first.coerceAtLeast(1L)
        val maxTime = minOf(exposureTimeRangeNs.last, previewExposureLimitNs)
            .coerceAtLeast(minTime)
        val anchorIso = baseIso.coerceIn(minIso, maxIso)
        val anchorTime = baseExposureTimeNs.coerceIn(minTime, maxTime)
        val targetProduct = anchorIso.toDouble() * anchorTime.toDouble() *
            2.0.pow(biasEv.coerceIn(-1.5f, 1.5f).toDouble())

        if (videoFps != null && videoFps > 0) {
            val frameTimeLimit = 1_000_000_000L / videoFps
            val videoMaxTime = minOf(maxTime, frameTimeLimit).coerceAtLeast(minTime)
            val stableTime = anchorTime.coerceAtMost(videoMaxTime)
            val desiredIso = targetProduct / stableTime.toDouble()
            return when {
                desiredIso > maxIso -> {
                    val extendedTime = (targetProduct / maxIso).roundToLong()
                        .coerceIn(stableTime, videoMaxTime)
                    val resolvedIso = (targetProduct / extendedTime.toDouble())
                        .roundToInt().coerceIn(minIso, maxIso)
                    SensorExposure(resolvedIso, extendedTime)
                }
                desiredIso < minIso -> {
                    val shortenedTime = (targetProduct / minIso).roundToLong()
                        .coerceIn(minTime, stableTime)
                    val resolvedIso = (targetProduct / shortenedTime.toDouble())
                        .roundToInt().coerceIn(minIso, maxIso)
                    SensorExposure(resolvedIso, shortenedTime)
                }
                else -> SensorExposure(desiredIso.roundToInt().coerceIn(minIso, maxIso), stableTime)
            }
        }

        // Photo: vary shutter first (less sensor gain/noise), then use ISO at the
        // shutter limits. The same selected values are used for preview and capture.
        val desiredTime = (targetProduct / anchorIso.toDouble()).roundToLong()
        val resolvedTime = desiredTime.coerceIn(minTime, maxTime)
        val resolvedIso = (targetProduct / resolvedTime.toDouble())
            .roundToInt().coerceIn(minIso, maxIso)
        return SensorExposure(resolvedIso, resolvedTime)
    }
}
