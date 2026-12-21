package com.limelight.shell.screens

import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenInsets
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The overview viewer's dock on compact stages (audit P1 #10, prototype `build/audit-protos/viewer-dock` variant B): today's frames where
 * Forward keeps its focus gap to the sound and the name its 120 px, else the count and the name in a caption beside Close with the
 * volume folded into Mute; on every shape and interface size the dock sits on the content area above the hint bar and Close's ring stays
 * out of the 64 px gap. The count ("3 / 12 ·") is about 89 px wide (the prototype's measure).
 */
class DockFitTest {
    private val standard = listOf(TestPanels.ODIN, TestPanels.TWENTY_NINE, TestPanel("Retroid 5", 1920f, 1080f, 400f), TestPanels.FOUR_THREE)
    private val compact = TestPanels.SMALL + TestPanel("split", 960f, 1080f, 369f)

    private fun fit(panel: TestPanel, size: Float = 1f, items: Int = 12): DockFit {
        val plan = panel.plan(size)
        return dockFit(
            plan.stageWidth,
            bottom = dockBottom(plan.stageHeight, 0f, 0f),
            closeTop = dockCloseTop(plan.stageHeight, 0f, 0f, 76f),
            forwardToSound = dockForwardToSound(plan.stageWidth),
            nameRoom = dockTitleColumn(plan.stageWidth, items) - (89f + 10f) - 10f,
        )
    }

    @Test
    fun standardShapesKeepTodaysDock() {
        for (panel in standard) {
            val f = fit(panel)
            assertEquals("$panel", DockLayout.TODAY, f.layout)
            assertFalse("$panel", f.muteOnly)
        }
    }

    @Test
    fun compactShapesTakeTheCaptionAndMuteOnly() {
        for (panel in compact) for (items in listOf(3, 12)) {
            val f = fit(panel, items = items)
            assertEquals("$panel", DockLayout.CAPTION, f.layout)
            assertTrue("$panel", f.muteOnly)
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
        for (panel in standard + compact) for (size in TestPanels.SIZES) {
            val f = fit(panel, size)
            // Play's ring ends the rule's gap above the hint glyphs
            assertEquals("$panel at $size", ScreenInsets.footerContent(ScreenFooter.HINT_BAR, 0f) + ScreenInsets.GAP_BOTTOM, f.bottom - dockRingReach(124f), .01f)
        }
    }

    @Test
    fun closesRingStaysOutOfTheTopGap() {
        for (panel in standard + compact) for (size in TestPanels.SIZES) {
            val f = fit(panel, size)
            assertTrue("$panel at $size", f.closeTop - dockRingReach(76f) >= ScreenInsets.GAP_TOP - .01f)
            assertEquals(71.04f, f.closeTop, .01f)
        }
    }
}
