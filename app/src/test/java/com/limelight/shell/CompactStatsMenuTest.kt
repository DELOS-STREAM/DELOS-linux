package com.limelight.shell

import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Compact statistics pill over the open stream menu (owner, 2026-12-05): it stays in view only where it touches no part of the menu
 * on that stage, at every interface scale; elsewhere it hides.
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
    fun atTheTopItStaysClearOfTheTallestCardAndTheHeadOnEveryDockShape() {
        for (textScale in scales) for ((name, s) in dockShapes(textScale)) {
            assertTrue("$name shape ${s.shape}", s.shape != StageShape.COMPACT)
            val g = DockGeometry.forStage(s)
            val pill = compactStatsBottom(0f)
            assertEquals(110f, pill, 0f)
            // The tallest card a page can have: its top edge is the popover's margin below the stage's top
            val cardTop = popoverCardBottom(s.stageHeight, g) - popoverMaxHeight(s.stageHeight, g)
            assertTrue("$name at $textScale card top $cardTop", pill < cardTop)
            assertTrue("$name at $textScale head top ${dockHeadTop(s.stageHeight, g)}", pill < dockHeadTop(s.stageHeight, g))
            assertTrue("$name at $textScale stays", compactStatsClearOfMenu(top = true, safeTop = 0f, stageHeight = s.stageHeight, g = g))
        }
    }

    @Test
    fun atTheBottomEdgeItHidesWhereTheDockIs() {
        for (textScale in scales) for ((name, s) in dockShapes(textScale) + compactShapes(textScale)) {
            assertFalse("$name at $textScale", compactStatsClearOfMenu(top = false, safeTop = 0f, stageHeight = s.stageHeight, g = DockGeometry.forStage(s)))
        }
    }

    @Test
    fun onACompactStageTheTallestCardReachesItSoItHides() {
        for (textScale in scales) for ((name, s) in compactShapes(textScale)) {
            assertEquals("$name shape", StageShape.COMPACT, s.shape)
            val g = DockGeometry.forStage(s)
            assertTrue("$name card top", popoverCardBottom(s.stageHeight, g) - popoverMaxHeight(s.stageHeight, g) <= compactStatsBottom(0f))
            assertFalse("$name at $textScale", compactStatsClearOfMenu(top = true, safeTop = 0f, stageHeight = s.stageHeight, g = g))
        }
    }

    @Test
    fun aDeepCutoutAtTheTopPushesItIntoTheCardSoItHides() {
        val g = DockGeometry.Standard
        // The pill moves down with the safe inset; the card's margin is from the stage's top
        assertTrue(compactStatsClearOfMenu(top = true, safeTop = 9f, stageHeight = 1080f, g = g))
        assertFalse(compactStatsClearOfMenu(top = true, safeTop = 10f, stageHeight = 1080f, g = g))
        assertFalse(compactStatsClearOfMenu(top = true, safeTop = 40f, stageHeight = 1080f, g = g))
    }

    @Test
    fun theHeadTopFollowsTheDock() {
        // 16:9: tiles at 628, the head's bottom 46 above them, a one-line name (41.4), the gap and the two stacked hints
        assertEquals(628f - 46f - 163.4f, dockHeadTop(1080f, DockGeometry.Standard), .01f)
        // A taller stage keeps the dock at the bottom: the head moves down with it
        assertEquals(dockHeadTop(1080f, DockGeometry.Standard) + 360f, dockHeadTop(1440f, DockGeometry.Standard), .01f)
    }
}
