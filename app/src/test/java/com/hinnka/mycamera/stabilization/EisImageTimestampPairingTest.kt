package com.hinnka.mycamera.stabilization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EisImageTimestampPairingTest {

    @Test
    fun logicalOutputPairsAgainstLogicalCaptureTimestampEvenWhenPhysicalResultExists() {
        assertEquals(
            1_000_000_000L,
            resolveEisImageMatchingTimestampNs(
                logicalTimestampNs = 1_000_000_000L,
                physicalTimestampNs = 1_005_000_000L,
                preferPhysicalTimestamp = false,
            ),
        )
    }

    @Test
    fun physicallyRoutedOutputPairsAgainstItsPhysicalCaptureTimestamp() {
        assertEquals(
            2_005_000_000L,
            resolveEisImageMatchingTimestampNs(
                logicalTimestampNs = 2_000_000_000L,
                physicalTimestampNs = 2_005_000_000L,
                preferPhysicalTimestamp = true,
            ),
        )
    }

    @Test
    fun fallsBackToTheOtherTimelineOnlyWhenThePreferredTimestampIsUnavailable() {
        assertEquals(
            2_000_000_000L,
            resolveEisImageMatchingTimestampNs(
                logicalTimestampNs = null,
                physicalTimestampNs = 2_000_000_000L,
                preferPhysicalTimestamp = false,
            ),
        )
        assertEquals(
            2_000_000_000L,
            resolveEisImageMatchingTimestampNs(
                logicalTimestampNs = 0L,
                physicalTimestampNs = 2_000_000_000L,
                preferPhysicalTimestamp = true,
            ),
        )
    }

    @Test
    fun rejectsUnavailableTimestamps() {
        assertNull(resolveEisImageMatchingTimestampNs(null, null, false))
        assertNull(resolveEisImageMatchingTimestampNs(0L, -1L, true))
    }
}
