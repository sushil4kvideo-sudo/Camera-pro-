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
    fun stopDrainEmitsEveryInFlightPreStopImageExactlyOnce() {
        val lookahead = DEFAULT_VIDEO_STABILIZATION_LOOKAHEAD
        val feeder = FakeEisFeeder(lookahead)
        feeder.submitImages(240)
        val sequenceAtStop = feeder.resultSequence
        val lastPreStopImage = feeder.imageFrames
        feeder.drainThrough(sequenceAtStop)
        val target = stabilizationDrainTargetSequence(sequenceAtStop, lookahead)

        // The next lookahead+1 camera images release only source images captured before Stop.
        feeder.submitImages(lookahead + 1)
        val emitted = feeder.drainThrough(target)

        assertEquals(lookahead + 1, emitted.size)
        assertEquals(
            (lastPreStopImage - lookahead..lastPreStopImage).toList(),
            emitted.map { it.sourceImage },
        )
        assertEquals(emitted.size, emitted.map { it.sourceImage }.distinct().size)
        assertTrue(emitted.all { it.sequence <= target })
    }

    @Test
    fun stopDrainDoesNotEncodePostStopImagesBeyondCapturedTarget() {
        val lookahead = DEFAULT_VIDEO_STABILIZATION_LOOKAHEAD
        val feeder = FakeEisFeeder(lookahead)
        feeder.submitImages(240)
        val sequenceAtStop = feeder.resultSequence
        val lastPreStopImage = feeder.imageFrames
        feeder.drainThrough(sequenceAtStop)
        val target = stabilizationDrainTargetSequence(sequenceAtStop, lookahead)

        // Flush the pre-stop window, then make the first post-stop source image result-ready.
        feeder.submitImages(lookahead + 2)
        val encoded = feeder.drainThrough(target)
        val postStopEncoded = encoded.count { it.sourceImage > lastPreStopImage }

        assertEquals(lookahead + 1, encoded.size)
        assertEquals(0, postStopEncoded)
        assertEquals(0, feeder.drainThrough(target).size)
    }

    @Test
    fun pauseDrainPreservesThePrePauseInFlightWindow() {
        val lookahead = DEFAULT_VIDEO_STABILIZATION_LOOKAHEAD
        val feeder = FakeEisFeeder(lookahead)
        feeder.submitImages(90)
        val sequenceAtPause = feeder.resultSequence
        val lastPrePauseImage = feeder.imageFrames
        feeder.drainThrough(sequenceAtPause)
        val target = stabilizationDrainTargetSequence(sequenceAtPause, lookahead)

        feeder.submitImages(lookahead + 1)
        val emittedAtPause = feeder.drainThrough(target)

        assertEquals(lookahead + 1, emittedAtPause.size)
        assertTrue(emittedAtPause.all { it.sourceImage <= lastPrePauseImage })
        assertEquals(target, emittedAtPause.last().sequence)
    }

    private data class EmittedFrame(
        val sequence: Long,
        val sourceImage: Int,
    )

    private class FakeEisFeeder(private val lookaheadFrames: Int) {
        var imageFrames: Int = 0
            private set
        var resultSequence: Long = 0L
            private set
        private val queuedResults = mutableListOf<EmittedFrame>()

        fun submitImages(count: Int) {
            repeat(count) {
                imageFrames += 1
                if (imageFrames > lookaheadFrames + 1) {
                    resultSequence += 1L
                    queuedResults += EmittedFrame(
                        sequence = resultSequence,
                        sourceImage = imageFrames - lookaheadFrames - 1,
                    )
                }
            }
        }

        fun drainThrough(targetSequence: Long): List<EmittedFrame> {
            val accepted = queuedResults.filter { it.sequence <= targetSequence }
            queuedResults.removeAll(accepted.toSet())
            return accepted
        }
    }
}
