package com.hinnka.mycamera.ui.camera

/**
 * Position Lock can be enabled during a normal recording. Once active, keep it
 * latched for the remainder of that take because changing back would switch the
 * encoder between different camera-input topologies.
 */
internal fun canTogglePositionLockDuringRecording(
    isRecording: Boolean,
    isProcessing: Boolean,
    positionLockActive: Boolean,
): Boolean {
    if (isProcessing) return false
    return !isRecording || !positionLockActive
}
