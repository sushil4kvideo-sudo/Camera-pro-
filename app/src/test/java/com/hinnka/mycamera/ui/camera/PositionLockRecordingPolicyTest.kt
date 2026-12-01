package com.hinnka.mycamera.ui.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionLockRecordingPolicyTest {

    @Test
    fun canEnablePositionLockWhileRecording() {
        assertTrue(
            canTogglePositionLockDuringRecording(
                isRecording = true,
                isProcessing = false,
                positionLockActive = false,
            )
        )
    }

    @Test
    fun cannotDisablePositionLockUntilRecordingEnds() {
        assertFalse(
            canTogglePositionLockDuringRecording(
                isRecording = true,
                isProcessing = false,
                positionLockActive = true,
            )
        )
    }

    @Test
    fun cannotToggleWhileRecordingIsFinalizing() {
        assertFalse(
            canTogglePositionLockDuringRecording(
                isRecording = false,
                isProcessing = true,
                positionLockActive = false,
            )
        )
    }

    @Test
    fun normalIdleToggleRemainsAvailable() {
        assertTrue(
            canTogglePositionLockDuringRecording(
                isRecording = false,
                isProcessing = false,
                positionLockActive = false,
            )
        )
        assertTrue(
            canTogglePositionLockDuringRecording(
                isRecording = false,
                isProcessing = false,
                positionLockActive = true,
            )
        )
    }
}
