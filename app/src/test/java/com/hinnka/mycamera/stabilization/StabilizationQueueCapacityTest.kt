package com.hinnka.mycamera.stabilization

import org.junit.Assert.assertEquals
import org.junit.Test

class StabilizationQueueCapacityTest {
    @Test
    fun imageBufferCoversMaximumSelectableLookaheadAndHeadroom() {
        assertEquals(
            MAX_VIDEO_STABILIZATION_LOOKAHEAD + RealtimeStabilizationCoordinator.STABILIZATION_IMAGE_BUFFER_HEADROOM,
            RealtimeStabilizationCoordinator.MAX_BUFFERED_STABILIZATION_IMAGES,
        )
    }

    @Test
    fun imageReaderCanHoldBufferedImagesAndTwoInFlightLeases() {
        assertEquals(
            RealtimeStabilizationCoordinator.MAX_BUFFERED_STABILIZATION_IMAGES + 2,
            RealtimeStabilizationCoordinator.STABILIZATION_IMAGE_READER_MAX_IMAGES,
        )
    }

    @Test
    fun sharedResultHistoryWaitsForTheSlowestActiveSession() {
        assertEquals(12L, minimumConsumedNativeResultSequence(listOf(15L, 12L, 18L)))
        assertEquals(20L, minimumConsumedNativeResultSequence(listOf(20L, 20L)))
        assertEquals(null, minimumConsumedNativeResultSequence(emptyList()))
    }
}
