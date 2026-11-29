package com.hinnka.mycamera.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnhancedStabilizationYuvSelectionTest {

    @Test
    fun selectsSmallestCadenceQualifiedStreamThatCanProduceFullUhdFrame() {
        val selected = selectCadenceQualifiedEisInputCandidate(
            candidates = listOf(
                EnhancedStabilizationYuvCandidate(4096, 3072, 30_000_000L),
                EnhancedStabilizationYuvCandidate(3840, 2160, 31_000_000L),
                EnhancedStabilizationYuvCandidate(2560, 1440, 20_000_000L),
            ),
            outputWidth = 2160,
            outputHeight = 3840,
        )

        assertEquals(EnhancedStabilizationYuvCandidate(3840, 2160, 31_000_000L), selected)
    }

    @Test
    fun preservesHighestAvailableDetailWhenNoStreamCanProduceFullOutput() {
        val selected = selectCadenceQualifiedEisInputCandidate(
            candidates = listOf(
                EnhancedStabilizationYuvCandidate(1920, 1080, 15_000_000L),
                EnhancedStabilizationYuvCandidate(2560, 1440, 30_000_000L),
            ),
            outputWidth = 2160,
            outputHeight = 3840,
        )

        assertEquals(EnhancedStabilizationYuvCandidate(2560, 1440, 30_000_000L), selected)
    }

    @Test
    fun prefersCloserAspectRatioWhenFullResolutionCandidatesHaveEqualArea() {
        val selected = selectCadenceQualifiedEisInputCandidate(
            candidates = listOf(
                EnhancedStabilizationYuvCandidate(4000, 2250, 30_000_000L),
                EnhancedStabilizationYuvCandidate(3840, 2343, 31_000_000L),
            ),
            outputWidth = 2160,
            outputHeight = 3840,
        )

        assertEquals(EnhancedStabilizationYuvCandidate(4000, 2250, 30_000_000L), selected)
    }

    @Test
    fun returnsNullWhenNoCadenceQualifiedStreamExists() {
        assertNull(
            selectCadenceQualifiedEisInputCandidate(
                candidates = emptyList(),
                outputWidth = 2160,
                outputHeight = 3840,
            ),
        )
    }
}
