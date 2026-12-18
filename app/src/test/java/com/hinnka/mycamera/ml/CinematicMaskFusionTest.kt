package com.hinnka.mycamera.ml

import org.junit.Assert.assertTrue
import org.junit.Test

class CinematicMaskFusionTest {
    @Test
    fun hairConfidenceAddsEdgeDetailWithoutReducingBaseMask() {
        val baseValues = FloatArray(16) { index -> if (index in 5..10) 0.8f else 0f }
        val hairValues = FloatArray(16) { index -> if (index in 2..4) 0.95f else 0f }
        val merged = mergeCinematicSubjectMasks(
            SubjectMask(4, 4, baseValues),
            SubjectMask(4, 4, hairValues),
        )

        assertTrue(merged.values[6] >= baseValues[6])
        assertTrue(merged.values[3] > 0.8f)
        assertTrue(merged.values[0] < 0.1f)
    }
}
