package com.limelight.shell.screens

import com.limelight.shell.ui.BreathingPair
import com.limelight.shell.ui.BreathingTest
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.RoomShare
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.ceil

/**
 * The game overview's header on compact stages (audit P1 #9, prototype `build/audit-protos/overview` variant C with C2), for the
 * prototype's fixture (Cyberpunk 2077): Play + App settings 566 px (cs 598, de 628), the ratings row 852, "Cyberpunk" 466, the title on one
 * line 725 px, the five tags 780 px, all in stage px; the title's lines are 68 × 1.06, the tags' rows 40 px, 10 apart, 24 under them. The
 * interface size changes the stage.
 */
class OverviewHeaderFitTest {
    private class Shape(val name: String, val width: Float, val height: Float, val compact: Boolean)

    private fun shape(panel: TestPanel, size: Float = 1f): Shape {
        val plan = panel.plan(size)
        return Shape("$panel at $size (${plan.stageWidth} × ${plan.stageHeight})", plan.stageWidth, plan.stageHeight, plan.shape == StageShape.COMPACT)
    }

    private val standardPanels = listOf(TestPanels.ODIN, TestPanels.SIXTEEN_TEN, TestPanels.TWENTY_NINE, TestPanel("Retroid 5", 1920f, 1080f, 400f))
    private val compactPanels = TestPanels.SMALL + TestPanels.FOUR_THREE

    private val fourThree = shape(TestPanels.FOUR_THREE)
    private val square = shape(TestPanels.SQUARE)
    private val thor = shape(TestPanels.THOR)
    private val micro = shape(TestPanels.MICRO)
    private val retroid = shape(TestPanels.RETROID_MINI)

    /** Every compact stage of the compact panels at every interface size. */
    private val compactStages = compactPanels.flatMap { panel -> TestPanels.SIZES.map { shape(panel, it) } }.filter { it.compact }

    private fun buttons(lang: String = "en") = when (lang) {
        "cs" -> 717f / 1.2f
        "de" -> 754f / 1.2f
        else -> 566f
    }

    private fun need(lang: String = "en"): OverviewHeaderNeed {
        fun title(column: Float) = ceil(725f / column) * 68f * 1.06f
        fun tags(column: Float): Float {
            val rows = ceil(780f / column)
            return rows * 40f + (rows - 1) * 10f + 24f
        }
        val eyebrow = 15f * 1.2f
        val play = 260f
        return OverviewHeaderNeed(
            buttons = buttons(lang), ratings = 852f, titleWord = 466f,
            header = { 4f + eyebrow + 24f + title(it) + tags(it) + 24f + 104f + 24f + 86f + 24f + HomeCompact.blockHeight },
            columnC = { 4f + eyebrow + 24f + title(it) + tags(it) + 24f + 86f },
            columnC2 = { 4f + eyebrow + 24f + title(it) + 24f + 86f },
            buttonsRoundSettings = play + 20f + OverviewSize.ROUND_SETTINGS,
            cue = 24f + 19f * 1.2f + 18f + 24f,
        )
    }

    private fun area(shape: Shape) = contentArea(shape.height, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).height

    private fun fit(shape: Shape, lang: String = "en") = overviewHeaderFit(shape.width, area(shape), need(lang))

    @Test
    fun standardShapesKeepTodaysHeader() {
        for (panel in standardPanels) for (size in TestPanels.SIZES) {
            val shape = shape(panel, size)
            // A tablet's room (the Odin at 80 %: 2400 × 1350) takes the tablet's header
            if (shape.compact || RoomShare.tablet(false, area(shape))) continue
            val f = fit(shape)
            assertEquals(shape.name, OverviewHeaderLayout.TODAY, f.layout)
            assertEquals(OverviewSize.SIDE, f.side)
            assertEquals(OverviewSize.COVER_W, f.cover)
            assertFalse(f.compact)
        }
    }

