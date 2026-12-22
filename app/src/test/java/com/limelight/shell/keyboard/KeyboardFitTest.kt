package com.limelight.shell.keyboard

import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.StagePlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min

/**
 * Which arrangement the Full keyboard takes on each stage shape (layout prototype `layout-protos2/b/p4-keyboard.html`, variant C). Windows
 * are in dp as the devices report them; the shell's stage of the Thor's lower screen is 1099 × 957 and of the 1:1 handheld 1116 × 1116.
 * Legends are measured as Figtree SemiBold is wide on average (0.6 em, the Hide label 0.75 em), [scale] times as wide.
 */
class KeyboardFitTest {
    private fun measure(scale: Float = 1f): (String, Float, Boolean) -> Float =
        { text, size, hide -> text.length * size * (if (hide) .75f else .6f) * scale }

    private fun stage(widthDp: Float, heightDp: Float, prefs: KeyboardPrefs = KeyboardPrefs(), scale: Float = 1f) =
        KeyboardFit.stage(widthDp, heightDp, prefs, measure(scale))

    /** The keyboard as it always was: its own stage, unfloored, and [keyboardMetrics]. */
    private fun today(widthDp: Float, heightDp: Float, prefs: KeyboardPrefs = KeyboardPrefs()): KeyboardStage {
        val dpPerPx = min(widthDp / 1920f, heightDp / 1080f)
        return KeyboardStage(dpPerPx, keyboardMetrics(widthDp / dpPerPx, prefs, dpPerPx))
    }

    private val thor = 1099f * StagePlanner.MIN_DP_PER_PX to 957f * StagePlanner.MIN_DP_PER_PX
    private val square = 1116f * StagePlanner.MIN_DP_PER_PX to 1116f * StagePlanner.MIN_DP_PER_PX

    @Test
    fun standardTallAndWideStagesKeepTheKeyboardExactlyAsItWas() {
        // The Odin 2 Portal (16:9), a 16:10 tablet, a 4:3 handheld and a 21:9 grip; a 20:9 phone at 914 × 411 dp is compact (lower than 960)
        for ((w, h) in listOf(832.5f to 468.3f, 1280f to 800f, 1024f to 768f, 1100f to 470f)) {
            val fit = stage(w, h)
            assertEquals("$w × $h", today(w, h), fit)
            assertEquals(KeyboardArrangement.SIX_ROWS, fit.metrics.arrangement)
            assertNull(fit.metrics.tracks)
        }
        // Legends do not matter there: however wide, 16:9 stays as it was
        assertEquals(today(832.5f, 468.3f), stage(832.5f, 468.3f, scale = 3f))
    }

    @Test
    fun theThorsLowerScreenAndTheSquareHandheldTakeSevenRowsOfSixteenByNineKeys() {
        for ((w, h) in listOf(thor, square)) {
            val fit = stage(w, h)
            assertEquals(StagePlanner.MIN_DP_PER_PX, fit.dpPerPx, 0f)
            assertEquals(KeyboardArrangement.SEVEN_ROWS, fit.metrics.arrangement)
            assertEquals(KeyboardFit.KEY, fit.metrics.keyHeight, 0f)
            assertEquals(25.5f, fit.metrics.fontSize, .1f)
        }
        // The bar of seven rows: 606 of the Thor's 957 (the prototype's number)
        assertEquals(606f, stage(thor.first, thor.second).metrics.barHeight, 1f)
    }

    @Test
    fun sixRowsFailOnTheThorBecauseTheFunctionRowsKeysWouldBeUnderTheTarget() {
        val body = 1099f - 2f * KeyboardMetrics.SIDE
        val legend = { key: KeyDef -> KeyboardFit.legendWidth(key, KeyboardFit.KEY * KeyboardMetrics.FONT_PER_KEY, measure()) }
        assertNull(KeyboardFit.tracks(FullKeyboardKeys.rows[0], body, legend))
        for (row in FullKeyboardKeys.sevenRows) assertNotNull(KeyboardFit.tracks(row, body, legend))
    }

    @Test
    fun inSevenRowsEveryKeyIsATargetAndEveryLegendClearsItsEdgesAtEveryLegendSize() {
        // Wider legends too (as at an interface size of 130 %): seven rows still hold them
        for (scale in listOf(1f, 1.2f, 1.3f)) for ((w, h) in listOf(thor, square)) {
            val fit = stage(w, h, scale = scale)
            assertEquals(KeyboardArrangement.SEVEN_ROWS, fit.metrics.arrangement)
            val tracks = fit.metrics.tracks!!
            fit.metrics.arrangement.rows.forEachIndexed { r, row ->
                assertEquals(fit.metrics.bodyWidth, tracks[r].sum() + KeyboardMetrics.GAP * (row.size - 1), .01f)
                row.forEachIndexed { c, key ->
                    val visible = tracks[r][c] - (if (key.marginStart) KeyboardMetrics.SEP else 0f) - (if (key.marginEnd) KeyboardMetrics.SEP else 0f)
                    val legend = KeyboardFit.legendWidth(key, fit.metrics.fontSize, measure(scale))
                    assertTrue("${key.legend} at $scale: $visible", visible >= Compact.MIN_TARGET - .01f)
                    assertTrue("${key.legend} at $scale: legend $legend in $visible", visible - legend >= 2f * KeyboardFit.LEGEND_PAD - .01f)
                }
            }
        }
    }

