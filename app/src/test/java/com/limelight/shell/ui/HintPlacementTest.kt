package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/**
 * The first-use hint never covers the control it talks about (its anchor), the focused control or the screen's title, and stays in the
 * content area (HintLayout.fit; 2026-12-18: on a phone, Thor, the Retroid Mini and a 4 in 4:3 screen Game info's hint covered Play and
 * App settings and Home's the game's title; on a 16:10 tablet it covered the title; on an iPad it ran off the bottom). Game info's and
 * Home's screens as boxes on each shape, the hint's text wrapping as Figtree does (≈ .48 em a character).
 */
class HintPlacementTest {
    private val shapes = listOf(
        TestPanels.ODIN, TestPanel("phone", 2400f, 1080f, 420f), TestPanels.THOR, TestPanels.RETROID_MINI, TestPanel("4 in 4:3", 960f, 720f, 300f),
        TestPanel("16:10 tablet", 2560f, 1600f, 274f), TestPanels.SIXTEEN_TEN,
    )

    /** The Game info hint's text (about 90 characters at 25 px) on lines as wide as the pill leaves, its Tip line and Close chip. */
    private fun measure(max: Float): Pair<Float, Float> {
        val frame = 30f + 44f + 56f + 20f + 30f + 20f
        val text = 90 * 25f * .48f
        val lines = ceil(text / (max - frame)).coerceAtLeast(1f)
        return minOf(max, frame + text) to 18f + 18f + 16f * 1.2f + 4f + lines * 25f * 1.35f + 10f + 34f
    }

    private class Screen(val area: HintBox, val anchor: HintBox, val keep: List<HintBox>)

