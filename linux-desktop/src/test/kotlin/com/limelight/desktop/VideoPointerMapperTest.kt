// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.VideoPointerMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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

    @Test fun mouseWheelIsMappedToSignedMoonlightHighResolutionUnits() {
        assertEquals(-120, VideoPointerMapper.wheelRotationToMoonlight(1.0))
        assertEquals(60, VideoPointerMapper.wheelRotationToMoonlight(-0.5))
        assertEquals(0, VideoPointerMapper.wheelRotationToMoonlight(Double.NaN))
        assertEquals(Short.MAX_VALUE.toInt(), VideoPointerMapper.wheelRotationToMoonlight(-1000.0))
    }
}
