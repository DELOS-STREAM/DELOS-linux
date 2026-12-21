package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/**
 * The first-use hint is anchored to what it points at and only stays inside the content area and off its anchor (HintLayout.fit; owner,
 * 2026-12-18: it moves off nothing else, Game info's stands centred over its cue; on an iPad it ran off the bottom). Game info's and
 * Home's screens as boxes on each shape, the hint's text wrapping as Figtree does (≈ .48 em a character).
 */
class HintPlacementTest {
    /** The showcase's narrow stage (preview shape 1240x1080@420): no room for Home's tip beside the cover. */
    private val NARROW = TestPanel("1240 × 1080", 1240f, 1080f, 420f)

    private val shapes = listOf(
        TestPanels.ODIN, TestPanel("phone", 2400f, 1080f, 420f), TestPanels.THOR, TestPanels.RETROID_MINI, TestPanel("4 in 4:3", 960f, 720f, 300f),
        TestPanel("16:10 tablet", 2560f, 1600f, 274f), TestPanels.SIXTEEN_TEN, NARROW,
    )

    /** The Game info hint's text (about 90 characters at 25 px) on lines as wide as the pill leaves, its Tip line and Close chip. */
    private fun measure(max: Float): Pair<Float, Float> {
        val frame = 30f + 44f + 56f + 20f + 30f + 20f
        val text = 90 * 25f * .48f
        val lines = ceil(text / (max - frame)).coerceAtLeast(1f)
        return minOf(max, frame + text) to 18f + 18f + 16f * 1.2f + 4f + lines * 25f * GlyphText.LINE_EM + HintSize.CLOSE_GAP + 34f
    }

    private class Screen(val area: HintBox, val anchor: HintBox)

