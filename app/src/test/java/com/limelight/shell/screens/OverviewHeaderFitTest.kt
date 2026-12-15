package com.limelight.shell.screens

import com.limelight.shell.ui.BreathingPair
import com.limelight.shell.ui.BreathingTest
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/**
 * The game overview's header on compact stages (audit P1 #9, prototype `build/audit-protos/overview` variant C with C2), for the
 * prototype's fixture (Cyberpunk 2077): Play + App settings 566 / 622 / 649 px at 100 / 120 / 130 % (cs 717, de 754 at 120), the ratings
 * row 852 / 942 / 989, "Cyberpunk" 466 / 560 / 606, the title on one line 725 px at 100 %, the five tags 780 px. Lines grow with the
 * interface size [s]; the title's lines are 68 × 1.06, the tags' rows 40 px, 10 apart, 24 under them.
 */
class OverviewHeaderFitTest {
    private class Shape(val width: Float, val height: Float)

    private val fourThree = Shape(1452f, 1089f)
    private val square = Shape(1050.7f, 1050.7f)
    private val thor = Shape(1098.6f, 956.8f)
    private val micro = Shape(1082.4f, 721.6f)
    private val retroid = Shape(1107.6f, 830.7f)
    private val standard = listOf(Shape(1920f, 1080f), Shape(1920f, 1200f), Shape(2400f, 1080f), Shape(1786f, 1005f))
    private val scales = listOf(1f, 1.2f, 1.3f)

    private fun buttons(s: Float, lang: String = "en") = when (lang) {
        "cs" -> 717f / 1.2f * s
        "de" -> 754f / 1.2f * s
        else -> when (s) { 1f -> 566f; 1.2f -> 622f; else -> 649f }
    }

    private fun need(s: Float, lang: String = "en"): OverviewHeaderNeed {
        val ratings = when (s) { 1f -> 852f; 1.2f -> 942f; else -> 989f }
        val word = when (s) { 1f -> 466f; 1.2f -> 560f; else -> 606f }
        fun title(column: Float) = ceil(725f * s / column) * 68f * 1.06f * s
        fun tags(column: Float): Float {
            val rows = ceil(780f * s / column)
            return rows * 40f + (rows - 1) * 10f + 24f
        }
        val eyebrow = 15f * 1.2f * s
        val play = 260f * s
        return OverviewHeaderNeed(
            buttons = buttons(s, lang), ratings = ratings, titleWord = word,
            headerToday = 4f + eyebrow + 24f + title(1208f) + tags(1208f) + 24f + 104f + 24f + 86f + 24f + 44f * s,
            columnC = { 4f + eyebrow + 24f + title(it) + tags(it) + 24f + 86f },
            columnC2 = { 4f + eyebrow + 24f + title(it) + 24f + 86f },
            buttonsRoundSettings = play + 20f + OverviewSize.ROUND_SETTINGS,
            cue = 24f + 19f * 1.2f * s + 18f + 24f,
        )
    }

    private fun area(shape: Shape, s: Float) = contentArea(shape.height, s, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).height

    private fun fit(shape: Shape, s: Float, lang: String = "en") = overviewHeaderFit(shape.width, area(shape, s), need(s, lang))

    @Test
    fun standardShapesKeepTodaysHeader() {
        for (shape in standard) for (s in scales) {
            val f = fit(shape, s)
            assertEquals("${shape.width} × ${shape.height} $s", OverviewHeaderLayout.TODAY, f.layout)
            assertEquals(OverviewSize.SIDE, f.side)
            assertEquals(OverviewSize.COVER_W, f.cover)
            assertFalse(f.compact)
        }
    }

    @Test
    fun theMatrix() {
        for (shape in listOf(fourThree, square, thor)) for (s in scales) {
            assertEquals("${shape.width} $s", OverviewHeaderLayout.C, fit(shape, s).layout)
        }
        for (s in scales) assertEquals("Micro $s", OverviewHeaderLayout.C2, fit(micro, s).layout)
        assertEquals(OverviewHeaderLayout.C, fit(retroid, 1f).layout)
        assertEquals(OverviewHeaderLayout.C2, fit(retroid, 1.2f).layout)
        assertEquals(OverviewHeaderLayout.C2, fit(retroid, 1.3f).layout)
    }

    @Test
    fun coversAndColumnsMatchThePrototype() {
        val thor120 = fit(thor, 1.2f)
        assertEquals(293f, thor120.cover, 1f)
        assertEquals(440f, thor120.coverHeight, 1.5f)
        assertEquals(622f, thor120.column, 1f)
        val fourThree120 = fit(fourThree, 1.2f)
        assertEquals(240f, fourThree120.cover, 1f)
        assertEquals(360f, fourThree120.coverHeight, 1f)
        assertEquals(928f, fourThree120.column, 1f)
        for (shape in listOf(fourThree, square, thor, micro, retroid)) for (s in scales) {
            val f = fit(shape, s)
            assertEquals(OverviewSize.COMPACT_SIDE, f.side)
            assertTrue(f.cover >= OverviewSize.COVER_W * OverviewSize.COVER_MIN - .01f)
            assertTrue(f.column >= OverviewSize.COLUMN_MIN)
        }
    }

    @Test
    fun appSettingsTurnsRoundOnlyWhereTheButtonsDoNotFit() {
        for (shape in listOf(thor, square, micro)) for (lang in listOf("en", "cs", "de")) {
            val f = fit(shape, 1.2f, lang)
            assertEquals("${shape.width} $lang", f.column < buttons(1.2f, lang), f.roundSettings)
            assertTrue(f.layout != OverviewHeaderLayout.TODAY)
            if (f.roundSettings) assertEquals(OverviewHeaderLayout.C2, f.layout)
        }
        // The prototype's case: German at 120 % on the Pocket Micro; English never needs it
        assertTrue(fit(micro, 1.2f, "de").roundSettings)
        for (shape in listOf(thor, square, micro, retroid)) for (s in scales) assertFalse(fit(shape, s).roundSettings)
    }

    @Test
    fun aSectionRestsAtTheContentAreasTop() {
        for (s in scales) {
            val anchor = overviewSectionAnchor(1080f, s, 0f, 0f)
            assertEquals(contentArea(1080f, s, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).top, anchor)
            assertTrue(anchor >= 64f + 94f * s - .01f)
        }
        assertEquals(176.8f, overviewSectionAnchor(1080f, 1.2f, 0f, 0f), .01f)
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
        // 16:9, Thor and 1:1 at 100 / 120 / 130 %: the open column (today both gaps, C and C2 the one above the buttons) stays above the cue
        val breath = OverviewGaps.HEADER_BREATH
        for (shape in listOf(standard[0], thor, square)) for (s in scales) {
            val f = fit(shape, s)
            val n = need(s)
            val area = area(shape, s)
            val name = "${shape.width} × ${shape.height} $s ${f.layout}"
            when (f.layout) {
                OverviewHeaderLayout.TODAY -> assertTrue(name, maxOf(OverviewSize.COVER_H, n.headerToday + 2 * breath) + n.cue <= area)
                OverviewHeaderLayout.C -> assertTrue(name, maxOf(f.coverHeight, n.columnC(f.column) + breath) + n.cue <= area + .5f)
                OverviewHeaderLayout.C2 -> assertTrue(name, maxOf(f.coverHeight, n.columnC2(f.column) + breath) <= area + .5f)
            }
        }
    }
}
