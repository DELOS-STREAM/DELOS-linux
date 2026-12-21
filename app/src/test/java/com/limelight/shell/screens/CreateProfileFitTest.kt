package com.limelight.shell.screens

import com.limelight.shell.screens.CreateProfileFit.Layout
import com.limelight.shell.ui.Breathing
import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Who's playing?" on the stage shapes and interface sizes the app runs at, in English, Czech and German. The parts are modelled as they lay
 * out in stage px (the title's line 1.24 × 64, a compact stage's 48; the note's 1.4 × 26 and 14 / 10 px under the title; an avatar's name
 * 1.2 × 26), the circles (144, a compact stage's × its compactScale) with their label the circle's reach and 16 px under them, the 84 px
 * name pill and the 76 px buttons; a pill is 94 + 32 + its label at 26 px across, the labels' widths measured in Chromium with the app's
 * Figtree (prototype `build/focus-air-protos/profile`, whose heights these follow within a few px). The interface size changes the stage.
 */
class CreateProfileFitTest {
    private val reach = FocusSpacing.PILL.reach(PILL_HEIGHT)

    private class Shape(val name: String, val width: Float, val height: Float, val compact: Boolean = false) {
        /** StagePlanner's compactScale: the height against 1080, between .62 and 1. */
        val compactScale: Float get() = if (compact) (height / 1080f).coerceIn(.62f, 1f) else 1f
    }

    private fun shape(panel: TestPanel, size: Float = 1f): Shape {
        val plan = panel.plan(size)
        return Shape("$panel", plan.stageWidth, plan.stageHeight, plan.shape == StageShape.COMPACT)
    }

    private val wide = shape(TestPanels.ODIN)
    private val low = shape(TestPanel("20:9 low", 2400f, 1080f, 400f)) // 2233 x 1005
    private val thor = shape(TestPanels.THOR) // the AYN Thor's lower screen
    private val tall = shape(TestPanels.SIXTEEN_TEN)
    private val big = shape(TestPanel("4:3 large", 1600f, 1200f, 320f)) // 1860 x 1395

    /** The labels at 26 px (Change name, Create profile) and the note on one line at 26 px. */
    private class Words(val change: Float, val create: Float, val note: Float)

    private val words = mapOf(
        "en" to Words(162.9f, 163.8f, 483.9f),
        "cs" to Words(165.0f, 167.1f, 442.9f),
        "de" to Words(158.8f, 170.3f, 603.3f),
    )

    private fun parts(shape: Shape, lang: String = "en"): CreateProfileFit.Parts {
        val w = words.getValue(lang)
        val cs = shape.compactScale
        val title = (if (shape.compact) 48f else 64f) * 1.24f
        val noteMax = if (shape.compact) minOf(1000f, shape.width - 144f) else 1000f
        val noteLines = kotlin.math.ceil(w.note / noteMax)
        val heading = title + (if (shape.compact) 10f else 14f) + noteLines * 26f * 1.4f
        val side = 144f * cs
        val avatar = side + CircleRowLayout.labelGap(side) + 26f * 1.2f
        val buttonGap = if (shape.compact) Compact.BUTTON_GAP else 24f
        val change = 94f + 32f + w.change
        val create = 94f + 32f + w.create
        // The rows of pills breathe: at rest they stand their own gap (the focus air at least)
        val nameGap = Breathing.rest(buttonGap)
        val actionGap = Breathing.rest(buttonGap)
        return CreateProfileFit.Parts(heading = heading, title = title, avatar = avatar, name = 84f, nameWidth = CreateProfileFit.NAME_PILL + nameGap + change,
            create = PILL_HEIGHT, actions = 84f, actionsWidth = CreateProfileFit.NAME_PILL + 2f * actionGap + change + create)
    }

    private fun stage(shape: Shape) = CreateProfileFit.Stage(
        compact = shape.compact, compactScale = shape.compactScale,
        compactRowGap = CreateProfileFit.rowGap(144f * shape.compactScale),
        areaToday = contentArea(shape.height, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).height,
        area = contentArea(shape.height, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR, reach).height,
        width = shape.width - 2f * Compact.SIDE - 2f * reach,
    )

    private fun fit(shape: Shape, lang: String = "en") = CreateProfileFit.choose(parts(shape, lang), stage(shape))

    private fun height(shape: Shape, fit: CreateProfileFit.Fit, lang: String = "en") =
        if (fit.layout == Layout.TODAY) CreateProfileFit.todayHeight(parts(shape, lang), stage(shape))
        else CreateProfileFit.height(fit.layout, parts(shape, lang), fit.gap, fit.headGap, fit.note)

    @Test
    fun everyShapeAndSizeFitsWithTheFocusAir() {
        // Owner, 2026-12-15 (prototype `build/focus-air-protos/profile`, C): the air everywhere. Lead's call 2026-12-18 (L12): where no layout
        // fits (the Retroid Mini and the Pocket Micro at 100 / 120 %), the last one scrolls; only then
        for (lang in words.keys) for (panel in TestPanels.ALL + TestPanels.THREE_TWO) for (size in TestPanels.SIZES) {
            val shape = shape(panel, size)
            val case = "$lang ${shape.name} at $size (${shape.width} x ${shape.height})"
            val f = fit(shape, lang)
            val s = stage(shape)
            val p = parts(shape, lang)
            val fits = height(shape, f, lang) <= s.area + .01f
            assertTrue("$case fits or scrolls (${f.layout}, note ${f.note}): ${height(shape, f, lang)} in ${s.area}", fits != f.scrolls)
            if (f.scrolls) {
                val any = listOf(Layout.ROW, Layout.ROW_LINE).filter { CreateProfileFit.fitsAcross(it, p, s) }
                    .any { l -> listOf(true, false).any { CreateProfileFit.height(l, p, f.gap, f.headGap, it) <= s.area + .01f } }
                assertTrue("$case scrolls although a layout fits", !any && CreateProfileFit.todayHeight(p, s) > s.areaToday)
            }
            assertTrue("$case across (${f.layout})", CreateProfileFit.fitsAcross(f.layout, p, s))
            if (f.layout == Layout.TODAY) continue
            // The pills' gaps keep the focus air, and above the avatars a focused avatar's reach and the air from the note
            assertTrue("$case gap ${f.gap}", FocusSpacing.PILL.air(PILL_HEIGHT, f.gap) >= FocusSpacing.AIR - .001f)
            val side = 144f * shape.compactScale
            assertTrue("$case head ${f.headGap}", CircleRowLayout.LOOK.air(side, f.headGap) >= FocusSpacing.AIR - .001f)
            assertTrue("$case pill ${f.namePill}", f.namePill in CreateProfileFit.NAME_PILL_MIN..CreateProfileFit.NAME_PILL)
        }
        for (lang in words.keys) for (panel in TestPanels.NEVER_SCROLL) assertTrue("$lang $panel never scrolls", !fit(shape(panel), lang).scrolls)
        assertTrue(fit(shape(TestPanels.MICRO)).scrolls)
        // At the Automatic size the one row with its note and the full name pill
        for (lang in words.keys) for (panel in listOf(TestPanels.THOR, TestPanels.SQUARE, TestPanels.ODIN, TestPanels.FOUR_THREE)) {
            val f = fit(shape(panel), lang)
            assertEquals("$lang $panel", Layout.ROW, f.layout)
            assertTrue("$lang $panel note", f.note)
            assertEquals("$lang $panel pill", CreateProfileFit.NAME_PILL, f.namePill, 0f)
        }
    }

    @Test
    fun todaysTwoRowsStayWhereTheyFit() {
        assertEquals("4:3 large", Layout.TODAY, fit(big).layout)
        // 16:10 lost the room for them to the zoomed bars: the one row
        assertEquals("16:10", Layout.ROW, fit(tall).layout)
        // 16:9 never: its two rows need more than the area
        assertTrue(CreateProfileFit.todayHeight(parts(wide), stage(wide)) > stage(wide).areaToday)
    }

    @Test
    fun aCompactStageNeverPutsAllPillsOnOneLine() {
        // Name, Change name and Create profile are wider than a compact stage: where nothing fits, it runs past the area with its pills
        // stacked and without the note rather than past the sides
        val p = parts(thor)
        val s = stage(thor).copy(area = 400f)
        assertFalse(CreateProfileFit.fitsAcross(Layout.ROW_LINE, p, s))
        val f = CreateProfileFit.choose(p, s)
        assertEquals(Layout.ROW, f.layout)
        assertFalse(f.note)
    }

    @Test
    fun aWideStageTooLowForTheRowPutsThePillsOnOneLineBeforeDroppingTheNote() {
        val p = parts(low)
        val s = stage(low)
        val gap = CreateProfileFit.gap(s)
        val head = CreateProfileFit.headGap(s)
        val tight = s.copy(area = CreateProfileFit.height(Layout.ROW, p, gap, head) - 1f)
        val f = CreateProfileFit.choose(p, tight)
        assertEquals(Layout.ROW_LINE, f.layout)
        assertTrue(f.note)
    }
}
