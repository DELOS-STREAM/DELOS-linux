package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import com.limelight.shell.system.BatteryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The status bar's battery (Steam Deck, 2026-12-19: a charging 61 % read as a red battery over Carrion's red hero). */
class BatteryLookTest {
    @Test
    fun `the charge is red only when low and not charging`() {
        assertFalse(BatteryStatus(.61f, charging = true).low)
        assertFalse(BatteryStatus(.61f, charging = false).low)
        assertFalse(BatteryStatus(.10f, charging = true).low)
        assertTrue(BatteryStatus(.20f, charging = false).low)
        assertTrue(BatteryStatus(.05f, charging = false).low)
    }

    @Test
    fun `the empty well is opaque and neutral, so no art shows through it as a colour`() {
        // The dark theme's text (near white with a hint of the palette) and the light theme's (near black)
        for (text in listOf(Color(0xFFF2F4FA), Color(0xFF14161C))) {
            val well = batteryWell(text)
            assertEquals(1f, well.alpha, 0f)
            assertTrue("$well is no grey", abs(well.red - well.green) < .03f && abs(well.green - well.blue) < .03f)
        }
        // Dark under light text, light under dark text: the outline and the green stand out of it
        assertTrue(batteryWell(Color(0xFFF2F4FA)).red < .3f)
        assertTrue(batteryWell(Color(0xFF14161C)).red > .7f)
    }
}
