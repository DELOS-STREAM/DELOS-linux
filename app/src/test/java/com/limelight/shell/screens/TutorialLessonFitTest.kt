package com.limelight.shell.screens

import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/**
 * The tutorial's compact lesson pages (audit P1 #18, prototype `build/audit-protos/tutorial` variant C with fallback A2) and its end
 * page (P1 #22, variant A with fallback C). Texts wrap as Figtree (≈ .48 em a character) and Unbounded (≈ .7 em) do at the interface
 * size; the kicker is set in capitals with .24 em spacing (≈ .75 em). The page is the stage less 48 px a side, in the content area
 * under the edge and over the page's own hint bar.
 */
class TutorialLessonFitTest {
    private class Lang(val kicker: String, val title: String, val body: String)

    private val en = Lang("Getting around · 2 of 7", "Pick a game",
        "A starts the highlighted game, or opens whatever is selected: a button, a setting, a menu item.")
    private val cs = Lang("Orientace v aplikaci · 2 z 7", "Vyber hru",
        "A spustí zvýrazněnou hru nebo otevře vybranou položku: tlačítko, nastavení či položku menu.")
    private val de = Lang("Orientierung · 2 von 7", "Spiel auswählen",
        "A startet das hervorgehobene Spiel oder öffnet die Auswahl: eine Schaltfläche, Einstellung oder einen Menüpunkt.")

    private class Shape(val width: Float, val height: Float)

    private val fourThree = Shape(1452f, 1089f)
    private val square = Shape(1050.7f, 1050.7f)
    private val thor = Shape(1098.6f, 956.8f)
    private val micro = Shape(1082.4f, 721.6f)
    private val retroid = Shape(1107.6f, 830.7f)
    private val scales = listOf(1f, 1.2f, 1.3f)
    private val progress = 8f

    private fun lines(chars: Int, em: Float, size: Float, s: Float, width: Float) = ceil(chars * em * size * s / width).coerceAtLeast(1f)

    /** The text column [width] wide: kicker, title, body (16 apart), and the try pill with its 18 px and the 16 px gap. */
    private fun text(lang: Lang, s: Float, width: Float, pill: Boolean): Float {
        val body = lines(lang.body.length, .48f, 28f, s, width) * 28f * 1.45f * s
        val title = lines(lang.title.length, .7f, 50f, s, width) * 50f * 1.08f * s
        return 22f * 1.2f * s + 16f + title + 16f + body + if (pill) 16f + 18f + 32f + 48f * s else 0f
    }

    private fun fit(shape: Shape, s: Float, scene: SceneNeed, lang: Lang = en, compact: Boolean = true): LessonFit {
        val width = shape.width - 96f
        val height = contentArea(shape.height, s, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR).height
        return lessonFit(compact, width, height, text(lang, s, width, true), text(lang, s, width, false), progress, { fraction ->
            val column = width * fraction
            val kicker = lang.kicker.length * .75f * 22f * s
            val word = lang.title.split(' ').maxOf { it.length } * .7f * 50f * s
            if (kicker > column || word > column) null else text(lang, s, column, false)
        }, scene)
    }

    @Test
    fun coverLessonsDropThePillAndScaleTheCovers() {
        for (shape in listOf(fourThree, square, thor)) for (s in scales) {
            val f = fit(shape, s, LessonSize.COVERS)
            assertEquals("${shape.width} $s", LessonLayout.C, f.layout)
            assertTrue(TutorialCovers.ROW * f.elementScale >= .5f - 1e-4f)
        }
        assertEquals(LessonLayout.C, fit(retroid, 1f, LessonSize.COVERS).layout)
        assertEquals(LessonLayout.C, fit(retroid, 1.2f, LessonSize.COVERS).layout)
        assertEquals(LessonLayout.A2, fit(retroid, 1.3f, LessonSize.COVERS).layout)
        for (s in scales) assertEquals("Micro $s", LessonLayout.A2, fit(micro, s, LessonSize.COVERS).layout)
    }

    @Test
    fun thorAt120KeepsTheCoversLargeInsteadOfSlivers() {
        val f = fit(thor, 1.2f, LessonSize.COVERS)
        assertTrue("scale ${f.elementScale}", TutorialCovers.ROW * f.elementScale >= .66f)
    }

