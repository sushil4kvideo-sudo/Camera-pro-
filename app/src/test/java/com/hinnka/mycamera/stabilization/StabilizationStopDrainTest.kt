package com.hinnka.mycamera.stabilization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StabilizationStopDrainTest {
    @Test
    fun steadyStatePipelineRetainsExactlyLookaheadPlusOneImages() {
        val lookahead = DEFAULT_VIDEO_STABILIZATION_LOOKAHEAD
        val feeder = FakeEisFeeder(lookahead)

        feeder.submitImages(300)

        assertEquals(lookahead + 1, feeder.imageFrames - feeder.resultSequence.toInt())
    }

    @Test
    fun stopDrainEmitsEveryInFlightPreStopSequenceExactlyOnce() {
        val lookahead = DEFAULT_VIDEO_STABILIZATION_LOOKAHEAD
        val feeder = FakeEisFeeder(lookahead)
        feeder.submitImages(240)
        val resultSequenceAtStop = feeder.resultSequence
        feeder.drainThrough(resultSequenceAtStop)
        val target = stabilizationDrainTargetSequence(resultSequenceAtStop, lookahead)

        // These are lookahead source images arriving after Stop; each resolves one pre-stop result.
        feeder.submitImages(lookahead + 1)
        val emitted = feeder.drainThrough(target)

        assertEquals(lookahead + 1, emitted.size)
        assertEquals((resultSequenceAtStop + 1L..target).toList(), emitted)
        assertEquals(emitted.size, emitted.distinct().size)
        assertEquals(target, emitted.last())
    }

    @Test
    fun stopDrainDoesNotEncodeResultsBeyondCapturedTarget() {
        val lookahead = DEFAULT_VIDEO_STABILIZATION_LOOKAHEAD
        val feeder = FakeEisFeeder(lookahead)
        feeder.submitImages(240)
        val resultSequenceAtStop = feeder.resultSequence
        feeder.drainThrough(resultSequenceAtStop)
        val target = stabilizationDrainTargetSequence(resultSequenceAtStop, lookahead)

        feeder.submitImages(lookahead + 8)
        val encoded = feeder.drainThrough(target)
        val postStopEncoded = encoded.count { it > target }

        assertTrue(postStopEncoded <= 1)
        assertEquals(target, encoded.last())
        assertEquals(0, feeder.drainThrough(target).size)
    }

    @Test
    fun pauseDrainPreservesThePrePauseInFlightWindow() {
        val lookahead = DEFAULT_VIDEO_STABILIZATION_LOOKAHEAD
        val feeder = FakeEisFeeder(lookahead)
        feeder.submitImages(90)
        val resultSequenceAtPause = feeder.resultSequence
        feeder.drainThrough(resultSequenceAtPause)
        val target = stabilizationDrainTargetSequence(resultSequenceAtPause, lookahead)

        feeder.submitImages(lookahead + 1)
        val emittedAtPause = feeder.drainThrough(target)

        assertEquals(lookahead + 1, emittedAtPause.size)
        assertEquals(target, emittedAtPause.last())
    }

    private class FakeEisFeeder(private val lookaheadFrames: Int) {
        var imageFrames: Int = 0
            private set
        var resultSequence: Long = 0L
            private set
        private val queuedResults = mutableListOf<Long>()

        fun submitImages(count: Int) {
            repeat(count) {
                imageFrames += 1
                if (imageFrames > lookaheadFrames + 1) {
                    resultSequence += 1L
                    queuedResults += resultSequence
                }
            }
        }

        fun drainThrough(targetSequence: Long): List<Long> {
            val accepted = queuedResults.filter { it <= targetSequence }
            queuedResults.removeAll(accepted.toSet())
            return accepted
        }
    }
}
