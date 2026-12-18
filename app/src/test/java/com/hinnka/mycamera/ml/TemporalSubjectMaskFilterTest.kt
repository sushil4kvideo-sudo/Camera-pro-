package com.hinnka.mycamera.ml

import org.junit.Assert.assertTrue
import org.junit.Test

class TemporalSubjectMaskFilterTest {
    @Test
    fun translatedSilhouetteIsWarpedBeforeSmoothing() {
        val width = 96
        val height = 64
        val previousLuma = texturedScene(width, height, 20)
        val currentLuma = texturedScene(width, height, 23)
        val previousMask = rectangularMask(width, height, 20, 52)
        val currentMask = rectangularMask(width, height, 23, 55)
        val filter = TemporalSubjectMaskFilter()

        filter.update(previousMask, previousLuma, width, height)
        val stabilized = filter.update(currentMask, currentLuma, width, height)

        assertTrue("old silhouette must not trail behind", stabilized.values[30 * width + 21] < 0.25f)
        assertTrue("current subject should stay filled", stabilized.values[30 * width + 35] > 0.75f)
    }

    @Test
    fun resetClearsThePreviousMaskAndMotionGuide() {
        val width = 40
        val height = 32
        val filter = TemporalSubjectMaskFilter()
        val luma = FloatArray(width * height) { 0.2f }
        val first = rectangularMask(width, height, 4, 20)
        val second = rectangularMask(width, height, 20, 36)

        filter.update(first, luma, width, height)
        filter.reset()
        val result = filter.update(second, luma, width, height)

        assertTrue(result.values[16 * width + 28] > 0.99f)
        assertTrue(result.values[16 * width + 8] < 0.01f)
    }

    private fun rectangularMask(width: Int, height: Int, left: Int, right: Int): SubjectMask {
        val values = FloatArray(width * height)
        for (y in 8 until height - 8) {
            for (x in left until right) values[y * width + x] = 1f
        }
        return SubjectMask(width, height, values)
    }

    private fun texturedScene(width: Int, height: Int, subjectLeft: Int): FloatArray {
        return FloatArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if (x in subjectLeft until subjectLeft + 32 && y in 8 until height - 8) {
                val localX = x - subjectLeft
                (((localX * 37 + y * 71 + localX * y * 3) % 100) / 100f) * 0.7f + 0.15f
            } else {
                0.08f
            }
        }
    }
}
