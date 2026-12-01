package com.hinnka.mycamera.camera

import org.junit.Assert.assertTrue
import org.junit.Test

class SemiAutoExposureSmootherTest {

    @Test
    fun transientHighlightDoesNotImmediatelyMoveExposureTargetByFullAmount() {
        val smoother = SemiAutoExposureSmoother()
        assertTrue(smoother.update(100.0)!! in 99.9..100.1)

        val afterSpike = smoother.update(800.0)!!
        assertTrue("A single highlight spike must be damped", afterSpike > 100.0)
        assertTrue("A single highlight spike must not become the new target immediately", afterSpike < 200.0)
    }

    @Test
    fun sustainedSceneChangeConvergesWithoutOvershoot() {
        val smoother = SemiAutoExposureSmoother()
        smoother.update(100.0)

        var previous = 100.0
        repeat(40) {
            val current = smoother.update(400.0)!!
            assertTrue("Filter must move monotonically toward the new scene", current >= previous)
            assertTrue("Filter must not overshoot the measured scene", current <= 400.0)
            previous = current
        }

        assertTrue("Filter must converge after a sustained scene change", previous > 350.0)
    }

    @Test
    fun resetMakesNextMeasurementTheNewReference() {
        val smoother = SemiAutoExposureSmoother()
        smoother.update(100.0)
        smoother.update(200.0)
        smoother.reset()

        assertTrue(smoother.update(500.0)!! in 499.9..500.1)
    }
}
