package com.limelight.shell.screens

import com.limelight.shell.screens.CreateProfileFit.Layout
import com.limelight.shell.ui.Breathing
import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Who's playing?" on the stage shapes and interface sizes the app runs at, in English, Czech and German. The parts are modelled as they lay
 * out: texts grow with the interface size [s] (the title's line 1.24 × 64, a compact stage's 48; the note's 1.4 × 26 and 14 / 10 px under
 * the title; an avatar's name 1.2 × 26), the circles (144, a compact stage's × its compactScale) with their label the circle's reach and
 * 16 px under them, the 84 px name pill and the 76 px buttons stay in stage px; a pill is 94 + (32 + its label at 26 px) × s across, the
 * labels' widths measured in Chromium with the app's Figtree (prototype `build/focus-air-protos/profile`, whose heights these follow
 * within a few px).
 */
class CreateProfileFitTest {
    private val reach = FocusSpacing.PILL.reach(PILL_HEIGHT)

    private class Shape(val name: String, val width: Float, val height: Float, val compact: Boolean = false) {
        /** StagePlanner's compactScale: the height against 1080, between .62 and 1. */
        val compactScale: Float get() = if (compact) (height / 1080f).coerceIn(.62f, 1f) else 1f
    }

    private val wide = Shape("16:9", 1920f, 1080f)
    private val low = Shape("20:9", 2233f, 1005f)
    private val square = Shape("1:1", 1050.7f, 1050.7f, compact = true)
    private val thor = Shape("Thor", 1098.6f, 956.8f, compact = true) // the AYN Thor's lower screen
    private val tablet = Shape("4:3", 1452f, 1089f, compact = true) // 4:3 at 369 dpi
    private val tall = Shape("16:10", 1920f, 1200f)
    private val big = Shape("4:3 large", 1860f, 1395f)

    /** The labels at 26 px (Change name, Create profile) and the note on one line at 26 px. */
    private class Words(val change: Float, val create: Float, val note: Float)

    private val words = mapOf(
        "en" to Words(162.9f, 163.8f, 483.9f),
        "cs" to Words(165.0f, 167.1f, 442.9f),
        "de" to Words(158.8f, 170.3f, 603.3f),
    )

    private fun parts(shape: Shape, s: Float, lang: String = "en"): CreateProfileFit.Parts {
        val w = words.getValue(lang)
        val cs = shape.compactScale
        val title = (if (shape.compact) 48f else 64f) * 1.24f * s
        val noteMax = if (shape.compact) minOf(1000f, shape.width - 144f) else 1000f
        val noteLines = kotlin.math.ceil(w.note * s / noteMax)
        val heading = title + (if (shape.compact) 10f else 14f) + noteLines * 26f * 1.4f * s
        val side = 144f * cs
        val avatar = side + CircleRowLayout.labelGap(side) + 26f * 1.2f * s
        val buttonGap = if (shape.compact) Compact.BUTTON_GAP else 24f
        val change = 94f + (32f + w.change) * s
        val create = 94f + (32f + w.create) * s
        // The rows of pills breathe: at rest they stand their own gap (the focus air at least)
        val nameGap = Breathing.rest(buttonGap)
        val actionGap = Breathing.rest(buttonGap)
        return CreateProfileFit.Parts(heading = heading, title = title, avatar = avatar, name = 84f, nameWidth = CreateProfileFit.NAME_PILL + nameGap + change,
            create = PILL_HEIGHT, actions = 84f, actionsWidth = CreateProfileFit.NAME_PILL + 2f * actionGap + change + create)
    }

    private fun stage(shape: Shape, s: Float) = CreateProfileFit.Stage(
        compact = shape.compact, compactScale = shape.compactScale,
        compactRowGap = CreateProfileFit.rowGap(144f * shape.compactScale),
        areaToday = contentArea(shape.height, s, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).height,
        area = contentArea(shape.height, s, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR, reach).height,
        width = shape.width - 2f * Compact.SIDE - 2f * reach,
    )

    private fun fit(shape: Shape, s: Float, lang: String = "en") = CreateProfileFit.choose(parts(shape, s, lang), stage(shape, s))

    private fun height(shape: Shape, s: Float, fit: CreateProfileFit.Fit, lang: String = "en") =
        if (fit.layout == Layout.TODAY) CreateProfileFit.todayHeight(parts(shape, s, lang), stage(shape, s))
        else CreateProfileFit.height(fit.layout, parts(shape, s, lang), fit.gap, fit.headGap, fit.note)

