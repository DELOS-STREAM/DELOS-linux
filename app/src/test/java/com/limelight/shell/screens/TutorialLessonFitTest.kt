package com.limelight.shell.screens

import com.limelight.shell.ui.GlyphText
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/**
 * The tutorial's compact lesson pages (audit P1 #18, prototype `build/audit-protos/tutorial` variant C with fallback A2) and its end
 * page (P1 #22, variant A with fallback C). Texts wrap as Figtree (≈ .48 em a character) and Unbounded (≈ .7 em) do in stage px; the
 * kicker is set in capitals with .24 em spacing (≈ .75 em). The page is the stage less 48 px a side, in the content area under the edge
 * and over the page's own hint bar. The interface size changes the stage.
 */
class TutorialLessonFitTest {
    private class Lang(val kicker: String, val title: String, val body: String)

    private val en = Lang("Getting around · 2 of 7", "Pick a game",
        "A starts the highlighted game, or opens whatever is selected: a button, a setting, a menu item.")
    private val cs = Lang("Orientace v aplikaci · 2 z 7", "Vyber hru",
        "A spustí zvýrazněnou hru nebo otevře vybranou položku: tlačítko, nastavení či položku menu.")
    private val de = Lang("Orientierung · 2 von 7", "Spiel auswählen",
        "A startet das hervorgehobene Spiel oder öffnet die Auswahl: eine Schaltfläche, Einstellung oder einen Menüpunkt.")

    private class Shape(val name: String, val width: Float, val height: Float, val compact: Boolean)

    private fun shape(panel: TestPanel, size: Float = 1f): Shape {
        val plan = panel.plan(size)
        return Shape("$panel at $size (${plan.stageWidth} × ${plan.stageHeight})", plan.stageWidth, plan.stageHeight, plan.shape == StageShape.COMPACT)
    }

    private val fourThree = shape(TestPanels.FOUR_THREE)
    private val square = shape(TestPanels.SQUARE)
    private val thor = shape(TestPanels.THOR)
    private val micro = shape(TestPanels.MICRO)
    private val retroid = shape(TestPanels.RETROID_MINI)

    /** Every compact stage of the panels at every interface size. */
    private val compactStages = TestPanels.ALL.flatMap { panel -> TestPanels.SIZES.map { shape(panel, it) } }.filter { it.compact }
    private val progress = 8f

    private fun lines(chars: Int, em: Float, size: Float, width: Float) = ceil(chars * em * size / width).coerceAtLeast(1f)

    /** The text column [width] wide: kicker, title, body (16 apart), and the try pill with its 18 px and the 16 px gap. */
    private fun text(lang: Lang, width: Float, pill: Boolean): Float {
        // A body with a glyph has lines GlyphText.LINE_EM apart (its glyphs' air)
        val body = lines(lang.body.length, .48f, 28f, width) * 28f * maxOf(1.45f, GlyphText.LINE_EM)
        val title = lines(lang.title.length, .7f, 50f, width) * 50f * 1.08f
        return 22f * 1.2f + 16f + title + 16f + body + if (pill) 16f + 18f + 32f + 48f else 0f
    }

    private fun fit(shape: Shape, scene: SceneNeed, lang: Lang = en, compact: Boolean = true): LessonFit {
        val width = shape.width - 96f
        val height = contentArea(shape.height, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR).height
        return lessonFit(compact, width, height, text(lang, width, true), text(lang, width, false), progress, { fraction ->
            val column = width * fraction
            val kicker = lang.kicker.length * .75f * 22f
            val word = lang.title.split(' ').maxOf { it.length } * .7f * 50f
            if (kicker > column || word > column) null else text(lang, column, false)
        }, scene)
    }

    @Test
    fun coverLessonsDropThePillAndScaleTheCovers() {
        for (shape in listOf(fourThree, square, thor, retroid)) {
            val f = fit(shape, LessonSize.COVERS)
            assertEquals(shape.name, LessonLayout.C, f.layout)
            assertTrue(shape.name, TutorialCovers.ROW * f.elementScale >= .5f - 1e-4f)
        }
        assertEquals(micro.name, LessonLayout.A2, fit(micro, LessonSize.COVERS).layout)
        // On every compact stage at every interface size the covers never go under half their row's size
        for (shape in compactStages) {
            val f = fit(shape, LessonSize.COVERS)
            if (f.layout == LessonLayout.C) assertTrue(shape.name, TutorialCovers.ROW * f.elementScale >= .5f - 1e-4f)
        }
    }

    @Test
    fun thorKeepsTheCoversLargeInsteadOfSlivers() {
        val f = fit(thor, LessonSize.COVERS)
        assertTrue("scale ${f.elementScale}", TutorialCovers.ROW * f.elementScale >= .66f)
    }

