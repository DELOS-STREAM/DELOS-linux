package com.limelight.shell.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A row of circle items (`CircleRowLayout`): one row, the items keep their size, the gap is 64 while they fit and the tight one when not, the focus has its room. */
class CircleRowFitTest {
    private val c = CircleRowLayout

    /** The compact stages' heights give the circles' scale (`StageMetrics.compactScale`): the big circle is 220 times it. */
    private val stageHeights = listOf(957f, 893f, 831f, 1051f, 722f)

    private fun scale(stageHeight: Float) = (stageHeight / 1080f).coerceIn(Compact.MIN_SCALE, 1f)

    private fun side(stageHeight: Float) = c.BIG_CIRCLE * scale(stageHeight)

    @Test
    fun aFocusedCircleKeepsItsRingOffItsNeighbourOnEveryCompactStage() {
        // The prototype's big circle: 220 at 1.16 grows 17.6 to each side, the gliding ring 10 px beyond its scaled bounds
        assertEquals(17.6f + 10f, c.LOOK.reach(220f), .001f)
        assertEquals(c.BIG_CIRCLE, c.GAP.size, 0f)
        assertEquals(63.2f, c.GAP.minGap, .001f)
        assertTrue(c.GAP.gap >= c.GAP.minGap)
        for (height in stageHeights + 1080f) {
            val tight = c.tightGap(scale(height))
            // The growth and the ring of both neighbours and 8 px of clear space fit the tight gap; it is never wider than the wide one
            assertTrue("stage height $height tight $tight", tight >= c.LOOK.minGap(side(height)) - .001f)
            assertTrue("stage height $height tight $tight", tight >= c.GAP_TIGHT && tight <= c.GAP.gap)
        }
        assertEquals(50f, c.tightGap(Compact.MIN_SCALE), 0f)
        assertEquals(64f, c.tightGap(1f), 0f)
        // The label keeps the circle's reach and 16 px under it
        assertEquals(27.6f + 16f, c.labelGap(220f), .001f)
    }

    @Test
    fun theGlowHasItsRoomInsideTheScrollArea() {
        // The bloom ends 54 px outside the circle's edge, in the layer scaled to 1.16
        fun glowReach(side: Float) = (side / 2f + c.GLOW_SPREAD + c.GLOW_BLUR) * c.FOCUS_SCALE - side / 2f
        assertEquals(80.24f, glowReach(220f), .01f)
        for (height in stageHeights + 1080f) assertTrue("stage height $height", glowReach(side(height)) <= c.GLOW_ROOM)
        // and the focused circle stays out of the fade of a cut edge
        for (height in stageHeights + 1080f) assertTrue(c.FOCUS_MARGIN - glowReach(side(height)) >= c.EDGE)
    }

    @Test
    fun anItemIsAsWideAsItsCircleOrItsTexts() {
        assertEquals(195f, c.itemWidth(195f, 150f, 120f), 0f)
        assertEquals(215f, c.itemWidth(195f, 215f, 120f), 0f)
        // A long name stops at 260, a long status line at 240
        assertEquals(260f, c.itemWidth(195f, 900f, 120f), 0f)
        assertEquals(240f, c.itemWidth(195f, 100f, 400f), 0f)
        // Never narrower than the circle: the circle's box stays square
        assertEquals(220f, c.itemWidth(220f, 10f, 0f), 0f)
    }

    @Test
    fun theWideGapWhileItFitsTheSmallerOneWhenNot() {
        assertEquals(56, c.gap(sum = 800, count = 4, room = 1000, wide = 56, tight = 40))
        assertEquals(56, c.gap(sum = 832, count = 4, room = 1000, wide = 56, tight = 40))
        assertEquals(40, c.gap(sum = 833, count = 4, room = 1000, wide = 56, tight = 40))
        assertEquals(40, c.gap(sum = 2000, count = 9, room = 1000, wide = 56, tight = 40))
    }

