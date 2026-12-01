package com.hinnka.mycamera.ui.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomPresetOptionsTest {

    @Test
    fun detectedHalfXUltraWideReplacesHardCodedPointSixPreset() {
        assertEquals(
            listOf(0.5f, 1f, 2f, 3f),
            buildVisibleZoomPresets(
                detectedZoomStops = listOf(0.5f, 1f, 2f),
                minZoom = 0.5f,
                maxZoom = 3f,
                includeExtendedDigitalPresets = false,
            ),
        )
    }

    @Test
    fun deviceSpecificUltraWideRatioIsShownExactly() {
        assertEquals(
            listOf(0.7f, 1f, 2f, 3f),
            buildVisibleZoomPresets(
                detectedZoomStops = listOf(0.7f, 1f, 2f),
                minZoom = 0.7f,
                maxZoom = 3f,
                includeExtendedDigitalPresets = false,
            ),
        )
    }

    @Test
    fun pointSixRemainsFallbackWhenNoSubOneStopIsDiscovered() {
        assertEquals(
            listOf(0.6f, 1f, 2f, 3f),
            buildVisibleZoomPresets(
                detectedZoomStops = listOf(1f, 2f),
                minZoom = 0.6f,
                maxZoom = 3f,
                includeExtendedDigitalPresets = false,
            ),
        )
    }

    @Test
    fun presetListRespectsPositionLockRangeAndRejectsInvalidStops() {
        assertEquals(
            listOf(1f, 1.5f),
            buildVisibleZoomPresets(
                detectedZoomStops = listOf(0.5f, 1f, 1.5f, 3f, Float.NaN),
                minZoom = 1f,
                maxZoom = 1.5f,
                includeExtendedDigitalPresets = true,
            ),
        )
    }

    @Test
    fun labelsShowTheActualUltraWideRatioWithoutLeadingZero() {
        assertEquals(".5", formatZoomPresetLabel(0.5f))
        assertEquals(".7", formatZoomPresetLabel(0.7f))
        assertEquals(".6", formatZoomPresetLabel(0.6f))
        assertEquals("1", formatZoomPresetLabel(1f))
        assertEquals("1.5", formatZoomPresetLabel(1.5f))
    }
}
