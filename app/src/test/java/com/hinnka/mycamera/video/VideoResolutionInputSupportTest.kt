package com.hinnka.mycamera.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoResolutionInputSupportTest {
    @Test
    fun defines2kQhdOutputAs1440By2560Portrait() {
        assertEquals("2K", VideoResolutionPreset.QHD_1440P.displayName)
        assertEquals(1440, VideoResolutionPreset.QHD_1440P.shortEdge)
        assertEquals(2560, VideoResolutionPreset.QHD_1440P.longEdge)
    }

    @Test
    fun acceptsNativeUhdCameraInput() {
        assertTrue(VideoCapabilitiesResolver.supportsUhdOutputFromCameraInput(4000, 3000))
    }

    @Test
    fun identifiesNative8Point3Mp16By9Input() {
        assertTrue(VideoCapabilitiesResolver.isNear8MpInputSize(3840, 2160))
    }

    @Test
    fun identifiesEightMpFourThreeInputAs8Point3MpClassFallback() {
        assertTrue(VideoCapabilitiesResolver.isNear8MpInputSize(3264, 2448))
    }

    @Test
    fun doesNotClassifyTwelveMpInputAs8Point3Mp() {
        assertFalse(VideoCapabilitiesResolver.isNear8MpInputSize(4000, 3000))
    }

    @Test
    fun doesNotClassifyFullHdInputAs8Point3Mp() {
        assertFalse(VideoCapabilitiesResolver.isNear8MpInputSize(1920, 1080))
    }

    @Test
    fun acceptsEightMpFourThreeFallbackForUhdOutput() {
        // 3264x2448 is a genuine ~8 MP 4:3 stream but its longest edge is below 3840.
        assertTrue(VideoCapabilitiesResolver.supportsUhdOutputFromCameraInput(3264, 2448))
    }

    @Test
    fun rejectsCameraInputBelowEightMpWhenItCannotProvideNativeUhd() {
        assertFalse(VideoCapabilitiesResolver.supportsUhdOutputFromCameraInput(1920, 1080))
    }

    @Test
    fun acceptsEightMpFourThreeYuvSourceForUhdEnhancedStabilization() {
        assertTrue(
            VideoCapabilitiesResolver.supportsEnhancedStabilizationInputForResolution(
                sourceWidth = 3264,
                sourceHeight = 2448,
                preset = VideoResolutionPreset.UHD_2160P,
                outputWidth = 3840,
                outputHeight = 2160,
            )
        )
    }

    @Test
    fun rejectsSixMpYuvSourceForUhdEnhancedStabilization() {
        assertFalse(
            VideoCapabilitiesResolver.supportsEnhancedStabilizationInputForResolution(
                sourceWidth = 3264,
                sourceHeight = 1836,
                preset = VideoResolutionPreset.UHD_2160P,
                outputWidth = 3840,
                outputHeight = 2160,
            )
        )
    }

    @Test
    fun keepsThreeKEnhancedStabilizationSourceNative() {
        assertTrue(
            VideoCapabilitiesResolver.supportsEnhancedStabilizationInputForResolution(
                sourceWidth = 3264,
                sourceHeight = 1836,
                preset = VideoResolutionPreset.THREE_K,
                outputWidth = 3072,
                outputHeight = 1728,
            )
        )
        assertFalse(
            VideoCapabilitiesResolver.supportsEnhancedStabilizationInputForResolution(
                sourceWidth = 1920,
                sourceHeight = 1080,
                preset = VideoResolutionPreset.THREE_K,
                outputWidth = 3072,
                outputHeight = 1728,
            )
        )
    }

    @Test
    fun rejectsEightMpSourcesWithAnIncompatibleAspectRatio() {
        assertFalse(VideoCapabilitiesResolver.supportsUhdOutputFromCameraInput(3552, 2400))
    }

    @Test
    fun yuvInputFrameDurationMustFitRequestedFrameInterval() {
        assertTrue(VideoCapabilitiesResolver.supportsRequestedFps(33_333_333L, 30))
        assertFalse(VideoCapabilitiesResolver.supportsRequestedFps(33_333_334L, 30))
        assertTrue(VideoCapabilitiesResolver.supportsRequestedFps(0L, 30))
    }

    @Test
    fun rejectsInvalidCameraInputDimensions() {
        assertFalse(VideoCapabilitiesResolver.supportsUhdOutputFromCameraInput(0, 2448))
        assertFalse(VideoCapabilitiesResolver.supportsUhdOutputFromCameraInput(3264, 0))
    }
}