    @Test
    fun sideBySideTextKeepsTheKickerOnOneLine() {
        for (s in scales) {
            val f = fit(micro, s, LessonSize.COVERS)
            val column = (micro.width - 96f) * f.textFraction
            assertTrue(en.kicker.length * .75f * 22f * s <= column)
            assertTrue(f.textFraction in .46f..(.7f))
            assertEquals(1f, f.elementScale)
        }
    }

    @Test
    fun theChainHoldsInCzechAndGerman() {
        for (lang in listOf(cs, de)) {
            for (shape in listOf(thor, square)) assertEquals(LessonLayout.C, fit(shape, 1.2f, LessonSize.COVERS, lang).layout)
            assertEquals(LessonLayout.A2, fit(micro, 1.2f, LessonSize.COVERS, lang).layout)
        }
    }

    @Test
    fun otherScenesScaleWithinTheirBounds() {
        for (shape in listOf(square, thor)) for (s in scales) {
            val touch = fit(shape, s, LessonSize.TOUCHPAD)
            assertEquals(LessonLayout.C, touch.layout)
            assertTrue(touch.elementScale >= .5f)
            val game = fit(shape, s, LessonSize.GAME)
            assertTrue(game.layout != LessonLayout.A2)
            assertTrue(450f * game.elementScale >= LessonSize.GAME_MIN_HEIGHT - .01f)
        }
        // The PlayStation rows: one column where they fit, else two; on the Pocket Micro at 130 % nothing fits (documented limit)
        val ps = LessonSize.psRows(rowsHeight = 3 * 98f + 52f, gridHeight = 2 * 98f + 12f)
        assertEquals(1, fit(thor, 1f, ps).psColumns)
        val tight = LessonSize.psRows(rowsHeight = 3 * 140f + 52f, gridHeight = 2 * 100f + 12f)
        assertEquals(2, fit(square, 1.3f, tight).psColumns)
        assertEquals(LessonLayout.A2, fit(micro, 1.3f, LessonSize.psRows(3 * 150f + 52f, 2 * 150f + 12f)).layout)
    }

    @Test
    fun standardStagesAndShellElementsKeepTodaysPage() {
        for (s in scales) {
            assertEquals(LessonFit.Today, fit(Shape(1920f, 1080f), s, LessonSize.COVERS, compact = false))
            val width = thor.width - 96f
            assertEquals(LessonFit.Today, lessonFit(true, width, 700f, 300f, 200f, progress, { null }, null))
        }
    }

    /** The end page in the content area under and over the edges (the Start button's reach on a compact stage). */
    private fun end(shape: Shape, s: Float, compact: Boolean = true): EndFit {
        val reach = if (compact) EndSize.BUTTON_REACH else 0f
        val area = contentArea(shape.height, s, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.EDGE, reach).height
        val width = minOf(EndSize.NOTE_MAX, shape.width - 96f)
        val scale = if (compact) (shape.height / 1080f).coerceIn(.62f, 1f) else 1f
        val titleSize = if (compact) 60f else 84f
        val title = lines("Let's test your device".length, .7f, titleSize, s, shape.width - 96f) * titleSize * 1.24f * s
        val note = lines(110, .48f, 30f, s, width) * 30f * 1.2f * s
        return endPageFit(area, scale, 22f * 1.2f * s, title, note, if (compact) 0f else EndSize.BUTTON_ROOM)
    }

    @Test
    fun theEndPageScalesItsCheckAndFallsBackOnTheShortestStages() {
        for (s in scales) {
            val standard = end(Shape(1920f, 1080f), s, compact = false)
            assertEquals(EndLayout.A, standard.layout)
            assertEquals(EndSize.CHECK, standard.check)
            assertEquals(1f, standard.gapScale)
        }
        assertEquals(177.2f, end(thor, 1f).check, .5f)
        assertEquals(EndLayout.A, end(thor, 1.3f).layout)
        assertEquals(EndLayout.A, end(square, 1.3f).layout)
        assertEquals(EndLayout.C, end(micro, 1.3f).layout)
    }
}
