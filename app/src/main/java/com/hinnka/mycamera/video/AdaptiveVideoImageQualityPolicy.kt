package com.hinnka.mycamera.video

/**
 * Exposure-based gate for automatic low-light video sharpening and noise reduction.
 * Camera2 reports SENSOR_EXPOSURE_TIME in nanoseconds. Exposures above 10 ms are
 * slower than 1/100 s and enable FAST edge enhancement plus HIGH_QUALITY noise reduction.
 * A small release hysteresis prevents repeated request changes near the threshold.
 */
internal object AdaptiveVideoImageQualityPolicy {
    const val ENABLE_THRESHOLD_NS = 10_000_000L
    const val RELEASE_THRESHOLD_NS = 9_000_000L

    fun shouldUseLowLightQuality(
        exposureTimeNs: Long,
        currentlyActive: Boolean,
    ): Boolean {
        val thresholdNs = if (currentlyActive) RELEASE_THRESHOLD_NS else ENABLE_THRESHOLD_NS
        return exposureTimeNs > thresholdNs
    }
}