    @Test
    fun everyShapeAndSizeFitsWithTheFocusAir() {
        // Owner, 2026-12-15 (prototype `build/focus-air-protos/profile`, C): the air everywhere; only Thor's lower screen at 130 % has
        // to give up the heading's note; 1:1 at 120 / 130 % narrows the name pill to keep its row inside the area
        for (lang in words.keys) for (shape in listOf(thor, square, wide, tablet)) for (s in listOf(1f, 1.2f, 1.3f)) {
            val case = "$lang ${shape.name} at $s"
            val f = fit(shape, s, lang)
            assertEquals(case, Layout.ROW, f.layout)
            assertEquals(case, !(shape === thor && s == 1.3f), f.note)
            assertTrue("$case fits", height(shape, s, f, lang) <= stage(shape, s).area + .01f)
            assertTrue("$case across", CreateProfileFit.fitsAcross(f.layout, parts(shape, s, lang), stage(shape, s)))
            // The pills' gaps keep the focus air, and above the avatars a focused avatar's reach and the air from the note
            assertTrue("$case gap ${f.gap}", FocusSpacing.PILL.air(PILL_HEIGHT, f.gap) >= FocusSpacing.AIR - .001f)
            val side = 144f * shape.compactScale
            assertTrue("$case head ${f.headGap}", CircleRowLayout.LOOK.air(side, f.headGap) >= FocusSpacing.AIR - .001f)
            assertTrue("$case pill ${f.namePill}", f.namePill in CreateProfileFit.NAME_PILL_MIN..CreateProfileFit.NAME_PILL)
            assertEquals("$case pill ${f.namePill}", shape === square && s > 1f, f.namePill < CreateProfileFit.NAME_PILL)
        }
    }

    @Test
    fun thorAt130NeedsMoreThanTheAirLeavesWithTheNote() {
        // With the note the one row is taller than the area (the prototype: 613.5 of 595.2 px); without it, it fits
        val p = parts(thor, 1.3f)
        val st = stage(thor, 1.3f)
        val gap = CreateProfileFit.gap(st)
        val head = CreateProfileFit.headGap(st)
        assertTrue(CreateProfileFit.height(Layout.ROW, p, gap, head, note = true) > st.area)
        assertTrue(CreateProfileFit.height(Layout.ROW, p, gap, head, note = false) <= st.area)
        assertFalse(CreateProfileFit.fitsAcross(Layout.ROW_LINE, p, st))
    }

    @Test
    fun todaysTwoRowsStayWhereTheyFit() {
        for (s in listOf(1f, 1.2f, 1.3f)) assertEquals("4:3 large at $s", Layout.TODAY, fit(big, s).layout)
        assertEquals("16:10 at 1", Layout.TODAY, fit(tall, 1f).layout)
        // 16:9 never: its two rows need more than the area at every size
        for (s in listOf(1f, 1.2f, 1.3f)) assertTrue(CreateProfileFit.todayHeight(parts(wide, s), stage(wide, s)) > stage(wide, s).areaToday)
    }

    @Test
    fun aCompactStageNeverPutsAllPillsOnOneLine() {
        // Name, Change name and Create profile are wider than a compact stage: where nothing fits, it runs past the area with its pills
        // stacked and without the note rather than past the sides
        val p = parts(thor, 1.3f)
        val s = stage(thor, 1.3f).copy(area = 400f)
        assertFalse(CreateProfileFit.fitsAcross(Layout.ROW_LINE, p, s))
        val f = CreateProfileFit.choose(p, s)
        assertEquals(Layout.ROW, f.layout)
        assertFalse(f.note)
    }

    @Test
    fun aWideStageTooLowForTheRowPutsThePillsOnOneLineBeforeDroppingTheNote() {
        val p = parts(low, 1.3f)
        val s = stage(low, 1.3f)
        val gap = CreateProfileFit.gap(s)
        val head = CreateProfileFit.headGap(s)
        val tight = s.copy(area = CreateProfileFit.height(Layout.ROW, p, gap, head) - 1f)
        val f = CreateProfileFit.choose(p, tight)
        assertEquals(Layout.ROW_LINE, f.layout)
        assertTrue(f.note)
    }
}
