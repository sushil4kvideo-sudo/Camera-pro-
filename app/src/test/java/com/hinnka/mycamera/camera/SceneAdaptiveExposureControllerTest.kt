package com.hinnka.mycamera.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneAdaptiveExposureControllerTest {
    @Test
    fun backlitUpperFramePrioritizesDarkForegroundInsteadOfCrushingIt() {
        val controller = SceneAdaptiveExposureController()
        val histogram = histogram(55..90 to 280, 91..140 to 420, 220..250 to 324)
        val zones = floatArrayOf(232f, 225f, 226f, 112f, 96f, 105f, 72f, 68f, 76f)
        val coverage = floatArrayOf(.38f, .32f, .30f, .01f, .01f, .01f, 0f, 0f, 0f)

        val decision = controller.update(
            histogram, 124.0, zones, coverage, 0.5f to 0.82f,
            nowElapsedMs = 1_000L, contextKey = "rear:photo", exposureCompensationStepEv = 1.0 / 6.0,
        )

        assertNotNull(decision)
        assertTrue(decision!!.backlitUpperFrame)
        assertTrue("Dark foreground should not trigger a global negative EV cut", decision.biasEv > 0f)
    }

    @Test
    fun broadHighlightsAcrossFrameAreProtected() {
        val controller = SceneAdaptiveExposureController()
        val histogram = histogram(185..220 to 280, 221..245 to 744)
        val zones = floatArrayOf(230f, 232f, 228f, 225f, 230f, 224f, 218f, 222f, 219f)
        val coverage = FloatArray(9) { .28f }

        val decision = controller.update(
            histogram, 226.0, zones, coverage, null,
            nowElapsedMs = 1_000L, contextKey = "rear:photo", exposureCompensationStepEv = 1.0 / 6.0,
        )

        assertNotNull(decision)
        assertFalse(decision!!.backlitUpperFrame)
        assertTrue("A genuinely broad highlight field should lower exposure", decision.biasEv < 0f)
    }

    @Test
    fun isolatedHighlightDoesNotPullTheWholeSceneDown() {
        val controller = SceneAdaptiveExposureController()
        val histogram = histogram(75..130 to 1000, 245..255 to 24)
        val zones = floatArrayOf(118f, 110f, 112f, 116f, 112f, 108f, 106f, 110f, 105f)
        val coverage = floatArrayOf(.02f, .01f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)

        val decision = controller.update(
            histogram, 112.0, zones, coverage, null,
            nowElapsedMs = 1_000L, contextKey = "rear:video", exposureCompensationStepEv = 1.0 / 6.0,
        )

        assertNotNull(decision)
        assertTrue("A tiny reflection must not cause a large negative bias", decision!!.biasEv >= 0f)
    }

    @Test
    fun invalidZoneSamplesAreIgnored() {
        val controller = SceneAdaptiveExposureController()
        assertNull(
            controller.update(
                IntArray(256), 100.0, FloatArray(8), FloatArray(9), null,
                nowElapsedMs = 1L, contextKey = "rear:photo", exposureCompensationStepEv = 1.0 / 6.0,
            )
        )
    }

    @Test
    fun changingCameraContextClearsPreviousBias() {
        val controller = SceneAdaptiveExposureController()
        val darkHistogram = histogram(20..70 to 800, 71..140 to 224)
        val coverage = FloatArray(9)
        controller.update(
            darkHistogram, 45.0, FloatArray(9) { 45f }, coverage, null,
            1_000L, "rear:photo", 1.0 / 6.0,
        )
        assertTrue(controller.currentBiasEv() > 0f)

        controller.update(
            histogram(150..220 to 1024), 180.0, FloatArray(9) { 180f }, coverage,
            null, 2_000L, "front:photo", 1.0 / 6.0,
        )
        assertTrue(controller.currentBiasEv() <= 0f)
    }

    private fun histogram(vararg ranges: Pair<IntRange, Int>): IntArray {
        return IntArray(256).also { bins ->
            ranges.forEach { (range, count) ->
                val width = range.last - range.first + 1
                val perBin = count / width
                var remainder = count % width
                range.forEach { value ->
                    bins[value] += perBin + if (remainder-- > 0) 1 else 0
                }
            }
        }
    }
}
