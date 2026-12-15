package com.limelight.shell

import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Compact statistics notch over the open stream menu (owner, 2026-12-05/06): it hangs from the top edge and stays in view only
 * where it touches no part of the menu on that stage, at every interface scale; elsewhere it hides.
 */
class CompactStatsMenuTest {
    private fun stage(widthPx: Float, heightPx: Float, dpi: Float, textScale: Float): StageMetrics {
        val density = dpi / 160f
        val plan = StagePlanner.plan(widthPx / density, heightPx / density)
        return StageMetrics(plan.dpPerPx, textScale, plan.stageWidth, plan.stageHeight, plan.shape)
    }

    private val scales = listOf(1f, 1.15f, StreamMenuLayout.MAX_TEXT_SCALE)

    /** The Odin (16:9), 21:9, 20:9, 16:10, 3:2 and 4:3 panels: every shape that keeps the prototype's dock. */
    private fun dockShapes(textScale: Float) = listOf(
        "odin" to stage(1920f, 1080f, 369f, textScale), "21:9" to stage(2520f, 1080f, 369f, textScale),
        "20:9" to stage(2400f, 1080f, 400f, textScale), "16:10" to stage(1920f, 1200f, 320f, textScale),
        "3:2" to stage(2160f, 1440f, 360f, textScale), "4:3" to stage(2048f, 1536f, 320f, textScale),
    )

    /** The compact panels of docs/HANDHELD_DEVICES.md. */
    private fun compactShapes(textScale: Float) = listOf(
        "thor bottom" to stage(1240f, 1080f, 420f, textScale), "dds bottom" to stage(960f, 720f, 300f, textScale),
        "cube" to stage(720f, 720f, 255f, textScale), "retroid mini" to stage(1280f, 960f, 430f, textScale),
        "micro" to stage(960f, 640f, 330f, textScale), "dds top" to stage(1200f, 720f, 300f, textScale),
    )

    @Test
    fun itStaysClearOfTheTallestCardAndTheHeadOnEveryDockShape() {
        for (textScale in scales) for ((name, s) in dockShapes(textScale)) {
            assertTrue("$name shape ${s.shape}", s.shape != StageShape.COMPACT)
            val g = DockGeometry.forStage(s)
            val notch = compactStatsBottom(0f)
            assertEquals(StreamMenuLayout.STATS_COMPACT_HEIGHT, notch, 0f)
            // The tallest card a page can have: its top edge is the popover's margin below the stage's top
            val cardTop = popoverCardBottom(s.stageHeight, g) - popoverMaxHeight(s.stageHeight, g)
            assertTrue("$name at $textScale card top $cardTop", notch < cardTop)
            assertTrue("$name at $textScale head top ${dockHeadTop(s.stageHeight, g)}", notch < dockHeadTop(s.stageHeight, g))
            assertTrue("$name at $textScale stays", compactStatsClearOfMenu(safeTop = 0f, stageHeight = s.stageHeight, g = g))
        }
    }

    @Test
    fun aDeepCutoutAtTheTopPushesItIntoTheCardSoItHides() {
        val g = DockGeometry.Standard
        // The notch moves down with the safe inset; the card's margin (120) is from the stage's top
        assertTrue(compactStatsClearOfMenu(safeTop = 55f, stageHeight = 1080f, g = g))
        assertFalse(compactStatsClearOfMenu(safeTop = 56f, stageHeight = 1080f, g = g))
        assertFalse(compactStatsClearOfMenu(safeTop = 90f, stageHeight = 1080f, g = g))
    }

    @Test
    fun onACompactStageTheTallestCardReachesItSoItHides() {
        for (textScale in scales) for ((name, s) in compactShapes(textScale)) {
            assertEquals("$name shape", StageShape.COMPACT, s.shape)
            val g = DockGeometry.forStage(s)
            assertTrue("$name card top", popoverCardBottom(s.stageHeight, g) - popoverMaxHeight(s.stageHeight, g) <= compactStatsBottom(0f))
            assertFalse("$name at $textScale", compactStatsClearOfMenu(safeTop = 0f, stageHeight = s.stageHeight, g = g))
        }
    }

    @Test
    fun fullStatsStayOverTheMenuOnlyWhereTheirHeaderEndsAboveTheTallestCard() {
        val none = com.limelight.shell.ui.StageInsets()
        for (textScale in scales) {
            // Every dock shape: the header (46 + 56 x the interface scale, 118.8 at 130 %) ends above the card's 120 margin
            for ((name, s) in dockShapes(textScale)) {
                val g = DockGeometry.forStage(s)
                assertTrue("$name at $textScale", fullStatsClearOfMenu(none, s.stageWidth, s.stageHeight, textScale, g))
            }
            // A compact stage's card and the narrow standard stages' (Retroid Pocket 5, Odin 2 Mini, Retroid Pocket 4 Pro) reach 48 px
            // from the top: the header would lie over the card's back button and title, so Full hides
            val narrow = listOf("rp5" to stage(1920f, 1080f, 400f, textScale), "odin 2 mini" to stage(1920f, 1080f, 440f, textScale),
                "rp4 pro" to stage(1334f, 750f, 330f, textScale))
            for ((name, s) in compactShapes(textScale) + narrow) {
                val g = DockGeometry.forStage(s)
                val header = statsMenuBox(compact = false, none, s.stageWidth, textScale)
                assertTrue("$name card top", popoverCardBottom(s.stageHeight, g) - popoverMaxHeight(s.stageHeight, g) < header.bottom)
                assertFalse("$name at $textScale", fullStatsClearOfMenu(none, s.stageWidth, s.stageHeight, textScale, g))
            }
        }
        // A cutout at the top moves the header down with it: on the 16:9 dock at 130 % 1.2 px is all it has
        assertTrue(fullStatsClearOfMenu(com.limelight.shell.ui.StageInsets(top = 1f), 1920f, 1080f, 1.3f, DockGeometry.Standard))
        assertFalse(fullStatsClearOfMenu(com.limelight.shell.ui.StageInsets(top = 2f), 1920f, 1080f, 1.3f, DockGeometry.Standard))
    }

    @Test
    fun theHeadTopFollowsTheDock() {
        // 16:9: tiles at 628, the head's bottom 46 above them, a one-line name (41.4), the gap and the two stacked hints
        assertEquals(628f - 46f - 163.4f, dockHeadTop(1080f, DockGeometry.Standard), .01f)
        // A taller stage keeps the dock at the bottom: the head moves down with it
        assertEquals(dockHeadTop(1080f, DockGeometry.Standard) + 360f, dockHeadTop(1440f, DockGeometry.Standard), .01f)
    }
}
