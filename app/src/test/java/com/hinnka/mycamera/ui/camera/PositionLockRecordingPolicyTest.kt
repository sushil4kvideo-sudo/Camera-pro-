package com.hinnka.mycamera.ui.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionLockRecordingPolicyTest {

    @Test
    fun canEnablePositionLockWhileRecording() {
        assertTrue(canTogglePositionLockDuringRecording(isProcessing = false))
    }

    @Test
    fun canDisablePositionLockWhileRecording() {
        assertTrue(canTogglePositionLockDuringRecording(isProcessing = false))
    }

    @Test
    fun cannotToggleWhileRecordingIsFinalizing() {
        assertFalse(canTogglePositionLockDuringRecording(isProcessing = true))
    }

    @Test
    fun idleToggleRemainsAvailable() {
        assertTrue(canTogglePositionLockDuringRecording(isProcessing = false))
    }
}
