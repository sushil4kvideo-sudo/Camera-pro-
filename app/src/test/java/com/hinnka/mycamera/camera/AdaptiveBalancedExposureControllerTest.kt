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
    fun highContrastSceneDoesNotDarkenGroundToProtectBrightSky() {
        val controller = AdaptiveBalancedExposureController()
        val scene = histogram(0..37 to 20, 38..67 to 40, 68..180 to 8, 181..231 to 5, 232..255 to 45)
        controller.update(scene, 102.0, 100L, 14, "rear:photo:1x")
        var decision: AdaptiveBalancedExposureController.Decision? = null
        repeat(6) { frame ->
            decision = controller.update(scene, 102.0, 600L + frame * 500L, 14, "rear:photo:1x")
        }
        assertNotNull(decision)
        assertTrue(decision!!.shadowPriority)
        assertTrue("Shadow-first policy must not apply negative bias", decision!!.biasEv >= 0f)
    }

    @Test
    fun smallLuminanceVariationsDoNotPumpExposure() {
        val controller = AdaptiveBalancedExposureController()
        val scene = histogram(0..255 to 1)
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
        val scene = histogram(0..255 to 1)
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
        val scene = histogram(0..255 to 1)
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
