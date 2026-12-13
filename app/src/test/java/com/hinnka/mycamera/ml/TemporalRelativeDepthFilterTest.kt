package com.hinnka.mycamera.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemporalRelativeDepthFilterTest {

    @Test
    fun smallDepthChangesAreSmoothed() {
        val filter = TemporalRelativeDepthFilter()
        filter.update(RelativeDepthMap(2, 1, floatArrayOf(0.2f, 0.3f)))

        val next = filter.update(RelativeDepthMap(2, 1, floatArrayOf(0.3f, 0.4f)))

        assertTrue(next.values[0] > 0.2f)
        assertTrue(next.values[0] < 0.3f)
        assertTrue(next.values[1] > 0.3f)
        assertTrue(next.values[1] < 0.4f)
    }

    @Test
    fun largeDepthChangesAreFollowedQuickly() {
        val filter = TemporalRelativeDepthFilter()
        filter.update(RelativeDepthMap(1, 1, floatArrayOf(0.1f)))

        val next = filter.update(RelativeDepthMap(1, 1, floatArrayOf(0.9f)))

        assertTrue(next.values[0] > 0.75f)
        assertTrue(next.values[0] < 0.9f)
    }

    @Test
    fun resetDiscardsPreviousFrameState() {
        val filter = TemporalRelativeDepthFilter()
        filter.update(RelativeDepthMap(1, 1, floatArrayOf(0.1f)))
        filter.reset()

        val next = filter.update(RelativeDepthMap(1, 1, floatArrayOf(0.9f)))

        assertEquals(0.9f, next.values[0], 0.0001f)
    }

    @Test
    fun nonFiniteValuesAreMadeSafe() {
        val filter = TemporalRelativeDepthFilter()
        val next = filter.update(RelativeDepthMap(2, 1, floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY)))

        assertEquals(0.5f, next.values[0], 0.0001f)
        assertEquals(0.5f, next.values[1], 0.0001f)
    }
}
