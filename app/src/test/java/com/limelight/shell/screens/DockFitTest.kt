package com.limelight.shell.screens

import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The overview viewer's dock on compact stages (audit P1 #10, prototype `build/audit-protos/viewer-dock` variant B): today's frames where
 * Forward keeps its focus gap to the sound and the name its 120 px, else the count and the name in a caption beside Close with the
 * volume folded into Mute; on every shape the dock sits on the content area above the hint bar and Close's ring stays out of the 64 px
 * gap. The count ("3 / 12 ·") is about 89 px wide at 100 % (the prototype's measure), growing with the interface size.
 */
class DockFitTest {
    private class Shape(val width: Float, val height: Float)

    private val standard = mapOf("16:9" to Shape(1920f, 1080f), "20:9" to Shape(2400f, 1080f), "Retroid 5" to Shape(1786f, 1004f),
        "4:3" to Shape(1452f, 1089f))
    private val compact = mapOf("1:1" to Shape(1050.7f, 1050.7f), "Thor" to Shape(1098.6f, 956.8f), "Micro" to Shape(1082.4f, 721.6f),
        "Retroid Mini" to Shape(1107.6f, 830.7f), "split" to Shape(967.4f, 1089f))
    private val scales = listOf(1f, 1.2f, 1.3f)

    private fun fit(shape: Shape, s: Float, items: Int = 12): DockFit = dockFit(
        shape.width,
        bottom = dockBottom(shape.height, s, 0f, 0f),
        closeTop = dockCloseTop(shape.height, s, 0f, 0f, 76f),
        forwardToSound = dockForwardToSound(shape.width),
        nameRoom = dockTitleColumn(shape.width, items) - (89f * s + 10f) - 10f,
    )

    @Test
    fun standardShapesKeepTodaysDock() {
        for ((name, shape) in standard) for (s in scales) {
            val f = fit(shape, s)
            assertEquals("$name $s", DockLayout.TODAY, f.layout)
            assertFalse("$name $s", f.muteOnly)
        }
    }

    @Test
    fun compactShapesTakeTheCaptionAndMuteOnlyAtEverySize() {
        for ((name, shape) in compact) for (s in scales) for (items in listOf(3, 12)) {
            val f = fit(shape, s, items)
            assertEquals("$name $s", DockLayout.CAPTION, f.layout)
            assertTrue("$name $s", f.muteOnly)
        }
    }

    @Test
    fun forwardToMuteIsMeasuredFromTheStageWidth() {
        assertEquals(416f, dockForwardToSound(1920f), .01f)
        assertEquals(656f, dockForwardToSound(2400f), .01f)
        assertEquals(182f, dockForwardToSound(1452f), .01f)
        assertEquals(27.36f, DOCK_FORWARD_GAP, .01f)
        assertTrue(dockForwardToSound(1098.6f) < DOCK_FORWARD_GAP)
    }

    @Test
    fun theDockSitsOnTheContentAreaAboveTheHintBar() {
        for (shape in standard.values + compact.values) for (s in scales) {
            val f = fit(shape, s)
            // Play's ring ends the rule's gap above the hint glyphs
            assertEquals(ScreenInsets.footerContent(ScreenFooter.HINT_BAR, s, 0f) + ScreenInsets.GAP_BOTTOM, f.bottom - dockRingReach(124f), .01f)
        }
    }

    @Test
    fun closesRingStaysOutOfTheTopGap() {
        for (shape in standard.values + compact.values) for (s in scales) {
            val f = fit(shape, s)
            assertTrue(f.closeTop - dockRingReach(76f) >= ScreenInsets.GAP_TOP - .01f)
            assertEquals(71.04f, f.closeTop, .01f)
        }
    }
}
