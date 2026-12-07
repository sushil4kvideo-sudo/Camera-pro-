package com.hinnka.mycamera.ui.camera

/**
 * Position Lock can be switched in either direction while a take is recording.
 * Finalization is the only recording state in which the control must be disabled.
 */
internal fun canTogglePositionLockDuringRecording(
    isProcessing: Boolean,
): Boolean = !isProcessing
