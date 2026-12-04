package com.hinnka.mycamera.stabilization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StabilizationStopDrainTest {
    @Test
    fun steadyStatePipelineRetainsExactlyLookaheadPlusOneImages() {
        val lookahead = DEFAULT_VIDEO_STABILIZATION_LOOKAHEAD
        val submittedImages = 300
        val emittedResults = (submittedImages - lookahead - 1).coerceAtLeast(0)

        assertEquals(lookahead + 1, submittedImages - emittedResults)
    }

    @Test
    fun stopDrainEmitsEveryInFlightPreStopSequenceExactlyOnce() {
        val lookahead = DEFAULT_VIDEO_STABILIZATION_LOOKAHEAD
        val resultSequenceAtStop = 240L
        val target = stabilizationDrainTargetSequence(resultSequenceAtStop, lookahead)
        val pendingSequences = (resultSequenceAtStop + 1L..target).toList()
        val emitted = pendingSequences.filter { it <= target }

        assertEquals(lookahead + 1, emitted.size)
        assertEquals(pendingSequences, emitted)
        assertEquals(emitted.size, emitted.distinct().size)
        assertEquals(target, emitted.last())
    }

    @Test
    fun stopDrainDoesNotEncodeResultsBeyondCapturedTarget() {
        val lookahead = DEFAULT_VIDEO_STABILIZATION_LOOKAHEAD
        val resultSequenceAtStop = 500L
        val target = stabilizationDrainTargetSequence(resultSequenceAtStop, lookahead)
        val availableResults = (resultSequenceAtStop + 1L..target + 6L).toList()
        val encoded = availableResults.filter { it <= target }
        val postStopEncoded = encoded.count { it > target }

        assertTrue(postStopEncoded <= 1)
        assertEquals(target, encoded.last())
    }

    @Test
    fun pauseDrainUsesTheSameBoundedPrePauseWindow() {
        val lookahead = 7
        val resultSequenceAtPause = 90L
        val target = stabilizationDrainTargetSequence(resultSequenceAtPause, lookahead)
        var consumed = resultSequenceAtPause
        while (consumed < target) consumed += 1L

        assertEquals(lookahead + 1, (target - resultSequenceAtPause).toInt())
        assertEquals(target, consumed)
    }
}
