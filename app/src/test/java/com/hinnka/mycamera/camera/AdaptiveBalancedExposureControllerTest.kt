package com.hinnka.mycamera.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveBalancedExposureControllerTest {
    private fun histogram(vararg bands: Pair<IntRange, Int>): IntArray {
        return IntArray(256).also { values ->
            bands.forEach { (range, count) ->
                for (index in range) values[index] = count
            }
        }
    }

    @Test
    fun broadBrightWindowGetsFastBoundedProtectionWithoutLosingShadowPriority() {
        val controller = AdaptiveBalancedExposureController()
        val scene = histogram(0..37 to 20, 38..67 to 40, 68..180 to 8, 181..231 to 5, 232..255 to 45)

        val decision = controller.update(scene, 102.0, 100L, 14, "rear:photo:1x")

        assertNotNull(decision)
        assertTrue(decision!!.shadowPriority)
        assertTrue(decision!!.urgentHighlightResponse)
        assertTrue("Broad window highlights should receive a visible downward correction", decision!!.biasEv <= -0.08f)
        assertTrue("Shadow priority must cap the global darkening", decision!!.biasEv >= -0.28f)
        assertTrue(decision!!.highlightCoverage > 0.15f)
    }

    @Test
    fun isolatedSmallHighlightDoesNotDarkenShadowPriorityScene() {
        val controller = AdaptiveBalancedExposureController()
        val scene = histogram(0..37 to 20, 38..67 to 40, 68..180 to 8, 181..219 to 5, 220..255 to 4)

        var decision: AdaptiveBalancedExposureController.Decision? = null
        repeat(8) { frame ->
            decision = controller.update(scene, 102.0, 500L + frame * 400L, 14, "rear:photo:1x")
        }

        assertNotNull(decision)
        assertTrue(decision!!.shadowPriority)
        assertFalse(decision!!.urgentHighlightResponse)
        assertTrue("A tiny highlight region must not darken the foreground", decision!!.biasEv >= 0f)
    }

    @Test
    fun suddenBrightTransitionUsesFastFilterAndUrgentUpdatePath() {
        val controller = AdaptiveBalancedExposureController()
        val darkScene = histogram(20..50 to 20, 51..120 to 8, 121..180 to 2, 181..255 to 1)
        val brightWindowScene = histogram(0..37 to 8, 38..67 to 12, 68..180 to 8, 181..231 to 8, 232..255 to 30)

        controller.update(darkScene, 70.0, 100L, 12, "rear:video:1x")
        val decision = controller.update(brightWindowScene, 150.0, 150L, 12, "rear:video:1x")

        assertNotNull(decision)
        assertTrue(decision!!.urgentHighlightResponse)
        assertTrue("Bright transition should lower the exposure bias on the first urgent update", decision!!.biasEv < 0f)
    }

    @Test
    fun smallLuminanceVariationsDoNotPumpExposure() {
        val controller = AdaptiveBalancedExposureController()
        val scene = histogram(100..132 to 1)
        controller.update(scene, 116.0, 100L, 12, "rear:video:1x")
        var now = 500L
        repeat(20) { index ->
            val level = if (index % 2 == 0) 114.0 else 118.0
            controller.update(scene, level, now, 12, "rear:video:1x")
            now += 500L
        }
        assertEquals(0f, controller.currentBiasEv(), 0.0001f)
    }

    @Test
    fun nightPriorIsWeakAndNeverProducesLargeAutomaticLift() {
        val controller = AdaptiveBalancedExposureController()
        val scene = histogram(20..55 to 1)
        controller.update(scene, 40.0, 100L, 23, "rear:photo:1x")
        var now = 500L
        repeat(40) {
            controller.update(scene, 40.0, now, 23, "rear:photo:1x")
            now += 500L
        }
        assertTrue(controller.currentBiasEv() <= 0.08f)
        assertTrue(controller.currentBiasEv() >= -0.55f)
    }

    @Test
    fun changingCameraContextResetsBiasAndFilter() {
        val controller = AdaptiveBalancedExposureController()
        val scene = histogram(20..55 to 1)
        controller.update(scene, 30.0, 100L, 12, "rear:photo:1x")
        repeat(12) { index ->
            controller.update(scene, 30.0, 500L + index * 500L, 12, "rear:photo:1x")
        }
        assertTrue(controller.currentBiasEv() > 0f)
        controller.update(scene, 150.0, 10_000L, 12, "front:photo:1x")
        assertEquals(0f, controller.currentBiasEv(), 0.0001f)
    }

    @Test
    fun invalidSamplesAreIgnored() {
        val controller = AdaptiveBalancedExposureController()
        assertEquals(null, controller.update(IntArray(2), 100.0, 1L, 12, "x"))
        assertFalse(controller.update(IntArray(256), Double.NaN, 1L, 12, "x") != null)
    }
}
