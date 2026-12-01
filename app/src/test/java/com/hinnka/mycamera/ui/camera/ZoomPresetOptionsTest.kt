package com.hinnka.mycamera.ui.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomPresetOptionsTest {

    @Test
    fun horizontalZoomBarAlwaysUsesOnlyTheFourFixedPresets() {
        assertEquals(
            listOf(0.7f, 1f, 2f, 3f),
            buildVisibleZoomPresets(
                minZoom = 0.5f,
                maxZoom = 20f,
            ),
        )
    }

    @Test
    fun hardwareSpecificLensRatiosDoNotBecomeAdditionalPresets() {
        // Device-specific ratios such as 0.5x, 0.6x, 1.5x and 3.5x
        // are intentionally not part of the horizontal preset strip.
        assertEquals(
            listOf(0.7f, 1f, 2f, 3f),
            buildVisibleZoomPresets(
                minZoom = 0.5f,
                maxZoom = 20f,
            ),
        )
    }

    @Test
    fun positionLockStillFiltersPresetsOutsideTheAvailableCropRange() {
        assertEquals(
            listOf(2f, 3f),
            buildVisibleZoomPresets(
                minZoom = 1.5f,
                maxZoom = 3f,
            ),
        )
    }

    @Test
    fun presetListRespectsMaximumZoom() {
        assertEquals(
            listOf(0.7f, 1f, 2f),
            buildVisibleZoomPresets(
                minZoom = 0.7f,
                maxZoom = 2.5f,
            ),
        )
    }

    @Test
    fun labelsUseCompactFixedPresetText() {
        assertEquals(".7", formatZoomPresetLabel(0.7f))
        assertEquals("1", formatZoomPresetLabel(1f))
        assertEquals("2", formatZoomPresetLabel(2f))
        assertEquals("3", formatZoomPresetLabel(3f))
    }
}
