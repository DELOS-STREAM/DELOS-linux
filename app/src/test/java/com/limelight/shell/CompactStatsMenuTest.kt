package com.limelight.shell

import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.StageSizing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Compact statistics notch over the open stream menu (owner, 2026-12-05/06): it hangs from the top edge and stays in view only
 * where it touches no part of the menu on that stage, at every interface size; elsewhere it hides.
 */
class CompactStatsMenuTest {
    private fun stage(widthPx: Float, heightPx: Float, dpi: Float, size: Float): StageMetrics {
        val density = dpi / 160f
        val plan = StagePlanner.plan(widthPx / density, heightPx / density, StageSizing(size = size))
        return StageMetrics(plan.dpPerPx, plan.stageWidth, plan.stageHeight, plan.shape)
    }

    private val sizes = listOf(.8f, 1f, 1.2f)

    /** The Odin (16:9), 21:9, 20:9, 16:10, 3:2 and 4:3 panels: every shape that keeps the prototype's dock at the Automatic size. */
    private fun dockShapes(size: Float) = listOf(
        "odin" to stage(1920f, 1080f, 369f, size), "21:9" to stage(2520f, 1080f, 369f, size),
        "20:9" to stage(2400f, 1080f, 400f, size), "16:10" to stage(1920f, 1200f, 320f, size),
        "3:2" to stage(2160f, 1440f, 360f, size), "4:3" to stage(2048f, 1536f, 320f, size),
    )

    /** The compact panels of docs/HANDHELD_DEVICES.md. */
    private fun compactShapes(size: Float) = listOf(
        "thor bottom" to stage(1240f, 1080f, 420f, size), "dds bottom" to stage(960f, 720f, 300f, size),
        "cube" to stage(720f, 720f, 255f, size), "retroid mini" to stage(1280f, 960f, 430f, size),
        "micro" to stage(960f, 640f, 330f, size), "dds top" to stage(1200f, 720f, 300f, size),
    )

    /** The narrow standard stages (Retroid Pocket 5, Odin 2 Mini, Retroid Pocket 4 Pro): narrower than the 1920-wide dock. */
    private fun narrowShapes(size: Float) = listOf(
        "rp5" to stage(1920f, 1080f, 400f, size), "odin 2 mini" to stage(1920f, 1080f, 440f, size), "rp4 pro" to stage(1334f, 750f, 330f, size),
    )

    /** Every panel at [size]: a larger interface makes the stage smaller, so a dock shape can get the compact dock there. */
    private fun allShapes(size: Float) = dockShapes(size) + compactShapes(size) + narrowShapes(size)

    @Test
    fun atTheAutomaticSizeTheShapesAreWhatTheirNamesSay() {
        for ((name, s) in dockShapes(1f)) {
            assertTrue("$name shape ${s.shape}", s.shape != StageShape.COMPACT)
            assertFalse("$name dock", DockGeometry.forStage(s).compact)
        }
        for ((name, s) in compactShapes(1f)) assertEquals("$name shape", StageShape.COMPACT, s.shape)
        for ((name, s) in narrowShapes(1f)) assertTrue("$name dock", DockGeometry.forStage(s).compact)
    }

    @Test
    fun itStaysClearOfTheTallestCardAndTheHeadWhereverTheStageKeepsThePrototypesDock() {
        for (size in sizes) for ((name, s) in allShapes(size)) {
            val g = DockGeometry.forStage(s)
            if (g.compact) continue
            val notch = compactStatsBottom(0f)
            assertEquals(StreamMenuLayout.STATS_COMPACT_HEIGHT, notch, 0f)
            // The tallest card a page can have: its top edge is the popover's margin below the stage's top
            val cardTop = popoverCardBottom(s.stageHeight, g) - popoverMaxHeight(s.stageHeight, g)
            assertTrue("$name at $size card top $cardTop", notch < cardTop)
            assertTrue("$name at $size head top ${dockHeadTop(s.stageHeight, g)}", notch < dockHeadTop(s.stageHeight, g))
            assertTrue("$name at $size stays", compactStatsClearOfMenu(safeTop = 0f, stageHeight = s.stageHeight, g = g))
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
    fun whereTheStageHasTheCompactDockTheTallestCardReachesItSoItHides() {
        for (size in sizes) for ((name, s) in allShapes(size)) {
            val g = DockGeometry.forStage(s)
            if (!g.compact) continue
            assertTrue("$name card top", popoverCardBottom(s.stageHeight, g) - popoverMaxHeight(s.stageHeight, g) <= compactStatsBottom(0f))
            assertFalse("$name at $size", compactStatsClearOfMenu(safeTop = 0f, stageHeight = s.stageHeight, g = g))
        }
    }

    @Test
    fun fullStatsStayOverTheMenuOnlyWhereTheirHeaderEndsAboveTheTallestCard() {
        val none = com.limelight.shell.ui.StageInsets()
        for (size in sizes) for ((name, s) in allShapes(size)) {
            val g = DockGeometry.forStage(s)
            if (!g.compact) {
                // The prototype's dock: the header (46 + 56) ends above the card's 120 margin
                assertTrue("$name at $size", fullStatsClearOfMenu(none, s.stageWidth, s.stageHeight, g))
            } else {
                // A compact dock's card (a compact stage, a stage narrower than the dock) reaches 48 px from the top: the header would lie
                // over the card's back button and title, so Full hides
                val header = statsMenuBox(compact = false, none, s.stageWidth)
                assertTrue("$name card top", popoverCardBottom(s.stageHeight, g) - popoverMaxHeight(s.stageHeight, g) < header.bottom)
                assertFalse("$name at $size", fullStatsClearOfMenu(none, s.stageWidth, s.stageHeight, g))
            }
        }
        // A cutout at the top moves the header down with it: on the 16:9 dock 17 px is all it has (46 + 17 + 56 < 120)
        assertTrue(fullStatsClearOfMenu(com.limelight.shell.ui.StageInsets(top = 17f), 1920f, 1080f, DockGeometry.Standard))
        assertFalse(fullStatsClearOfMenu(com.limelight.shell.ui.StageInsets(top = 18f), 1920f, 1080f, DockGeometry.Standard))
    }

    @Test
    fun theHeadTopFollowsTheDock() {
        // 16:9: tiles at 628, the head's bottom 46 above them, a one-line name (41.4), the gap and the two stacked hints
        assertEquals(628f - 46f - 163.4f, dockHeadTop(1080f, DockGeometry.Standard), .01f)
        // A taller stage keeps the dock at the bottom: the head moves down with it
        assertEquals(dockHeadTop(1080f, DockGeometry.Standard) + 360f, dockHeadTop(1440f, DockGeometry.Standard), .01f)
    }
}
