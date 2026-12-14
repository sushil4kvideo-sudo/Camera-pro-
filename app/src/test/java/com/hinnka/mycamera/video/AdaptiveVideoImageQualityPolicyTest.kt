package com.hinnka.mycamera.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveVideoImageQualityPolicyTest {
    @Test
    fun enablesWhenShutterSlowsBelowOneHundredthSecond() {
        assertFalse(
            AdaptiveVideoImageQualityPolicy.shouldUseLowLightQuality(
                exposureTimeNs = 1_000_000_000L / 100L,
                currentlyActive = false,
            ),
        )
        assertTrue(
            AdaptiveVideoImageQualityPolicy.shouldUseLowLightQuality(
                exposureTimeNs = 1_000_000_000L / 90L,
                currentlyActive = false,
            ),
        )
    }

    @Test
    fun usesHysteresisToAvoidSwitchingAtTheBoundary() {
        assertTrue(
            AdaptiveVideoImageQualityPolicy.shouldUseLowLightQuality(
                exposureTimeNs = 1_000_000_000L / 100L,
                currentlyActive = true,
            ),
        )
        assertFalse(
            AdaptiveVideoImageQualityPolicy.shouldUseLowLightQuality(
                exposureTimeNs = 1_000_000_000L / 120L,
                currentlyActive = true,
            ),
        )
    }
}