    @Test
    fun sideBySideTextKeepsTheKickerOnOneLine() {
        for (shape in compactStages) {
            val f = fit(shape, LessonSize.COVERS)
            if (f.layout != LessonLayout.A2) continue
            val column = (shape.width - 96f) * f.textFraction
            assertTrue(shape.name, en.kicker.length * .75f * 22f <= column)
            assertTrue(shape.name, f.textFraction in .46f..(.7f))
            assertEquals(shape.name, 1f, f.elementScale)
        }
    }

    @Test
    fun theChainHoldsInCzechAndGerman() {
        for (lang in listOf(cs, de)) {
            for (shape in listOf(thor, square)) assertEquals(LessonLayout.C, fit(shape, LessonSize.COVERS, lang).layout)
            assertEquals(LessonLayout.A2, fit(micro, LessonSize.COVERS, lang).layout)
        }
    }

    @Test
    fun otherScenesScaleWithinTheirBounds() {
        for (panel in listOf(TestPanels.SQUARE, TestPanels.THOR)) for (size in TestPanels.SIZES) {
            val shape = shape(panel, size)
            // C, or today's page where the smaller interface leaves the room for it
            val touch = fit(shape, LessonSize.TOUCHPAD)
            if (touch != LessonFit.Today) {
                assertEquals(shape.name, LessonLayout.C, touch.layout)
                assertTrue(shape.name, touch.elementScale >= .5f)
            }
            val game = fit(shape, LessonSize.GAME)
            assertTrue(shape.name, game.layout != LessonLayout.A2)
            assertTrue(shape.name, 450f * game.elementScale >= LessonSize.GAME_MIN_HEIGHT - .01f)
        }
        // The PlayStation rows: one column where they fit, else two; on the Pocket Micro nothing fits (documented limit)
        val ps = LessonSize.psRows(rowsHeight = 3 * 98f + 52f, gridHeight = 2 * 98f + 12f)
        assertEquals(1, fit(thor, ps).psColumns)
        val tight = LessonSize.psRows(rowsHeight = 3 * 140f + 52f, gridHeight = 2 * 100f + 12f)
        // 1:1 at 1.2 is held at the smallest stage (1080 × 1080) and keeps one column: Thor's lower screen at 1.2 (1080 × 941) is lower
        assertEquals(2, fit(shape(TestPanels.THOR, 1.2f), tight).psColumns)
        assertEquals(LessonLayout.A2, fit(micro, LessonSize.psRows(3 * 150f + 52f, 2 * 150f + 12f)).layout)
    }

    @Test
    fun standardStagesAndShellElementsKeepTodaysPage() {
        for (size in TestPanels.SIZES) {
            val odin = shape(TestPanels.ODIN, size)
            if (!odin.compact) assertEquals(odin.name, LessonFit.Today, fit(odin, LessonSize.COVERS, compact = false))
        }
        val width = thor.width - 96f
        assertEquals(LessonFit.Today, lessonFit(true, width, 700f, 300f, 200f, progress, { null }, null))
    }

    /** The end page in the content area under and over the edges (the Start button's reach on a compact stage). */
    private fun end(shape: Shape, compact: Boolean = true): EndFit {
        val reach = if (compact) EndSize.BUTTON_REACH else 0f
        val area = contentArea(shape.height, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.EDGE, reach).height
        val width = minOf(EndSize.NOTE_MAX, shape.width - 96f)
        val scale = if (compact) (shape.height / 1080f).coerceIn(.62f, 1f) else 1f
        val titleSize = if (compact) 60f else 84f
        val title = lines("Let's test your device".length, .7f, titleSize, shape.width - 96f) * titleSize * 1.24f
        val note = lines(110, .48f, 30f, width) * 30f * 1.2f
        return endPageFit(area, scale, 22f * 1.2f, title, note, if (compact) 0f else EndSize.BUTTON_ROOM)
    }

    @Test
    fun theEndPageScalesItsCheckAndFallsBackOnTheShortestStages() {
        for (size in TestPanels.SIZES) {
            val odin = shape(TestPanels.ODIN, size)
            if (odin.compact) continue
            val standard = end(odin, compact = false)
            assertEquals(odin.name, EndLayout.A, standard.layout)
            assertEquals(EndSize.CHECK, standard.check)
            assertEquals(1f, standard.gapScale)
        }
        assertEquals(177.2f, end(thor).check, .5f)
        for (size in TestPanels.SIZES) {
            assertEquals(EndLayout.A, end(shape(TestPanels.THOR, size)).layout)
            assertEquals(EndLayout.A, end(shape(TestPanels.SQUARE, size)).layout)
        }
        // The Pocket Micro keeps A as well; C is the fallback of a stage lower still
        assertEquals(EndLayout.A, end(micro).layout)
    }
}
