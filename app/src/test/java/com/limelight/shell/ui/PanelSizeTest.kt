package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.hypot

/** The physical size of a dp ([PanelSize]): believable handheld panels give millimetres per dp, everything else counts as unknown. */
class PanelSizeTest {
    private val odinDensity = 369f / 160f

    @Test
    fun theOdinsRealDpiGiveItsMillimetresPerDp() {
        // 1920 px across 152.9 mm: a pixel is 25.4 / 319.9 mm (the axes averaged), a dp 2.306 of them
        val mm = PanelSize.fromDpi(1920, 1080, 318.976f, 320.842f, odinDensity)!!
        assertEquals(25.4f * odinDensity / ((318.976f + 320.842f) / 2f), mm, 1e-5f)
        // Its stage pixel (1920 across its 832.5 dp) is the reference
        assertEquals(StagePlanner.REFERENCE_MM_PER_PX, mm * (1920f / odinDensity) / 1920f, StagePlanner.REFERENCE_MM_PER_PX * .01f)
    }

    @Test
    fun onlyAPanelHeldInTheHandsCounts() {
        // 2.5 to 13.5 inches across
        fun at(inches: Float) = PanelSize.fromDpi(1920, 1080, hypot(1920f, 1080f) / inches, hypot(1920f, 1080f) / inches, 2f)
        assertNull(at(2f))
        assertNull(at(14f))
        assertEquals(25.4f * 2f / (hypot(1920f, 1080f) / 7f), at(7f)!!, 1e-5f)
        // Tablets count, a 13 in one too (the iPad Pro 13 in: 2752 × 2064 at 264 ppi is 13.03 in across): they get the tablet's growth cap
        assertEquals(25.4f * 2f / 264f, PanelSize.fromDpi(2752, 2064, 264f, 264f, 2f)!!, 1e-5f)
        assertEquals(25.4f * 2f / 274f, PanelSize.fromDpi(2560, 1600, 274f, 274f, 2f)!!, 1e-5f)
        // A 55 in TV and a 24 in monitor keep the dp rule
        assertNull(PanelSize.fromDpi(3840, 2160, 80f, 80f, 2f))
        assertNull(PanelSize.fromDpi(1920, 1080, 92f, 92f, 1f))
    }

    @Test
    fun factsThatDisagreeCountAsUnknown() {
        // Axes more than 20 % apart, a real ppi far from the reported density, nothing reported
        assertNull(PanelSize.fromDpi(1920, 1080, 320f, 200f, odinDensity))
        assertNull(PanelSize.fromDpi(1920, 1080, 320f, 320f, 6f))
        assertNull(PanelSize.fromDpi(1920, 1080, 320f, 320f, .9f))
        assertNull(PanelSize.fromDpi(0, 1080, 320f, 320f, odinDensity))
        assertNull(PanelSize.fromDpi(1920, 1080, 0f, 320f, odinDensity))
        assertNull(PanelSize.fromDpi(1920, 1080, 320f, 320f, 0f))
    }

    @Test
    fun anEdidSizeGivesTheSameAsTheDpi() {
        // The Odin's panel as an EDID tells it: 152.9 × 86 mm; the diagonals keep a rotated panel right
        val mm = PanelSize.fromSize(1920, 1080, 152.9f, 86f, odinDensity)!!
        assertEquals(25.4f * odinDensity / 318.976f, mm, .002f)
        assertEquals(mm, PanelSize.fromSize(1080, 1920, 86f, 152.9f, odinDensity)!!, 1e-6f)
        // A monitor, a missing size
        assertNull(PanelSize.fromSize(2560, 1440, 597f, 336f, 1f))
        assertNull(PanelSize.fromSize(1920, 1080, 0f, 0f, odinDensity))
        assertNull(PanelSize.fromSize(1920, 1080, 152.9f, 86f, 0f))
    }
}