    @Test
    fun aTabletGrowsTheHeaderAndBringsAboutAndTheTrailerOntoTheFirstPage() {
        // The 11 in iPad Pro at 120 % and at 145 % of the Odin's size (build/tablet-proto, Game info B)
        val n = need()
        val breath = OverviewGaps.HEADER_BREATH
        for (shape in TestPanels.TABLETS.map { (w, h) -> Shape("$w × $h", w, h, false) }) {
            val area = area(shape)
            val f = overviewHeaderFit(shape.width, area, n)
            assertEquals(shape.name, OverviewHeaderLayout.TABLET, f.layout)
            assertFalse(shape.name, f.compact)
            assertEquals(OverviewSize.SIDE, f.side)
            // The cover × the room share (L15), at most the cap; the column holds the buttons, the ratings and the title's word
            val share = RoomShare.of(shape.width, area, RoomShare.COVER_CAP)
            assertTrue(shape.name, share > 1f)
            assertEquals(OverviewSize.COVER_W * share, f.cover, .01f)
            assertEquals(OverviewSize.COVER_H * share, f.coverHeight, .01f)
            assertTrue(shape.name, f.column >= maxOf(n.buttons, n.ratings, n.titleWord))
            // The band under the header fits the first page above the cue: the launch trailer's 16:9 still alone, at most its column's
            // width, smaller where the first page is short (L12)
            val band = f.band!!
            val header = maxOf(f.coverHeight, n.header(f.column) + 2 * breath)
            assertTrue("${shape.name} still ${band.stillHeight}", header + OverviewSize.BAND_GAP + band.stillHeight + n.cue <= area + .5f)
            assertEquals(shape.width - 2 * OverviewSize.SIDE, band.about + OverviewSize.BAND_COLUMNS_GAP + band.trailer, .01f)
            assertTrue(shape.name, band.still <= band.trailer + .01f && band.stillHeight >= OverviewSize.STILL_MIN)
            assertEquals(band.still * 9f / 16f, band.stillHeight, .01f)
        }
        // Never on the Odin (Automatic and larger), a phone, Thor or 16:10 at 1920 × 1200, compact stages included
        for ((panel, sizes) in TestPanels.notTablet) for (size in sizes) {
            val shape = shape(panel, size)
            val f = overviewHeaderFit(shape.width, area(shape), need(), compact = shape.compact)
            assertTrue(shape.name, f.layout != OverviewHeaderLayout.TABLET && f.band == null)
        }
        // A tall compact stage (1:1) never takes it
        assertTrue(overviewHeaderFit(1920f, area(Shape("1:1", 1920f, 1920f, true)), need(), compact = true).layout != OverviewHeaderLayout.TABLET)
    }

    @Test
    fun aShortBandShrinksTheTrailerOrFallsBackToToday() {
        val wide = 2052f
        // Room for the full still: its column's width; less: smaller, down to its least height; less still: no band
        val full = overviewBand(wide, 600f)!!
        assertEquals(full.trailer, full.still, .01f)
        val still = overviewBand(wide, 300f)!!
        assertEquals(300f, still.stillHeight, .01f)
        assertEquals(300f * 16f / 9f, still.still, .01f)
        assertNull(overviewBand(wide, OverviewSize.STILL_MIN - 1f))
    }

    @Test
    fun theMatrix() {
        for (shape in listOf(fourThree, square, thor, retroid)) assertEquals(shape.name, OverviewHeaderLayout.C, fit(shape).layout)
        assertEquals(micro.name, OverviewHeaderLayout.C2, fit(micro).layout)
    }

    @Test
    fun theRatingsStandInACompactHeaderOnlyWhereTheyFit() {
        // A large phone at the reference size: 2048 × 943 less 133 on both sides and 45 at the bottom (its insets)
        val n = need()
        val phone = Shape("phone", 1782f, 898f, true)
        val f = fit(phone)
        assertEquals(OverviewHeaderLayout.C, f.layout)
        assertTrue("column ${f.column}, needs ${n.columnC(f.column) + OverviewSize.RATINGS_ROW + OverviewGaps.HEADER_BREATH + n.cue} of ${area(phone)}", f.ratings)
        for (shape in compactStages + phone) {
            val c = fit(shape)
            if (!c.ratings) continue
            assertEquals(shape.name, OverviewHeaderLayout.C, c.layout)
            assertTrue(shape.name, c.column >= n.ratings)
            val header = maxOf(c.coverHeight, n.columnC(c.column) + OverviewSize.RATINGS_ROW + OverviewGaps.HEADER_BREATH)
            assertTrue(shape.name, header + n.cue <= area(shape) + .5f)
        }
        // The shortest stages never have them there, the header of a standard shape always
        assertFalse(fit(micro).ratings)
        assertTrue(fit(shape(TestPanels.ODIN)).ratings)
    }

    @Test
    fun coversAndColumnsKeepTheirLeast() {
        for (shape in compactStages) {
            val f = fit(shape)
            assertEquals(shape.name, OverviewSize.COMPACT_SIDE, f.side)
            assertTrue(shape.name, f.cover >= OverviewSize.COVER_W * OverviewSize.COVER_MIN - .01f)
            assertTrue(shape.name, f.column >= OverviewSize.COLUMN_MIN)
        }
    }

