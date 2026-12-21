package com.limelight.shell.screens

import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The settings search's letter picker on non-compact stages (Fable's audit P1 #4; owner, 2026-12-15, prototype `build/audit-protos/search`,
 * "B, then C"): more than four rows of keys used to push the Space / Delete / Clear pills out of the column. Today's picker stays while it
 * fits, then Delete and Clear go beside the field and the keys shrink to the 64 px target, then the keys scroll in their box.
 */
class LetterPickerFitTest {
    /**
     * The height the picker's row has: the settings' top and bottom limits less the title (Unbounded 46, line 1.24), its 14 px, the hint
     * (Figtree 22, line 1.2) and the 32 px under it. 16:9: 651 (the audit's number) less what the zoomed bars take (94 + 74 bar px).
     */
    private fun rowHeight(stage: StageMetrics): Float =
        stage.stageHeight - SettingsLayout.top(stage) - SettingsLayout.bottom(stage) - 46f * 1.24f - 14f - 22f * 1.2f - 32f

    private val panels = listOf(
        TestPanel("16:9", 1920f, 1080f, 320f), TestPanel("3:2", 2160f, 1440f, 492f), TestPanel("16:10", 1920f, 1200f, 320f),
        TestPanel("20:9", 2400f, 1080f, 360f),
    )

    /** The non-compact stages of the panels at every interface size: where the picker stands in its column. */
    private val shapes = panels.flatMap { panel -> TestPanels.SIZES.map { "$panel at $it" to panel.metrics(it) } }.filter { it.second.shape != StageShape.COMPACT }

    /** The alphabets' key counts and Space's word in em (Figtree SemiBold; the Cyrillic and kana words are estimates, no glyphs in it). */
    private val languages = listOf("en" to (36 to 2.825f), "de" to (36 to 5.502f), "cs" to (51 to 3.324f), "uk" to (43 to 3.4f), "ko" to (50 to 3.4f), "ja" to (56 to 3.4f))

    private fun fit(keys: Int, space: Float, stage: StageMetrics): LetterPicker.Fit =
        LetterPicker.fit(keys, rowHeight(stage), space * 28f + 2f * LetterPicker.WIDE_PADDING)

    @Test
    fun theRowHeightIsTheAuditsOnSixteenByNine() {
        assertEquals(651f - (94f + 74f) * (com.limelight.shell.ui.BarZoom.DEFAULT - 1f), rowHeight(panels[0].metrics()), 1.5f)
    }

    @Test
    fun fourRowsOfKeysKeepTodaysPicker() {
        // English and German (36 keys, four rows) look as they always did on every full-size shape at the Automatic and the smaller size
        // (the largest takes the keys beside the field on 16:10, which still fits: everyLayoutFitsItsRow)
        for ((name, stage) in shapes.filter { !it.first.endsWith("at 1.2") }) for (lang in listOf("en", "de")) {
            val (keys, space) = languages.toMap().getValue(lang)
            assertEquals("$lang $name", LetterPicker.Mode.TODAY, fit(keys, space, stage).mode)
        }
    }

    @Test
    fun czechKeepsEveryKeyOnScreenWithKeysOfAtLeastTheTarget() {
        // Czech on 16:9: 74 px keys beside-the-field layout (the prototype's number), all six rows shown
        val fit = fit(51, 3.324f, panels[0].metrics())
        assertEquals(LetterPicker.Mode.BESIDE, fit.mode)
        assertEquals(74, fit.key)
    }

    @Test
    fun everyLayoutFitsItsRow() {
        // The pills (or the keys beside the field) never reach the hint bar's gap again, and a key is never under 64 px
        for ((name, stage) in shapes) for ((lang, ks) in languages) {
            val (keys, space) = ks
            val fit = fit(keys, space, stage)
            val height = rowHeight(stage)
            val need = when (fit.mode) {
                LetterPicker.Mode.TODAY -> LetterPicker.columnHeight(fit.rows, fit.key)
                LetterPicker.Mode.BESIDE -> 84f + LetterPicker.FIELD_TO_KEYS.rest + LetterPicker.FIELD_BREATH + fit.keysHeight
                LetterPicker.Mode.SCROLL -> LetterPicker.columnHeight(fit.rows, fit.key) - fit.rows * (fit.key + LetterPicker.GAP) + LetterPicker.GAP + fit.keysHeight
            }
            assertTrue("$lang $name ${fit.mode}: $need of $height", need <= height + .5f)
            assertTrue("$lang $name", fit.key >= LetterPicker.MIN_KEY)
            if (fit.mode == LetterPicker.Mode.SCROLL) assertTrue("$lang $name: ${fit.visible} rows", fit.visible >= 3)
        }
    }

    @Test
    fun keysThatWouldShrinkUnderTheTargetScrollInstead() {
        // Japanese in a 552 px row (the prototype's, its taller kanji title with larger text) and a wide Space pill: 56 kana in six rows
        // would need 62 px keys beside the field, so they keep their 71 px and scroll, three whole rows and a peek shown, the pills under them
        val fit = LetterPicker.fit(56, 552f, 3.4f * 28f * 1.3f + 2f * LetterPicker.WIDE_PADDING)
        assertEquals(LetterPicker.Mode.SCROLL, fit.mode)
        assertEquals(71, fit.key)
        assertEquals(3, fit.visible)
        assertTrue(LetterPicker.columnHeight(6, 71) - 6 * (71 + LetterPicker.GAP) + LetterPicker.GAP + fit.keysHeight <= 552f)
    }

    @Test
    fun theResultsGoUnderThePickerWhereTheirColumnWouldCutThem() {
        val margin = SettingsLayout.TITLE_X
        // The Odin's 16:9 at 100 % (and the Steam Deck's 16:10 at 100 %) keep today's columns, whatever the language's longest name
        assertEquals(730f, LetterPicker.RESULTS_REFERENCE, 0f)
        assertTrue(LetterPicker.beside(1920f, margin, 900f))
        // The Steam Deck at 120 % (a 1600 px stage): a 410 px column would cut "Video resolution" and wrap its place
        assertFalse(LetterPicker.beside(1600f, margin, 230f))
        // A stage a little narrower than the Odin's keeps them beside while every name fits its row
        assertTrue(LetterPicker.beside(1800f, margin, 600f - LetterPicker.RESULT_CHROME))
        assertFalse(LetterPicker.beside(1800f, margin, 640f - LetterPicker.RESULT_CHROME))
    }
}