    @Test
    fun centredWhileTheItemsFitFromTheStartWhenTheyScroll() {
        val out = IntArray(3)
        // Three items of 200 in 1000: 56 apart, centred
        c.arrange(intArrayOf(200, 200, 200), 1000, 56, 40, out)
        assertArrayEquals(intArrayOf(144, 400, 656), out)
        // 300 each: 56 does not fit (1012), 40 does (980): centred with 40
        c.arrange(intArrayOf(300, 300, 300), 1000, 56, 40, out)
        assertArrayEquals(intArrayOf(10, 350, 690), out)
        // The row is as wide as its items with 40 between them (it scrolls): from the start
        c.arrange(intArrayOf(400, 400, 400), 1280, 56, 40, out)
        assertArrayEquals(intArrayOf(0, 440, 880), out)
    }

    @Test
    fun nineComputersOnEveryCompactStageStayOneRowOfWholeCircles() {
        // Nine PCs and "Pair a new PC": 220-wide labels on circles of the stage's scale, in the stage width less the 48 px margins
        for ((width, height) in listOf(1099f to 957f, 1488f to 893f, 1191f to 893f, 1108f to 831f, 1051f to 1051f, 1082f to 722f)) {
            val side = side(height)
            val item = c.itemWidth(side, 220f, 180f).toInt()
            val sizes = IntArray(10) { item }
            val room = (width - 96f).toInt()
            val out = IntArray(10)
            val wide = c.GAP.gap.toInt()
            val tight = c.tightGap(scale(height)).toInt()
            val gap = c.gap(sizes.sum(), 10, room, wide, tight)
            assertEquals("$width x $height scrolls with the tight gap", tight, gap)
            val total = sizes.sum() + gap * 9
            c.arrange(sizes, total, wide, tight, out)
            for (i in 1 until 10) assertEquals(item + tight, out[i] - out[i - 1])
            assertTrue("no item is narrower than its circle", item >= side.toInt())
        }
    }

    @Test
    fun aRowThatScrollsShowsAPeekOfTheCutItemAtBothEnds() {
        // The compact viewports (stage widths) and item widths (the circle or its label, 176..260) of start, devices and pair-pc, 3 to 12 items
        for ((viewport, height) in listOf(1099f to 957f, 1488f to 893f, 1191f to 893f, 1108f to 831f, 1051f to 1051f, 1082f to 722f)) for (n in 3..12) for (w in listOf(176f * .9f, 200f, 220f, 260f)) {
            val sizes = FloatArray(n) { w }
            val limit = viewport - c.SIDE
            val tight = c.tightGap(scale(height))
            if (sizes.sum() + tight * (n - 1) <= viewport - 2 * c.SIDE) continue
            val g = c.peekGap(sizes, limit, tight)
            val name = "$viewport x $n items of $w: gap $g"
            assertTrue(name, g >= tight && g <= c.MAX_GAP)
            val head = c.cutPeek(sizes, g, limit)
            val tail = c.cutPeek(sizes.reversedArray(), g, limit)
            // At least 60 px of the cut item show at each end, and it really is cut (by 40 px or more)
            assertTrue("$name head $head", head >= c.PEEK - .5f && head <= w - c.CUT)
            assertTrue("$name tail $tail", tail >= c.PEEK - .5f && tail <= w - c.CUT)
        }
    }

    @Test
    fun aRowThatFitsInsideItsMarginsStaysCentred() {
        val out = IntArray(3)
        val extra = c.arrange(intArrayOf(200, 200, 200), 1000, 56, 44, out, viewport = 1096, pad = 48, peek = 60, maxGap = 120)
        assertEquals(0, extra)
        assertArrayEquals(intArrayOf(144, 400, 656), out)
        // Not inside the margins (3 x 300 and two gaps are 988, the room 1000 - 96): it scrolls from the start, wider than with the tight gap
        val wide = IntArray(3)
        val more = c.arrange(intArrayOf(300, 300, 300), 988, 56, 44, wide, viewport = 1096, pad = 48, peek = 60, maxGap = 120)
        assertEquals(0, wide[0])
        assertEquals((wide[1] - 300 - 44) * 2, more)
    }