    @Test
    fun appSettingsTurnsRoundOnlyWhereTheButtonsDoNotFit() {
        for (shape in compactStages) for (lang in listOf("en", "cs", "de")) {
            val f = fit(shape, lang)
            assertEquals("${shape.name} $lang", f.column < buttons(lang), f.roundSettings)
            assertTrue(f.layout != OverviewHeaderLayout.TODAY)
            if (f.roundSettings) assertEquals(OverviewHeaderLayout.C2, f.layout)
        }
        // English never needs it
        for (shape in compactStages) assertFalse(shape.name, fit(shape).roundSettings)
    }

    @Test
    fun aSectionRestsAtTheContentAreasTop() {
        val anchor = overviewSectionAnchor(1080f, 0f, 0f)
        assertEquals(contentArea(1080f, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).top, anchor)
        assertEquals(64f + 94f * com.limelight.shell.ui.BarZoom.DEFAULT, anchor, .01f)
    }

    @Test
    fun compactSectionBreakpoints() {
        // About: the summary keeps 640 beside the 560 px card, else the card goes under it
        assertTrue(overviewAboutStacked(thor.width - 144f))
        assertTrue(overviewAboutStacked(square.width - 144f))
        assertFalse(overviewAboutStacked(fourThree.width - 144f))
        // Details: two columns of at least 380 inside the card
        assertEquals(2, overviewDetailsColumns(thor.width - 144f))
        assertEquals(1, overviewDetailsColumns(880f))
        // Your streaming: a part under 420 stacks them (every compact shape and 4:3 @369)
        for (shape in listOf(fourThree, square, thor, micro, retroid)) assertTrue(overviewStreamingStacked(shape.width - 144f))
        assertFalse(overviewStreamingStacked(1920f - 300f))
    }

    @Test
    fun theButtonsBreathWithTheFocusAirInEveryFrameAndTheHeaderHasRoomForIt() {
        // Play or App settings focused (86 px high, the overview button's look) opens the 24 px gaps above and below them: their lit edge
        // keeps the focus air from the ratings, tags or title above and the stats below in every frame (BreathingTest's model)
        val button = BreathingTest.Case("overview button", OverviewGaps.BUTTONS, Motion.FOCUS_RING_IN, Motion.FOCUS_RING_OUT, listOf(OverviewGaps.BUTTON_H))
        val above = BreathingPair(null, 0f, OverviewGaps.BUTTONS, OverviewGaps.BUTTON_H, OverviewGaps.HEADER_GAP)
        val below = BreathingPair(OverviewGaps.BUTTONS, OverviewGaps.BUTTON_H, null, 0f, OverviewGaps.HEADER_GAP)
        assertEquals(24f, above.rest, 0f)
        assertTrue(OverviewGaps.HEADER_BREATH > 0f)
        assertTrue(BreathingTest.leastAir(above, null, button) >= FocusSpacing.AIR - 1e-3f)
        assertTrue(BreathingTest.leastAir(below, button, null) >= FocusSpacing.AIR - 1e-3f)
        // 16:9, Thor and 1:1 at every interface size: the open column (today both gaps, C and C2 the one above the buttons) stays above the cue
        val breath = OverviewGaps.HEADER_BREATH
        val n = need()
        for (panel in listOf(TestPanels.ODIN, TestPanels.THOR, TestPanels.SQUARE)) for (size in TestPanels.SIZES) {
            val shape = shape(panel, size)
            val f = fit(shape)
            val area = area(shape)
            val name = "${shape.name} ${f.layout}"
            when (f.layout) {
                OverviewHeaderLayout.TABLET -> assertTrue(name, size < 1f && maxOf(f.coverHeight, n.header(f.column) + 2 * breath) + n.cue <= area)
                OverviewHeaderLayout.TODAY -> assertTrue(name, maxOf(OverviewSize.COVER_H, n.header(f.column) + 2 * breath) + n.cue <= area)
                OverviewHeaderLayout.C -> assertTrue(name, maxOf(f.coverHeight, n.columnC(f.column) + breath) + n.cue <= area + .5f)
                OverviewHeaderLayout.C2 -> assertTrue(name, maxOf(f.coverHeight, n.columnC2(f.column) + breath) <= area + .5f)
            }
        }
    }
}