    @Test
    fun aKeyWhoseWeightIsUnderTheTargetGetsTheTargetAndTheOthersShareTheRest() {
        val fit = stage(thor.first, thor.second)
        val number = fit.metrics.arrangement.rows.indexOf(FullKeyboardKeys.rows[1])
        val tracks = fit.metrics.tracks!![number]
        // ~` weighs 90 of 1440: 60.8 px by weight alone, so it gets 64; the digits get the rest by weight
        assertEquals(Compact.MIN_TARGET, tracks[0], .01f)
        val rest = fit.metrics.bodyWidth - KeyboardMetrics.GAP * 13 - Compact.MIN_TARGET
        assertEquals(rest * 100f / 1350f, tracks[1], .01f)
        assertEquals(rest * 150f / 1350f, tracks.last(), .01f)
    }

    @Test
    fun aSmallSixteenByNineWindowKeepsSixRowsWhileTheyFitAndTakesSevenWhenItsLegendsDoNot() {
        // 600 × 337.5 dp: the floor makes a 1395 × 785 compact stage, where the 16:9 key's six rows still fit
        val small = stage(600f, 337.5f)
        assertEquals(StagePlanner.MIN_DP_PER_PX, small.dpPerPx, 0f)
        assertEquals(KeyboardArrangement.SIX_ROWS, small.metrics.arrangement)
        assertEquals(KeyboardFit.KEY, small.metrics.keyHeight, 0f)
        assertNotNull(small.metrics.tracks)
        // Legends twice as wide no longer fit the function row there
        assertEquals(KeyboardArrangement.SEVEN_ROWS, stage(600f, 337.5f, scale = 2f).metrics.arrangement)
    }

    @Test
    fun theCustomSizeKeepsItsOwnRuleOnEveryStage() {
        val prefs = KeyboardPrefs(autoFitDisabled = true, heightDp = 200, widthDp = 400)
        for ((w, h) in listOf(thor, square, 832.5f to 468.3f)) {
            val fit = stage(w, h, prefs)
            assertEquals(today(w, h, prefs), fit)
            assertEquals(KeyboardArrangement.SIX_ROWS, fit.metrics.arrangement)
        }
    }

    @Test
    fun legendsAreAsWideAsTheWidestTheyShowWithOrWithoutShift() {
        val keys = FullKeyboardKeys.rows.flatten()
        fun key(legend: String) = keys.single { it.legend == legend }
        val width = { text: String, size: Float, hide: Boolean -> if (hide) 1000f + text.length else text.length * size + if (text == "%") 7f else 0f }
        // 5 shows % with Shift: the wider one counts
        assertEquals(10f + 7f, KeyboardFit.legendWidth(key("5"), 10f, width), 0f)
        // Home's legend is 0.8 of the size
        assertEquals(4 * 8f, KeyboardFit.legendWidth(key("Home"), 10f, width), .001f)
        // A stacked key: its small character over the one it types
        assertEquals(10f, KeyboardFit.legendWidth(key("_-"), 10f, width), 0f)
        assertEquals(11f, KeyboardFit.legendWidth(key("\u2191"), 10f, width), .001f)
        assertEquals(0f, KeyboardFit.legendWidth(key("___"), 10f, width), 0f)
        assertEquals(1004f, KeyboardFit.legendWidth(key("Hide"), 10f, width), 0f)
    }

    // ---- Hint strip ----

    /** The strip's labels as wide as Figtree SemiBold 22 draws them: Press, Delete, Space, Shift, Cursor (two caps), Close. */
    private fun hints(vararg labels: Float) = labels.mapIndexed { i, w -> HintStripFit.Item(w, pair = i == 4, rank = listOf(0, 2, 3, 4, 5, 1)[i]) }

    private val english = hints(53.7f, 65.5f, 62.2f, 48.4f, 67.3f, 56.3f)
    private val german = hints(83.6f, 83.6f, 95.1f, 94.5f, 67.3f, 97.9f)
    private val ukrainian = hints(118.8f, 105.6f, 79.2f, 48.4f, 79.2f, 92.4f)

    @Test
    fun theStripShowsAllHintsAndTheTitleOnTheStandardKeyboard() {
        for ((hints, title) in listOf(english to 237f, german to 231f, ukrainian to 220f)) {
            val fit = HintStripFit.fit(1840f, hints, title)
            assertTrue(fit.labels.all { it })
            assertTrue(fit.title)
        }
    }

    @Test
    fun onTheThorsLowerScreenTheTitleGoesAndEveryLabelStaysInTheWidestLanguages() {
        val body = 1099f - 2f * KeyboardMetrics.SIDE
        for (hints in listOf(english, german, ukrainian)) {
            val fit = HintStripFit.fit(body, hints, 231f)
            assertTrue(fit.labels.all { it })
            assertEquals(false, fit.title)
        }
    }

    @Test
    fun aNarrowCustomKeyboardDropsTheLeastImportantLabelsAndKeepsPressAndClose() {
        val fit = HintStripFit.fit(700f, german, 231f)
        assertEquals(listOf(true, false, false, false, false, true), fit.labels)
        assertEquals(false, fit.title)
    }
}
