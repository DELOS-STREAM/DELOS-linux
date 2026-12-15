package com.limelight.shell.screens

import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The settings search's letter picker on non-compact stages (Fable's audit P1 #4; owner, 2026-12-15, prototype `build/audit-protos/search`,
 * "B, then C"): more than four rows of keys used to push the Space / Delete / Clear pills out of the column. Today's picker stays while it
 * fits, then Delete and Clear go beside the field and the keys shrink to the 64 px target, then the keys scroll in their box.
 */
class LetterPickerFitTest {
    private fun stage(widthPx: Float, heightPx: Float, dpi: Float, textScale: Float): StageMetrics {
        val plan = StagePlanner.plan(widthPx / (dpi / 160f), heightPx / (dpi / 160f))
        return StageMetrics(plan.dpPerPx, textScale, plan.stageWidth, plan.stageHeight, plan.shape)
    }

    /**
     * The height the picker's row has: the settings' top and bottom limits less the title (Unbounded 46, line 1.24), its 14 px, the hint
     * (Figtree 22, line 1.2) and the 32 px under it. 16:9 at 100 / 120 / 130 %: 651 / 601 / 575 (the audit's numbers).
     */
    private fun rowHeight(stage: StageMetrics): Float {
        val s = stage.textScale
        return stage.stageHeight - SettingsLayout.top(stage) - SettingsLayout.bottom(stage) - 46f * 1.24f * s - 14f - 22f * 1.2f * s - 32f
    }

    private val shapes = listOf(
        "16:9" to stage(1920f, 1080f, 320f, 1f), "3:2" to stage(2160f, 1440f, 492f, 1f), "16:10" to stage(1920f, 1200f, 320f, 1f),
        "20:9" to stage(2400f, 1080f, 360f, 1f),
    )
    private fun at(shape: StageMetrics, s: Float) = StageMetrics(shape.dpPerPx, s, shape.stageWidth, shape.stageHeight, shape.shape)

    /** The alphabets' key counts and Space's word in em (Figtree SemiBold; the Cyrillic and kana words are estimates, no glyphs in it). */
    private val languages = listOf("en" to (36 to 2.825f), "de" to (36 to 5.502f), "cs" to (51 to 3.324f), "uk" to (43 to 3.4f), "ko" to (50 to 3.4f), "ja" to (56 to 3.4f))

    private fun fit(keys: Int, space: Float, stage: StageMetrics): LetterPicker.Fit =
        LetterPicker.fit(keys, rowHeight(stage), space * 28f * stage.textScale + 2f * LetterPicker.WIDE_PADDING)

    @Test
    fun theRowHeightIsTheAuditsOnSixteenByNine() {
        val sixteen = shapes.toMap().getValue("16:9")
        assertEquals(651f, rowHeight(at(sixteen, 1f)), 1.5f)
        assertEquals(601f, rowHeight(at(sixteen, 1.2f)), 1.5f)
        assertEquals(575f, rowHeight(at(sixteen, 1.3f)), 1.5f)
    }

    @Test
    fun fourRowsOfKeysKeepTodaysPicker() {
        // English and German (36 keys, four rows) look as they always did on every full-size shape and size
        for ((name, shape) in shapes) for (s in listOf(1f, 1.2f, 1.3f)) for (lang in listOf("en", "de")) {
            val (keys, space) = languages.toMap().getValue(lang)
            assertEquals("$lang $name $s", LetterPicker.Mode.TODAY, fit(keys, space, at(shape, s)).mode)
        }
    }

    @Test
    fun czechKeepsEveryKeyOnScreenWithKeysOfAtLeastTheTarget() {
        // Czech on 16:9: 74 / 70 / 66 px keys beside-the-field layout (the prototype's numbers), all six rows shown
        val sixteen = shapes.toMap().getValue("16:9")
        val keys = listOf(1f, 1.2f, 1.3f).map { s -> fit(51, 3.324f, at(sixteen, s)) }
        assertTrue(keys.toString(), keys.all { it.mode == LetterPicker.Mode.BESIDE })
        assertEquals(listOf(74, 70, 66), keys.map { it.key })
    }

    @Test
    fun everyLayoutFitsItsRow() {
        // The pills (or the keys beside the field) never reach the hint bar's gap again, and a key is never under 64 px
        for ((name, shape) in shapes) for (s in listOf(1f, 1.2f, 1.3f)) for ((lang, ks) in languages) {
            val (keys, space) = ks
            val stage = at(shape, s)
            val fit = fit(keys, space, stage)
            val height = rowHeight(stage)
            val need = when (fit.mode) {
                LetterPicker.Mode.TODAY -> LetterPicker.columnHeight(fit.rows, fit.key)
                LetterPicker.Mode.BESIDE -> 84f + LetterPicker.FIELD_TO_KEYS.rest + LetterPicker.FIELD_BREATH + fit.keysHeight
                LetterPicker.Mode.SCROLL -> LetterPicker.columnHeight(fit.rows, fit.key) - fit.rows * (fit.key + LetterPicker.GAP) + LetterPicker.GAP + fit.keysHeight
            }
            assertTrue("$lang $name $s ${fit.mode}: $need of $height", need <= height + .5f)
            assertTrue("$lang $name $s", fit.key >= LetterPicker.MIN_KEY)
            if (fit.mode == LetterPicker.Mode.SCROLL) assertTrue("$lang $name $s: ${fit.visible} rows", fit.visible >= 3)
        }
    }

    @Test
    fun keysThatWouldShrinkUnderTheTargetScrollInstead() {
        // Japanese at 130 % with its taller kanji title (the prototype's 552 px row): 56 kana in six rows would need 62 px keys beside the
        // field, so they keep their 71 px and scroll, three whole rows and a peek shown, the pills under them
        val fit = LetterPicker.fit(56, 552f, 3.4f * 28f * 1.3f + 2f * LetterPicker.WIDE_PADDING)
        assertEquals(LetterPicker.Mode.SCROLL, fit.mode)
        assertEquals(71, fit.key)
        assertEquals(3, fit.visible)
        assertTrue(LetterPicker.columnHeight(6, 71) - 6 * (71 + LetterPicker.GAP) + LetterPicker.GAP + fit.keysHeight <= 552f)
    }
}