    private fun area(width: Float, height: Float): HintBox {
        val a = contentArea(height, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        return HintBox(HintSize.SIDE, a.top, width - HintSize.SIDE, height - a.bottom)
    }

    /** Game info: the cue centred at the first page's bottom. */
    private fun overview(width: Float, height: Float): Screen {
        val area = area(width, height)
        return Screen(area, HintBox(width / 2f - 200f, area.bottom - 50f, width / 2f + 200f, area.bottom - 20f))
    }

    /** Home: the focused cover over the hint bar. */
    private fun home(width: Float, height: Float): Screen {
        val area = area(width, height)
        return Screen(area, HintBox(area.left, area.bottom - .34f * height, area.left + .3f * width, area.bottom))
    }

    /** Home on a standard stage, the wide first cover focused (the showcase's Elden Ring): the row's start, its prototype size. */
    private fun wideHome(width: Float, height: Float): Screen {
        val area = area(width, height)
        val start = com.limelight.shell.screens.StandardCovers.start
        return Screen(area, HintBox(start, area.bottom - com.limelight.shell.screens.HomeCompact.COVER_HEIGHT, start + com.limelight.shell.screens.HomeCompact.WIDE, area.bottom))
    }

    private fun place(place: HintPlace, screen: Screen, width: Float, height: Float): HintLayout.Fit {
        val beside = if (place is HintPlace.AboveEnd) HintLayout.besideWidth(screen.anchor, width, 0f) else null
        val max = beside ?: HintLayout.width(place, width, 0f, 0f)
        val probe = measure(if (beside != null) max - HintSize.CARET / 2f else max)
        val caret = HintSize.CARET / 2f
        val preferred = HintLayout.place(place, width, screen.area.top, screen.area.bottom, 0f, 0f,
            probe.first + (if (beside != null) caret else 0f), probe.second + (if (beside == null) caret else 0f), screen.anchor)
        val side = if (beside != null) HintCaret.Side.START else HintCaret.Side.DOWN
        return HintLayout.fit(preferred, side, screen.area, screen.anchor, max, ::measure)
    }

    private fun inside(box: HintBox, area: HintBox) =
        box.left >= area.left - .5f && box.right <= area.right + .5f && box.top >= area.top - .5f && box.bottom <= area.bottom + .5f

    /**
     * [fit] lands onto [anchor] (HintLayout.landsOn), or stands above it pushed down by the area's top: at least a third on it, its
     * caret's tip still inside it.
     */
    private fun lands(fit: HintLayout.Fit, anchor: HintBox, area: HintBox) = HintLayout.landsOn(fit.box, anchor) ||
        fit.caret == HintCaret.Side.DOWN && fit.box.top <= area.top + .5f && fit.box.bottom >= anchor.top + fit.box.height * HintSize.ONTO_SHARE - .5f &&
        fit.box.bottom <= anchor.bottom + .5f

    @Test
    fun gameInfosHintStaysInsideTheAreaOffItsCue() {
        for (panel in shapes) for (size in TestPanels.SIZES) {
            val plan = panel.plan(size)
            val screen = overview(plan.stageWidth, plan.stageHeight)
            val fit = place(HintPlace.Above, screen, plan.stageWidth, plan.stageHeight)
            val where = "$panel at $size (${plan.stageWidth} × ${plan.stageHeight}): ${fit.box}"
            assertTrue(where, inside(fit.box, screen.area))
            assertFalse("$where over the cue", fit.box.overlaps(screen.anchor))
            if (fit.caret == HintCaret.Side.DOWN) assertTrue("$where: the caret points at the cue", fit.caretX in screen.anchor.left..screen.anchor.right)
        }
    }

    @Test
    fun onTheOdinGameInfosHintStandsCentredOverItsCuePointingDown() {
        // Owner, 2026-12-18: on the Odin the tip moved to the bottom right, off the stat row; it stands centred over the cue it points at
        val plan = TestPanels.ODIN.plan()
        val screen = overview(plan.stageWidth, plan.stageHeight)
        val fit = place(HintPlace.Above, screen, plan.stageWidth, plan.stageHeight)
        assertEquals(HintCaret.Side.DOWN, fit.caret)
        assertEquals((screen.anchor.left + screen.anchor.right) / 2f, (fit.box.left + fit.box.right) / 2f, .5f)
        assertEquals((screen.anchor.left + screen.anchor.right) / 2f, fit.caretX, .5f)
        assertEquals(screen.anchor.top - HintSize.ANCHOR_GAP, fit.box.bottom, .5f)
    }

    @Test
    fun homesHintStaysInsideTheAreaOffItsCover() {
        for (panel in shapes) for (size in TestPanels.SIZES) {
            val plan = panel.plan(size)
            val screen = home(plan.stageWidth, plan.stageHeight)
            val fit = place(HintPlace.AboveEnd, screen, plan.stageWidth, plan.stageHeight)
            val where = "$panel at $size (${plan.stageWidth} × ${plan.stageHeight}): ${fit.box}"
            assertTrue(where, inside(fit.box, screen.area))
            // Beside or above it, it lands onto the cover by a third (owner, 2026-12-19), never further
            assertTrue("$where over the cover", lands(fit, screen.anchor, screen.area))
            assertTrue("$where off the cover", fit.box.overlaps(screen.anchor))
        }
    }

    @Test
    fun onANarrowStageHomesHintLandsOntoTheCoverFromAbove() {
        // Owner, 2026-12-19: at 1240 × 1080 the tip floated above the cover, off it; with no room beside it, it stands above the cover
        // with a third of its height on it, its pointer down into the cover, where the ripple starts
        val plan = NARROW.plan()
        val screen = wideHome(plan.stageWidth, plan.stageHeight)
        val fit = place(HintPlace.AboveEnd, screen, plan.stageWidth, plan.stageHeight)
        assertEquals(HintCaret.Side.DOWN, fit.caret)
        // At least a third of it on the cover; more only where the area's top pushes it down (the taller glyph lines)
        assertTrue(fit.box.toString(), fit.box.bottom >= screen.anchor.top + fit.box.height * HintSize.ONTO_SHARE - .5f)
        assertTrue(fit.box.toString(), lands(fit, screen.anchor, screen.area))
        assertTrue(fit.box.toString(), inside(fit.box, screen.area))
        assertTrue(fit.caretX in screen.anchor.left..screen.anchor.right)
    }

    @Test
    fun onTheOdinHomesHintLandsOntoTheWideCoverBesideIt() {
        // The same wide cover on the Odin's 16:9 stage leaves room beside it: a third of the bubble's width on the cover's end
        val plan = TestPanels.ODIN.plan()
        val screen = wideHome(plan.stageWidth, plan.stageHeight)
        val fit = place(HintPlace.AboveEnd, screen, plan.stageWidth, plan.stageHeight)
        assertEquals(HintCaret.Side.START, fit.caret)
        assertEquals(screen.anchor.right - fit.box.width * HintSize.ONTO_SHARE, fit.box.left, .5f)
        assertTrue(fit.box.toString(), inside(fit.box, screen.area))
    }

    @Test
    fun onTheOdinHomesHintLandsOntoTheCoversEdge() {
        // Owner, 2026-12-19: the bubble taps onto the focused cover, a third of it on the cover, its pointer's tip inside, where the ripple starts
        val plan = TestPanels.ODIN.plan()
        val screen = home(plan.stageWidth, plan.stageHeight)
        val fit = place(HintPlace.AboveEnd, screen, plan.stageWidth, plan.stageHeight)
        assertEquals(HintCaret.Side.START, fit.caret)
        assertEquals(screen.anchor.right - fit.box.width * HintSize.ONTO_SHARE, fit.box.left, .5f)
        assertTrue(fit.box.right <= HintSize.SIDE + plan.stageWidth - 2 * HintSize.SIDE + .5f)
        assertTrue(fit.box.top >= screen.anchor.top && fit.box.bottom <= screen.anchor.bottom)
    }

    @Test
    fun aHintWithRoomStandsWhereItAlwaysStood() {
        val area = HintBox(72f, 150f, 1848f, 940f)
        val anchor = HintBox(760f, 880f, 1160f, 910f)
        // It covers what lies between it and its anchor (here a row of buttons): it moves off nothing but its anchor
        val preferred = HintBox(500f, 650f, 1420f, 854f)
        val fit = HintLayout.fit(preferred, HintCaret.Side.DOWN, area, anchor, 1776f, ::measure)
        assertEquals(preferred, fit.box)
        assertEquals(HintCaret.Side.DOWN, fit.caret)
    }

    @Test
    fun aHintThatWouldLeaveTheAreaStaysInsideIt() {
        // The anchor near the area's top: no room over it, the hint stands beside it, its caret at it (an iPad's About heading)
        val area = HintBox(72f, 150f, 1848f, 940f)
        val anchor = HintBox(700f, 200f, 860f, 244f)
        val preferred = HintLayout.place(HintPlace.Above, 1920f, area.top, area.bottom, 0f, 0f, 900f, 200f, anchor)
        val fit = HintLayout.fit(preferred, HintCaret.Side.DOWN, area, anchor, 1776f, ::measure)
        assertTrue(fit.box.toString(), inside(fit.box, area))
        assertEquals(anchor.right - fit.box.width * HintSize.ONTO_SHARE, fit.box.left, .5f)
        assertEquals(HintCaret.Side.START, fit.caret)
    }

    @Test
    fun whereItHasToMoveItStaysInsideTheAreaAndPointsAtItsAnchor() {
        // Anchors all over small and large areas: above it (a down caret within its span), beside it (onto its edge), else without a caret;
        // never outside the area (unless even the narrowest hint cannot fit) and never over its anchor beyond HintSize.ONTO_SHARE
        for (area in listOf(HintBox(72f, 150f, 1848f, 940f), HintBox(72f, 120f, 888f, 600f), HintBox(40f, 60f, 620f, 380f))) {
            for (fx in listOf(0f, .2f, .5f, .8f, 1f)) for (fy in listOf(0f, .3f, .7f, 1f)) for (aw in listOf(60f, 300f)) {
                val left = area.left + (area.width - aw) * fx
                val top = area.top + (area.height - 40f) * fy
                val anchor = HintBox(left, top, left + aw, top + 40f)
                val width = area.width
                val (w, h) = measure(width)
                val preferred = HintLayout.place(HintPlace.Above, area.right + HintSize.SIDE, area.top, area.bottom, 0f, 0f, w, h + HintSize.CARET / 2f, anchor)
                val fit = HintLayout.fit(preferred, HintCaret.Side.DOWN, area, anchor, width, ::measure)
                val where = "$area $anchor: ${fit.box} ${fit.caret}"
                if (fit.box != preferred) assertTrue(where, inside(fit.box, area))
                assertTrue(where, fit.box == preferred || lands(fit, anchor, area))
                if (fit.caret == HintCaret.Side.DOWN && fit.box != preferred) {
                    assertTrue(where, fit.caretX in anchor.left..anchor.right)
                    // A fallback with a pointer lands onto its anchor by the share, the pointer's tip inside it
                    assertTrue(where, fit.box.bottom >= anchor.top + fit.box.height * HintSize.ONTO_SHARE - .5f)
                }
            }
        }
        // No anchor at all: where it stood, else anywhere in the area
        val area = HintBox(72f, 150f, 1848f, 940f)
        val off = HintBox(1500f, 900f, 2400f, 1100f)
        val fit = HintLayout.fit(off, null, area, null, 900f, ::measure)
        assertTrue(fit.box.toString(), inside(fit.box, area))
        assertEquals(null, fit.caret)
    }

    @Test
    fun anAnchorOutOfSightLeavesTheHintAtTheAreasBottom() {
        val box = HintLayout.place(HintPlace.Above, 1920f, 150f, 940f, 0f, 0f, 900f, 200f, null)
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