    private fun area(width: Float, height: Float): HintBox {
        val a = contentArea(height, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        return HintBox(HintSize.SIDE, a.top, width - HintSize.SIDE, height - a.bottom)
    }

    /** Game info: the cover at the start, the title and the buttons beside it, the cue centred at the first page's bottom. */
    private fun overview(width: Float, height: Float): Screen {
        val area = area(width, height)
        val column = area.left + .13f * width + 40f
        val cue = HintBox(width / 2f - 200f, area.bottom - 50f, width / 2f + 200f, area.bottom - 20f)
        val buttons = HintBox(column, cue.top - 180f, column + 520f, cue.top - 100f)
        val title = HintBox(column, area.top + 40f, column + 500f, area.top + 120f)
        return Screen(area, cue, listOf(buttons, title))
    }

    /** Home: the title at the content area's top, the focused cover over the hint bar. */
    private fun home(width: Float, height: Float): Screen {
        val area = area(width, height)
        val cover = HintBox(area.left, area.bottom - .34f * height, area.left + .3f * width, area.bottom)
        val title = HintBox(area.left, area.top + 50f, area.left + 520f, area.top + 140f)
        return Screen(area, cover, listOf(title))
    }

    private fun place(place: HintPlace, screen: Screen, width: Float, height: Float): HintLayout.Fit {
        val beside = if (place is HintPlace.AboveEnd) HintLayout.besideWidth(screen.anchor, width, 0f) else null
        val max = beside ?: HintLayout.width(place, width, 0f, 0f)
        val probe = measure(if (beside != null) max - HintSize.CARET / 2f else max)
        val caret = HintSize.CARET / 2f
        val preferred = HintLayout.place(place, width, screen.area.top, screen.area.bottom, 0f, 0f,
            probe.first + (if (beside != null) caret else 0f), probe.second + (if (beside == null) caret else 0f), screen.anchor)
        val side = if (beside != null) HintCaret.Side.START else HintCaret.Side.DOWN
        return HintLayout.fit(preferred, side, screen.area, screen.anchor, screen.keep, max, ::measure)
    }

    private fun inside(box: HintBox, area: HintBox) =
        box.left >= area.left - .5f && box.right <= area.right + .5f && box.top >= area.top - .5f && box.bottom <= area.bottom + .5f

    @Test
    fun gameInfosHintCoversNeitherTheCueNorTheButtons() {
        for (panel in shapes) for (size in TestPanels.SIZES) {
            val plan = panel.plan(size)
            val screen = overview(plan.stageWidth, plan.stageHeight)
            val fit = place(HintPlace.Above(), screen, plan.stageWidth, plan.stageHeight)
            val where = "$panel at $size (${plan.stageWidth} × ${plan.stageHeight}): ${fit.box}"
            assertTrue(where, inside(fit.box, screen.area))
            assertFalse("$where over the cue", fit.box.overlaps(screen.anchor))
            assertFalse("$where over Play and App settings", fit.box.overlaps(screen.keep[0]))
            if (fit.caret == HintCaret.Side.DOWN) assertTrue("$where: the caret points at the cue", fit.caretX in screen.anchor.left..screen.anchor.right)
        }
    }

    @Test
    fun homesHintCoversNeitherTheCoverNorTheTitle() {
        for (panel in shapes) for (size in TestPanels.SIZES) {
            val plan = panel.plan(size)
            val screen = home(plan.stageWidth, plan.stageHeight)
            val fit = place(HintPlace.AboveEnd(), screen, plan.stageWidth, plan.stageHeight)
            val where = "$panel at $size (${plan.stageWidth} × ${plan.stageHeight}): ${fit.box}"
            assertTrue(where, inside(fit.box, screen.area))
            assertFalse("$where over the cover", fit.box.overlaps(screen.anchor))
            assertFalse("$where over the title", fit.box.overlaps(screen.keep[0]))
        }
    }

    @Test
    fun aTabletBandsHintCoversNeitherTheAboutHeadingNorTheStatRow() {
        // Tablet layout B (16:10 2055 × 1285, the 11 in iPad): the cue is below the screen, the hint points at the band's About heading,
        // which sits about 80 px under the stat row (2026-12-18: the hint beside the heading covered the stat row)
        for (panel in listOf(TestPanel("16:10 tablet", 2560f, 1600f, 274f), TestPanel("4:3 tablet", 2732f, 2048f, 264f))) {
            val plan = panel.plan()
            val area = area(plan.stageWidth, plan.stageHeight)
            val column = area.left + 400f
            val buttons = HintBox(column, area.top + 330f, column + 520f, area.top + 410f)
            val stats = HintBox(column, buttons.bottom + 36f, column + 560f, buttons.bottom + 96f)
            val title = HintBox(column, area.top + 40f, column + 500f, area.top + 120f)
            val about = HintBox(area.left + 60f, stats.bottom + 80f, area.left + 220f, stats.bottom + 124f)
            val fit = place(HintPlace.Above(), Screen(area, about, listOf(buttons, title, stats)), plan.stageWidth, plan.stageHeight)
            val where = "$panel (${plan.stageWidth} × ${plan.stageHeight}): ${fit.box}"
            assertTrue(where, inside(fit.box, area))
            assertFalse("$where over the About heading", fit.box.overlaps(about))
            assertFalse("$where over the stat row", fit.box.overlaps(stats))
            assertFalse("$where over Play and App settings", fit.box.overlaps(buttons))
        }
    }

    @Test
    fun aHintWithRoomStandsWhereItAlwaysStood() {
        val area = HintBox(72f, 150f, 1848f, 940f)
        val anchor = HintBox(760f, 880f, 1160f, 910f)
        val preferred = HintBox(500f, 650f, 1420f, 854f)
        val fit = HintLayout.fit(preferred, HintCaret.Side.DOWN, area, anchor, listOf(HintBox(560f, 500f, 1100f, 600f)), 1776f, ::measure)
        assertEquals(preferred, fit.box)
        assertEquals(HintCaret.Side.DOWN, fit.caret)
    }

    @Test
    fun anAnchorOutOfSightLeavesTheHintAtTheAreasBottom() {
        val box = HintLayout.place(HintPlace.Above(), 1920f, 150f, 940f, 0f, 0f, 900f, 200f, null)
        assertEquals(HintBox(510f, 740f, 1410f, 940f), box)
    }

    @Test
    fun aCoverTitleClearsTheGameInfoChip() {
        // One line ending under the chip (starting at 300 px, its top 70 px over the cover's lower edge) rises by 12 px of air over it
        assertEquals(70f + 12f - 26f, CoverChipClear.lift(listOf(480f to 26f), chipLeft = 300f, chipTop = 70f, gap = 12f), .001f)
        // A title that ends before the chip, or a line already above it, stays
        assertEquals(0f, CoverChipClear.lift(listOf(280f to 26f), chipLeft = 300f, chipTop = 70f, gap = 12f), .001f)
        assertEquals(0f, CoverChipClear.lift(listOf(600f to 90f), chipLeft = 300f, chipTop = 70f, gap = 12f), .001f)
        // Of two lines, the lower one that reaches the chip decides
        assertEquals(70f + 12f - 26f, CoverChipClear.lift(listOf(500f to 70f, 420f to 26f), chipLeft = 300f, chipTop = 70f, gap = 12f), .001f)
    }

    @Test
    fun theChipIsMeasuredInTheGrownCoversOwnSpace() {
        // A cover 1000 × 400 grown by 1.1 about its right edge's middle: the chip (200 × 40, 22 px over the lower edge) is nearer its
        // start and lower in the cover's own space than on screen
        val (left, top) = CoverChipClear.chipInCover(CoverChip(22f, 1.1f, 1f, .5f), 1000f, 400f, 200f, 40f, 22f)
        assertEquals(1000f + (400f - 1000f) / 1.1f, left, .01f)
        assertEquals(400f - (200f + (400f - 22f - 40f - 200f) / 1.1f), top, .01f)
    }
}
