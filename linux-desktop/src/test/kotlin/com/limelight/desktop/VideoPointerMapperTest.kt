// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.preferences.PreferenceConfiguration.ScaleMode
import com.limelight.desktop.input.VideoPointerMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoPointerMapperTest {
    @Test fun mapsFitContentAndClampsLetterboxBars() {
        assertEquals(VideoPointerMapper.Point(960, 540), VideoPointerMapper.map(960f, 540f, 1920f, 1080f, 1920, 1080))
        assertEquals(VideoPointerMapper.Point(0, 0), VideoPointerMapper.map(0f, 0f, 1920f, 1080f, 1920, 1080))
        assertEquals(VideoPointerMapper.Point(960, 0), VideoPointerMapper.map(960f, 0f, 1920f, 1080f, 1920, 1080))
    }

    @Test fun respectsHorizontalLetterboxingForTallViewports() {
        assertEquals(VideoPointerMapper.Point(0, 540), VideoPointerMapper.map(100f, 500f, 2000f, 1000f, 1920, 1080))
        assertEquals(VideoPointerMapper.Point(1919, 540), VideoPointerMapper.map(1900f, 500f, 2000f, 1000f, 1920, 1080))
        assertNull(VideoPointerMapper.map(0f, 0f, 0f, 100f, 1920, 1080))
    }

    @Test fun fillCropsAndStretchFillsTheView() {
        // A 16:9 picture in a 16:10 view (1280 × 800, the Steam Deck): FILL scales by the height and crops the sides
        val fill = VideoPointerMapper.area(1280f, 800f, 1920, 1080, ScaleMode.FILL)!!
        assertEquals(800f, fill.height, 0.01f)
        assertEquals(1920f * 800f / 1080f, fill.width, 0.01f)
        assertEquals((1280f - fill.width) / 2f, fill.left, 0.01f)
        assertEquals(VideoPointerMapper.Point(960, 540), VideoPointerMapper.map(640.5f, 400.5f, 1280f, 800f, 1920, 1080, ScaleMode.FILL))
        // The view's left edge is past the picture's cropped left edge, not at its first column
        assertTrue(VideoPointerMapper.map(0f, 400f, 1280f, 800f, 1920, 1080, ScaleMode.FILL)!!.x > 0)
        // STRETCH: the view's corners are the picture's corners
        assertEquals(VideoPointerMapper.Point(0, 0), VideoPointerMapper.map(0f, 0f, 1280f, 800f, 1920, 1080, ScaleMode.STRETCH))
        assertEquals(VideoPointerMapper.Point(1919, 1079), VideoPointerMapper.map(1279.9f, 799.9f, 1280f, 800f, 1920, 1080, ScaleMode.STRETCH))
        // FIT letterboxes the same picture top and bottom
        val fit = VideoPointerMapper.area(1280f, 800f, 1920, 1080, ScaleMode.FIT)!!
        assertEquals(listOf(0f, 40f, 1280f, 720f), listOf(fit.left, fit.top, fit.width, fit.height).map { Math.round(it * 100) / 100f })
    }

    @Test fun topAlignmentKeepsPictureAndAbsoluteInputInTheSameGeometry() {
        val top = VideoPointerMapper.area(1280f, 800f, 1920, 1080, ScaleMode.FIT, alignTop = true)!!
        assertEquals(VideoPointerMapper.Area(0f, 0f, 1280f, 720f), top)
        assertEquals(VideoPointerMapper.Point(960, 540), VideoPointerMapper.map(640f, 360f, 1280f, 800f, 1920, 1080, ScaleMode.FIT, true))
        assertEquals(VideoPointerMapper.Point(960, 1079), VideoPointerMapper.map(640f, 799f, 1280f, 800f, 1920, 1080, ScaleMode.FIT, true))
        val fill = VideoPointerMapper.area(1920f, 1080f, 800, 1280, ScaleMode.FILL, true)!!
        assertEquals(0f, fill.top)
        assertEquals(0f, fill.left, 0.001f)
        assertEquals(VideoPointerMapper.Point(400, 225), VideoPointerMapper.map(960.5f, 540.5f, 1920f, 1080f, 800, 1280, ScaleMode.FILL, true))
        assertEquals(VideoPointerMapper.Area(0f, 0f, 1280f, 800f), VideoPointerMapper.area(1280f, 800f, 1920, 1080, ScaleMode.STRETCH, true))
        assertEquals(40f, VideoPointerMapper.area(1280f, 800f, 1920, 1080, ScaleMode.FIT)!!.top)
    }

    @Test fun hdrPlacementCarriesTheSameAlignmentFlagForEveryScaleMode() {
        for (mode in ScaleMode.entries) {
            assertEquals(mode.ordinal, com.limelight.desktop.nativeapi.NativeHdrPresentation.placementMode(mode.ordinal, false))
            assertEquals(mode.ordinal or 0x100, com.limelight.desktop.nativeapi.NativeHdrPresentation.placementMode(mode.ordinal, true))
        }
    }

    @Test fun mouseWheelIsMappedToSignedMoonlightHighResolutionUnits() {
        assertEquals(-120, VideoPointerMapper.wheelRotationToMoonlight(1.0))
        assertEquals(60, VideoPointerMapper.wheelRotationToMoonlight(-0.5))
        assertEquals(0, VideoPointerMapper.wheelRotationToMoonlight(Double.NaN))
        assertEquals(Short.MAX_VALUE.toInt(), VideoPointerMapper.wheelRotationToMoonlight(-1000.0))
    }
}
