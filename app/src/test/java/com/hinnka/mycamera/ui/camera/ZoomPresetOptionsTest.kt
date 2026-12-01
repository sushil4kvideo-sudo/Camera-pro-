package com.hinnka.mycamera.ui.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomPresetOptionsTest {

    @Test
    fun horizontalZoomBarShowsOnlyBasePresetsBelowThreeX() {
        assertEquals(
            listOf(0.7f, 1f, 2f, 3f),
            buildVisibleZoomPresets(
                minZoom = 0.5f,
                maxZoom = 20f,
                includeExtendedDigitalPresets = false,
            ),
        )
    }

    @Test
    fun horizontalZoomBarAddsFiveXAndTenXAtThreeXOrAbove() {
        assertEquals(
            listOf(0.7f, 1f, 2f, 3f, 5f, 10f),
            buildVisibleZoomPresets(
                minZoom = 0.5f,
                maxZoom = 20f,
                includeExtendedDigitalPresets = true,
            ),
        )
    }

    @Test
    fun extendedPresetsStillRespectPositionLockCropRange() {
        assertEquals(
            listOf(2f, 3f, 5f, 10f),
            buildVisibleZoomPresets(
                minZoom = 1.5f,
                maxZoom = 10f,
                includeExtendedDigitalPresets = true,
            ),
        )
    }

    @Test
    fun presetsRespectMaximumZoom() {
        assertEquals(
            listOf(0.7f, 1f, 2f, 3f, 5f),
            buildVisibleZoomPresets(
                minZoom = 0.7f,
                maxZoom = 6f,
                includeExtendedDigitalPresets = true,
            ),
        )
    }

    @Test
    fun labelsUseCompactPresetText() {
        assertEquals(".7", formatZoomPresetLabel(0.7f))
        assertEquals("1", formatZoomPresetLabel(1f))
        assertEquals("2", formatZoomPresetLabel(2f))
        assertEquals("3", formatZoomPresetLabel(3f))
        assertEquals("5", formatZoomPresetLabel(5f))
        assertEquals("10", formatZoomPresetLabel(10f))
    }
}
