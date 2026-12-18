package com.limelight.shell.screens

import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The settings header row's tabs keep their labels (owner, 2026-12-18): a phone in landscape scrolled icons it did not need. Icons alone
 * only where even a scrolling row would show fewer than three labelled tabs, the 4 in 4:3 handheld in the longest languages.
 */
class SettingsHeaderFitTest {
    /** The title ("Settings", Unbounded SemiBold) and the eight tabs' labels (Figtree SemiBold) in em, from the bundled fonts at weight 600 (fontTools). */
    private class Language(val name: String, val title: Float, val tabs: List<Float>)

    private val languages = listOf(
        Language("en", 5.365f, listOf(3.303f, 3.324f, 2.687f, 3.907f, 5.515f, 3.226f, 3.599f, 2.83f)),
        Language("cs", 6.486f, listOf(3.303f, 2.744f, 2.259f, 4.009f, 3.137f, 2.691f, 3.62f, 4.467f)),
        Language("de", 8.388f, listOf(3.303f, 3.693f, 2.687f, 4.754f, 3.121f, 2.76f, 3.129f, 2.211f)),
        Language("fr", 5.761f, listOf(3.303f, 4.497f, 2.687f, 5.727f, 4.991f, 4.567f, 4.284f, 4.127f)),
        Language("pt-BR", 9.301f, listOf(3.303f, 1.883f, 2.687f, 4.458f, 4.619f, 2.834f, 5.537f, 2.696f)),
        Language("uk", 9.816f, listOf(2.55f, 2.55f, 2.04f, 4.59f, 3.06f, 5.1f, 4.08f, 6.872f)),
    )

    private fun stage(width: Float, height: Float, compact: Boolean) =
        StageMetrics(dpPerPx = .43f, stageWidth = width, stageHeight = height, shape = if (compact) StageShape.COMPACT else StageShape.STANDARD)

    private fun collapses(stage: StageMetrics, language: Language): Boolean {
        val widths = language.tabs.map { SettingsHeaderLayout.tabWidth(stage, it * SettingsLayout.TAB_LABEL, icon = true, badge = 0) }
        val room = SettingsHeaderLayout.tabsRoom(stage, language.title * SettingsHeaderLayout.TITLE_SIZE, SettingsLayout.searchSize(stage))
        return SettingsHeaderLayout.collapses(room, widths)
    }

    @Test fun phonesAndTheOdinKeepEveryLabel() {
        // The Odin, a phone in landscape (about 1800 x 830), 21:9: every language
        val stages = listOf(stage(1920f, 1080f, false), stage(1800f, 830f, true), stage(2520f, 1080f, false))
        for (s in stages) for (language in languages) assertFalse("${s.stageWidth}x${s.stageHeight} ${language.name}", collapses(s, language))
        // The Thor's lower screen (about 4 in): English and Czech
        for (language in languages.take(2)) assertFalse("Thor ${language.name}", collapses(stage(1099f, 957f, true), language))
    }

    @Test fun onlyARoomForFewerThanThreeTabsShowsIcons() {
        // The 4 in 4:3 handheld (1080 x 810): English keeps its labels, the longest title and labels (Ukrainian) leave room for fewer than three
        val small = stage(1080f, 810f, true)
        assertFalse(collapses(small, languages.first()))
        assertTrue(collapses(small, languages.last()))
        // The rule itself: three average tabs fit, or the row collapses; three tabs or fewer never collapse
        assertFalse(SettingsHeaderLayout.collapses(600f, List(8) { 200f }))
        assertTrue(SettingsHeaderLayout.collapses(599f, List(8) { 200f }))
        assertFalse(SettingsHeaderLayout.collapses(100f, List(3) { 200f }))
    }
}
