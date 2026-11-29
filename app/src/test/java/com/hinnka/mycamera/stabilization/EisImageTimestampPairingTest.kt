package com.hinnka.mycamera.stabilization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EisImageTimestampPairingTest {

    @Test
    fun logicalCaptureTimestampIsTheImageReaderPairingKey() {
        assertEquals(
            1_000_000_000L,
            resolveEisImageMatchingTimestampNs(
                logicalTimestampNs = 1_000_000_000L,
                physicalTimestampNs = 1_005_000_000L,
            ),
        )
    }

    @Test
    fun physicalTimestampIsOnlyUsedWhenLogicalTimestampIsUnavailable() {
        assertEquals(
            2_000_000_000L,
            resolveEisImageMatchingTimestampNs(
                logicalTimestampNs = null,
                physicalTimestampNs = 2_000_000_000L,
            ),
        )
        assertEquals(
            2_000_000_000L,
            resolveEisImageMatchingTimestampNs(
                logicalTimestampNs = 0L,
                physicalTimestampNs = 2_000_000_000L,
            ),
        )
    }

    @Test
    fun rejectsUnavailableTimestamps() {
        assertNull(resolveEisImageMatchingTimestampNs(null, null))
        assertNull(resolveEisImageMatchingTimestampNs(0L, -1L))
    }
}
