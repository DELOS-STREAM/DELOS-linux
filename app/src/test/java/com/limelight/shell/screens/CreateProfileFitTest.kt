package com.limelight.shell.screens

import com.limelight.shell.screens.CreateProfileFit.Layout
import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Who's playing?" on the stage shapes and interface sizes the app runs at (English). The parts are modelled as they lay out: texts grow
 * with the interface size [s] (the title's line 1.24 × 64, a compact stage's 48; the note's 1.4 × 26 and 14 / 10 px under the title; an
 * avatar's name 1.2 × 26), the circles (144, a compact stage's × its compactScale) and the 84 px name pill and 76 px buttons stay in stage
 * px; Change name is 120 + 165 × s across, Create profile 120 + 175 × s (prototype `build/layout-protos2/a/p3-profile.html`, whose Chromium
 * heights these follow within a few px: today needs 816 / 851 / 866 px on 16:9).
 */
class CreateProfileFitTest {
    private val reach = FocusSpacing.PILL.reach(PILL_HEIGHT)

    private class Shape(val width: Float, val height: Float, val compact: Boolean = false) {
        /** StagePlanner's compactScale: the height against 1080, between .62 and 1. */
        val compactScale: Float get() = if (compact) (height / 1080f).coerceIn(.62f, 1f) else 1f
    }

    private val wide = Shape(1920f, 1080f)
    private val low = Shape(2233f, 1005f) // 20:9
    private val square = Shape(1116f, 1116f, compact = true) // 1:1
    private val thor = Shape(1099f, 957f, compact = true) // the AYN Thor's lower screen
    private val tall = Shape(1920f, 1200f) // 16:10
    private val tablet = Shape(1860f, 1395f) // 4:3

    private fun parts(shape: Shape, s: Float): CreateProfileFit.Parts {
        val cs = shape.compactScale
        val heading = if (shape.compact) 48f * 1.24f * s + 10f + 26f * 1.4f * s else 64f * 1.24f * s + 14f + 26f * 1.4f * s
        val side = 144f * cs
        val labelGap = if (shape.compact) CircleRowLayout.labelGap(side) else 14f
        val avatar = side + labelGap + 26f * 1.2f * s
        val buttonGap = if (shape.compact) Compact.BUTTON_GAP else 24f
        val change = 120f + 165f * s
        val create = 120f + 175f * s
        return CreateProfileFit.Parts(heading = heading, avatar = avatar, name = 84f, nameWidth = 520f + buttonGap + change, create = PILL_HEIGHT,
            actions = 84f, actionsWidth = 520f + 2f * maxOf(buttonGap, CreateProfileFit.FLOOR) + change + create)
    }

    private fun stage(shape: Shape, s: Float) = CreateProfileFit.Stage(
        compact = shape.compact, compactScale = shape.compactScale,
        compactRowGap = maxOf(CreateProfileFit.ROW_GAP * shape.compactScale, CircleRowLayout.rowGap(144f * shape.compactScale)),
        areaToday = contentArea(shape.height, s, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).height,
        area = contentArea(shape.height, s, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR, reach).height,
        width = shape.width - 2f * Compact.SIDE - 2f * reach,
    )

    private fun fit(shape: Shape, s: Float) = CreateProfileFit.choose(parts(shape, s), stage(shape, s))

    private fun height(shape: Shape, s: Float, fit: CreateProfileFit.Fit) =
        if (fit.layout == Layout.TODAY) CreateProfileFit.todayHeight(parts(shape, s), stage(shape, s)) else CreateProfileFit.height(fit.layout, parts(shape, s), fit.gap)

    @Test
    fun todaysTwoRowsStayWhereTheyFit() {
        for (s in listOf(1f, 1.2f)) {
            assertEquals("16:10 at $s", Layout.TODAY, fit(tall, s).layout)
            assertEquals("4:3 at $s", Layout.TODAY, fit(tablet, s).layout)
        }
        assertEquals("4:3 at 1.3", Layout.TODAY, fit(tablet, 1.3f).layout)
        // Today's model matches the prototype's measured column on 16:9 (816 / 851 / 866)
        assertEquals(816f, CreateProfileFit.todayHeight(parts(wide, 1f), stage(wide, 1f)), 3f)
        assertEquals(851f, CreateProfileFit.todayHeight(parts(wide, 1.2f), stage(wide, 1.2f)), 3f)
    }

    @Test
    fun oneRowWithTheDesignGapWhereTodayRunsIntoTheHintBar() {
        // 16:9 at every size (today's Create profile stood in the hint bar's band), 20:9 at 100 / 120 %, 1:1 at every size (its column
        // scrolled) and Thor at 100 / 120 %
        for ((shape, s) in listOf(wide to 1f, wide to 1.2f, wide to 1.3f, low to 1f, low to 1.2f, square to 1f, square to 1.2f, square to 1.3f,
            thor to 1f, thor to 1.2f)) {
            val f = fit(shape, s)
            assertEquals("${shape.width} at $s", Layout.ROW, f.layout)
            assertEquals("${shape.width} at $s gap", CreateProfileFit.gap(stage(shape, s)), f.gap, .001f)
        }
    }

    @Test
    fun theTightestStagesStillFitWithoutSqueezing() {
        // 20:9 and Thor at 130 % have a few px: the gap gives way to its floor or the pills share one line, nothing shrinks
        for ((shape, s) in listOf(low to 1.3f, thor to 1.3f)) {
            val f = fit(shape, s)
            assertNotEquals("${shape.width} at $s", Layout.TODAY, f.layout)
            assertTrue("${shape.width} at $s gap ${f.gap}", f.gap >= CreateProfileFit.FLOOR - .001f)
            assertTrue("${shape.width} at $s fits", height(shape, s, f) <= stage(shape, s).area + .01f)
            assertTrue("${shape.width} at $s across", CreateProfileFit.fitsAcross(f.layout, parts(shape, s), stage(shape, s)))
        }
    }

    @Test
    fun aCompactStageNeverPutsAllPillsOnOneLine() {
        // Name, Change name and Create profile are wider than a compact stage: when even the floor gap does not hold the one row, it runs
        // past the area with its pills stacked rather than past the sides
        val p = parts(thor, 1.3f)
        val s = stage(thor, 1.3f).copy(area = 400f)
        assertTrue(!CreateProfileFit.fitsAcross(Layout.ROW_LINE, p, s))
        assertEquals(CreateProfileFit.Fit(Layout.ROW, CreateProfileFit.FLOOR), CreateProfileFit.choose(p, s))
    }

    @Test
    fun aWideStageTooLowForTheRowPutsThePillsOnOneLine() {
        val p = parts(low, 1.3f)
        val s = stage(low, 1.3f)
        val tight = s.copy(area = CreateProfileFit.height(Layout.ROW, p, CreateProfileFit.FLOOR) - 1f)
        assertEquals(Layout.ROW_LINE, CreateProfileFit.choose(p, tight).layout)
    }
}
