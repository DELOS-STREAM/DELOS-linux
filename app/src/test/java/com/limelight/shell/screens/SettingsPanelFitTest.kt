package com.limelight.shell.screens

import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The description panel beside a list (Settings, PlayStation settings, per-game settings; 16:9's 520 px panel and a compact stage's BESIDE
 * column), on every shape at every interface size.
 *
 * The panel's help used to get what the disc, the benchmark's result, the name, the source box, the legend and the autosave note left over:
 * 0 px or less for whole groups of rows with text at 120 % (Fable's responsive audit, P1 #3 and #8). Now only the disc is pinned and
 * everything else scrolls as one area, so what the panel shows at rest no longer depends on the language's text widths: the area is checked
 * against the lines it has to show.
 */
class SettingsPanelFitTest {
    /** Line heights from the bundled fonts' hhea (fontTools): Unbounded's ascender + descender 1.24 em. */
    private val unboundedInk = 1.24f

    @Test fun `the disc gives the help its overflow before the help scrolls, never under its floor`() {
        // The Retroid Pocket Mini's BESIDE panel (compactScale .75): the full disc while the help fits
        assertEquals(90f, SettingsPanelLayout.disc(90f, -12f), 0f)
        assertEquals(90f, SettingsPanelLayout.disc(90f, 0f), 0f)
        // Smaller by exactly what overflows, so nothing scrolls
        assertEquals(70f, SettingsPanelLayout.disc(90f, 20f), 0f)
        // Never under 56: what is left scrolls ("Aspect ratio" overflowed by 47 px there)
        assertEquals(SettingsPanelLayout.DISC_MIN, SettingsPanelLayout.disc(90f, 47f), 0f)
        assertEquals(SettingsPanelLayout.DISC_MIN, SettingsPanelLayout.disc(120f, 400f), 0f)
        // A disc already under the floor (a tiny stage) keeps its size instead of growing
        assertEquals(50f, SettingsPanelLayout.disc(50f, 30f), 0f)
    }

    private val wide = listOf(TestPanels.ODIN, TestPanels.SIXTEEN_TEN, TestPanel("21:9", 2520f, 1080f, 369f))
    private val compact = TestPanels.SMALL + TestPanel("DDS bottom", 960f, 720f, 300f) + TestPanel("DDS top", 1200f, 720f, 300f)

    /** Each screen's panel height where it stands beside its list (null: the compact dock instead), as the screens place it. */
    private fun panels(stage: StageMetrics): Map<String, Float?> {
        val bottom = SettingsLayout.bottom(stage)
        val listTop = SettingsLayout.listTop(stage)
        val gameTop = GameSettingsLayout.listTop(stage)
        fun beside(rowsTop: Float) = stage.shape != StageShape.COMPACT || SettingsFit.variant(stage, rowsTop) == SettingsFit.Variant.BESIDE
        return mapOf(
            "settings" to (stage.stageHeight - listTop - bottom).takeIf { beside(listTop + 14f + SettingsLayout.SECTION_HEADING) },
            "playstation" to (stage.stageHeight - listTop - bottom).takeIf { beside(listTop + 14f) },
            "game" to (stage.stageHeight - (if (stage.shape == StageShape.COMPACT) gameTop else GameSettingsLayout.panelTop(stage)) - bottom)
                .takeIf { beside(gameTop + GameSettingsLayout.COMPACT_LIST_INNER_TOP) },
        )
    }

    /** At rest the scrolling area shows the name's first line and the first line of help under it, on every shape and size. */
    @Test fun theNameAndTheHelpShowUnderTheDisc() {
        var checked = 0
        for (panel in wide + compact) for (size in TestPanels.SIZES) {
            val stage = panel.metrics(size)
            panels(stage).forEach { (screen, height) ->
                if (height == null) return@forEach
                val id = "$panel $screen $size (${stage.stageWidth}x${stage.stageHeight} ${stage.shape})"
                val area = SettingsPanelLayout.scrollHeight(stage, height)
                val name = 8f + 30f * unboundedInk
                // The panel's help is 24 px at a line height of 1.45
                val firstHelpLine = SettingsPanelLayout.GAP + SettingsPanelLayout.HELP_TOP + 24f * 1.45f
                assertTrue("$id: a $area px area for ${name + firstHelpLine}", area >= name + firstHelpLine)
                checked++
            }
        }
        assertTrue("panels checked: $checked", checked > 50)
    }

    /**
     * The wide panel keeps most of the approved room for its help under one line of name: at least two thirds of the 16:9 panel's at the
     * Automatic size, on every wide shape at every size that keeps the stage wide. The baseline is the approved 16:9 panel, not each shape's
     * own Automatic one: under the interface scale a larger scale is a smaller stage, so a shape's own Automatic panel is no fixed baseline
     * (16:10 at 120 % is 1000 px high against its 1200, and loses those 200 px of help however the panel is laid out).
     */
    @Test fun theWidePanelKeepsMostOfItsRoomAtEverySize() {
        val odin = TestPanels.ODIN.metrics()
        val at100 = panels(odin).mapValues { SettingsPanelLayout.scrollHeight(odin, it.value!!) }
        for (panel in wide) {
            for (size in TestPanels.SIZES) {
                val stage = panel.metrics(size)
                if (stage.shape == StageShape.COMPACT) continue
                panels(stage).forEach { (screen, height) ->
                    val area = SettingsPanelLayout.scrollHeight(stage, height!!)
                    assertTrue("$panel $screen $size: $area of ${at100.getValue(screen)}", area >= at100.getValue(screen) * 2f / 3f)
                }
            }
        }
    }
}
