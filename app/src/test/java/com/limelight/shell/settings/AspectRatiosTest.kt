package com.limelight.shell.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stream's aspect ratio filters the resolutions and picks a fitting one when it changes (owner, 2026-12-01). */
class AspectRatiosTest {
    @Test fun everyRatioOffersTheFourStepsInItsShape() {
        assertEquals(listOf("1280x720", "1920x1080", "2560x1440", "3840x2160"), AspectRatios.resolutions("16:9", 1920, 1080))
        assertEquals(listOf("1280x800", "1920x1200", "2560x1600", "3840x2400"), AspectRatios.resolutions("16:10", 1920, 1080))
        assertEquals(listOf("1720x720", "2560x1080", "3440x1440", "5120x2160"), AspectRatios.resolutions("21:9", 1920, 1080))
        AspectRatios.resolutions("4:3", 1920, 1080).forEach { r ->
            val (w, h) = r.split('x').map(String::toInt); assertTrue(r, kotlin.math.abs(w.toDouble() / h - 4.0 / 3) < .01)
        }
    }

    @Test fun deviceNativeIsTheFourStepsInTheScreensShapePlusTheScreen() {
        assertEquals(listOf("1280x720", "1920x1080", "2560x1440", "3840x2160"), AspectRatios.resolutions("native", 1920, 1080))
        // A 20:9 phone keeps the steps' heights; a 16:10 tablet keeps their widths
        assertEquals(listOf("1600x720", "2400x1080", "3200x1440", "4800x2160"), AspectRatios.resolutions("native", 2400, 1080))
        assertEquals(listOf("1280x800", "1728x1080", "1920x1200", "2560x1600", "3840x2400"), AspectRatios.resolutions("native", 2560, 1600))
        assertTrue("2340x1080" in AspectRatios.resolutions("native", 2340, 1080))
    }

    @Test fun theNativeLabelNamesTheScreensShape() {
        assertEquals("16:9", AspectRatios.label(1920, 1080))
        assertEquals("16:10", AspectRatios.label(2560, 1600))
        assertEquals("20:9", AspectRatios.label(2400, 1080))
        assertEquals("19.5:9", AspectRatios.label(2340, 1080))
        assertEquals("21:9", AspectRatios.label(3440, 1440))
    }

    @Test fun aNewRatioKeepsTheWidthElseTheNearestHeight() {
        val ultrawide = AspectRatios.resolutions("21:9", 1920, 1080)
        assertEquals("2560x1080", AspectRatios.closest("1920x1080", ultrawide))
        assertEquals("3440x1440", AspectRatios.closest("3440x1440", ultrawide))
        // 1080p to 16:10 keeps the width: 1920 x 1200
        assertEquals("1920x1200", AspectRatios.closest("1920x1080", AspectRatios.resolutions("16:10", 1920, 1080)))
        assertEquals("1920x1440", AspectRatios.closest("1920x1080", AspectRatios.resolutions("4:3", 1920, 1080)))
        // A tie of heights takes the larger
        assertEquals("1280x800", AspectRatios.closest("1366x760", listOf("1280x720", "1280x800")))
        assertEquals("1920 × 1200", AspectRatios.name("1920x1200"))
    }

    /** A PC's encoder and 4:2:0 PyroWave take no odd size: a screen or window with an odd side is offered one pixel smaller. */
    @Test fun everySizeIsEvenOnAScreenWithAnOddSide() {
        val screens = listOf(2853 to 2007, 2556 to 1179, 2436 to 1125, 1507 to 1135, 3023 to 1965)
        for ((w, h) in screens) for (aspect in listOf("native", AspectRatios.ALL, "16:9", "3:2")) {
            val list = AspectRatios.resolutions(aspect, w, h)
            list.forEach { r -> assertTrue("$aspect on ${w}x$h: $r", r.split('x').all { it.toInt() % 2 == 0 }) }
            for (large in listOf(false, true)) {
                val picked = AspectRatios.defaultResolution(w, h, large, list)!!
                assertTrue(picked, picked.split('x').all { it.toInt() % 2 == 0 })
            }
        }
        assertTrue("2852x2006" in AspectRatios.resolutions("native", 2853, 2007))
        assertEquals("2852x2006", AspectRatios.even("2853x2007"))
        assertEquals("2x2", AspectRatios.even("1x1"))
        assertEquals("720p", AspectRatios.even("720p"))
    }

    @Test fun allHoldsEveryRatioSoDeviceRulesNeverDropASavedResolution() {
        val all = AspectRatios.resolutions(AspectRatios.ALL, 2400, 1080)
        listOf("854x480", "1920x1080", "2560x1080", "1920x1200", "1920x1440", "2400x1080").forEach { assertTrue(it, it in all) }
    }
}