    @Test
    fun theAvatarRowLinesUpWithTheStatusBarAndGlidesTheFocusToTheLogo() {
        // Owner on the Odin (16:9, text at 120 %, 2026-12-15): the first, focused avatar's ring stood 50 px from the screen's edge, left of
        // the DELOS logo, and the 9th avatar was cut at the right edge. Now, as the start screen's row: each focus step glides the focused
        // avatar to where its ring's outer edge meets the logo's left edge (the bar's 72 px and the cutout), and the row stops where the
        // last ring meets the clock's right edge; a row that fits between those ends stands centred. Every shape at every interface size
        assertEquals(72f * BarZoom.DEFAULT + 30f, StatusBarLayout.edge(30f), .001f)
        for (panel in listOf(TestPanels.ODIN, TestPanels.THOR, TestPanels.SQUARE)) {
            for (size in TestPanels.SIZES) {
                val plan = panel.plan(size)
                val width = plan.stageWidth
                val height = plan.stageHeight
                val compact = plan.shape == StageShape.COMPACT
                val case = "$panel at $size ($width x $height)"
                val side = 144f * if (compact) scale(height) else 1f
                val cell = c.cellWidth(184f, side, compact)
                val gap = if (compact) 24f else 32f
                val inset = (cell - side) / 2f
                val reach = c.LOOK.reach(side)
                val logo = StatusBarLayout.edge(0f)
                val clock = width - logo
                val start = c.logoStart(0f, side, inset)
                val end = c.clockEnd(0f, reach - inset)
                val content = 16 * cell + 15 * gap
                assertTrue("$case: sixteen avatars scroll", content + 2f * start > width)
                val max = start + content + end - width
                for (i in 0 until 16) {
                    val x = start + i * (cell + gap)
                    val scroll = (x - start).coerceIn(0f, max)
                    val ring = x - scroll + inset - reach
                    if (scroll < max) assertEquals("$case avatar $i: the focused ring at the logo", logo, ring, .01f)
                    else assertTrue("$case avatar $i: ring $ring left of the logo", ring >= logo - .01f)
                    assertTrue("$case avatar $i: ring past the clock", ring + side + 2f * reach <= clock + .01f)
                }
                // At the end the last ring meets the clock
                assertEquals(case, clock, start + content - max - inset + reach, .01f)
                // The start fade ends before the focused ring
                assertTrue(case, c.logoStartFade(0f) <= logo)
            }
        }
    }

    @Test
    fun aFocusedCirclesOwnLabelGetsTheFocusAirByItsSlide() {
        // At rest a label stands the circle's reach and 16 px under (or beside) it; the focused circle's label slides away by what makes it
        // the focus air (L11: 24 stage px from the grown ring), from the smallest avatar to the big circle
        assertEquals(8f, c.LABEL_SLIDE, 0f)
        for (side in listOf(144f * Compact.MIN_SCALE, 127.6f, 144f, 176f, 220f)) {
            assertEquals("rest $side", 16f, c.labelGap(side) - c.LOOK.reach(side), .001f)
            assertEquals("focused $side", FocusSpacing.AIR, c.labelGap(side) + c.LABEL_SLIDE - c.LOOK.reach(side), .001f)
        }
        // A compact cell is at most 176 wide (its label may run over), never narrower than its circle
        assertEquals(176f, c.cellWidth(184f, 127.6f, compact = true), 0f)
        assertEquals(184f, c.cellWidth(184f, 144f, compact = false), 0f)
        assertEquals(200f, c.cellWidth(184f, 200f, compact = true), 0f)
    }
}
