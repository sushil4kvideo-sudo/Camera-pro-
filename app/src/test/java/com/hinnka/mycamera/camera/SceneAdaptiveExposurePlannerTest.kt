package com.hinnka.mycamera.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneAdaptiveExposurePlannerTest {
    @Test
    fun photoBrightensByExtendingShutterBeforeIncreasingIso() {
        val plan = SceneAdaptiveExposurePlanner.resolve(
            baseIso = 100,
            baseExposureTimeNs = 10_000_000L,
            isoRange = 50..6400,
            exposureTimeRangeNs = 1_000_000L..1_000_000_000L,
            previewExposureLimitNs = 66_666_666L,
            videoFps = null,
            biasEv = 1f,
        )
        assertEquals(100, plan.iso)
        assertTrue(plan.exposureTimeNs > 10_000_000L)
    }

    @Test
    fun videoNeverRequestsExposureLongerThanOneFrame() {
        val plan = SceneAdaptiveExposurePlanner.resolve(
            baseIso = 6400,
            baseExposureTimeNs = 16_666_667L,
            isoRange = 100..12800,
            exposureTimeRangeNs = 100_000L..1_000_000_000L,
            previewExposureLimitNs = 166_666_666L,
            videoFps = 30,
            biasEv = 1.5f,
        )
        assertTrue(plan.exposureTimeNs <= 1_000_000_000L / 30L)
        assertTrue(plan.iso in 100..12800)
    }

    @Test
    fun negativeBiasShortensExposureForHighlightProtection() {
        val plan = SceneAdaptiveExposurePlanner.resolve(
            baseIso = 400,
            baseExposureTimeNs = 20_000_000L,
            isoRange = 50..6400,
            exposureTimeRangeNs = 1_000_000L..1_000_000_000L,
            previewExposureLimitNs = 66_666_666L,
            videoFps = null,
            biasEv = -1f,
        )
        assertEquals(400, plan.iso)
        assertTrue(plan.exposureTimeNs < 20_000_000L)
    }
}
