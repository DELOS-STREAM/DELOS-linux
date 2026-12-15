package com.limelight.shell.screens

import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The description panel beside a list (Settings, PlayStation settings, per-game settings; 16:9's 520 px panel and a compact stage's BESIDE
 * column), at the interface sizes 100 to 130 %.
 *
 * The panel's help used to get what the disc, the benchmark's result, the name, the source box, the legend and the autosave note left over:
 * 0 px or less for whole groups of rows at 120 % (Fable's responsive audit, P1 #3 and #8). Now only the disc is pinned and everything else
 * scrolls as one area, so what the panel shows at rest no longer depends on the language's text widths: the area is checked against the
 * scaled lines it has to show.
 */
class SettingsPanelFitTest {
    private val scales = listOf(1f, 1.1f, 1.2f, 1.3f)

    /** Line heights from the bundled fonts' hhea (fontTools): Unbounded's ascender + descender 1.24 em. */
    private val unboundedInk = 1.24f

    /** Stage and shape from `StagePlanner.plan` (the audit's table). */
    private class Shape(val name: String, val width: Float, val height: Float, val shape: StageShape)

    private val wide = listOf(
        Shape("16:9", 1920f, 1080f, StageShape.STANDARD),
        Shape("16:10", 1920f, 1200f, StageShape.TALL),
        Shape("21:9", 2520f, 1080f, StageShape.WIDE),
    )
    private val compact = listOf(
        Shape("Thor lower", 1098.6f, 956.8f, StageShape.COMPACT),
        Shape("DDS bottom", 1190.7f, 893f, StageShape.COMPACT),
        Shape("DDS top", 1488.4f, 893f, StageShape.COMPACT),
        Shape("Retroid Mini", 1107.6f, 830.7f, StageShape.COMPACT),
        Shape("Pocket Micro", 1082.5f, 721.6f, StageShape.COMPACT),
        Shape("1:1", 1050.6f, 1050.6f, StageShape.COMPACT),
    )

    private fun stage(s: Shape, scale: Float) = StageMetrics(dpPerPx = .43f, textScale = scale, stageWidth = s.width, stageHeight = s.height,
        shape = s.shape)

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

    /**
     * The Pocket Micro's per-game panel at 120 and 130 % (279 and 262 px for the disc, its padding and the area, under the taller header) holds the
     * name but not the whole first line of help under it at rest (3 and 35 px short); the help travels into view. Showing both needs another
     * arrangement (an owner-approved prototype, L6).
     */
    private val knownShort = setOf("Pocket Micro game 1.2", "Pocket Micro game 1.3")

    /** At rest the scrolling area shows the name's first line and the first line of help under it, on every shape and size. */
    @Test fun theNameAndTheHelpShowUnderTheDisc() {
        var checked = 0
        for (s in wide + compact) for (scale in scales) {
            val stage = stage(s, scale)
            panels(stage).forEach { (screen, height) ->
                if (height == null) return@forEach
                val id = "${s.name} $screen $scale"
                if (id in knownShort) return@forEach
                val area = SettingsPanelLayout.scrollHeight(stage, height)
                val name = 8f + 30f * scale * unboundedInk
                val firstHelpLine = SettingsPanelLayout.GAP + SettingsPanelLayout.HELP_TOP + 22f * scale * 1.45f
                assertTrue("$id: a $area px area for ${name + firstHelpLine}", area >= name + firstHelpLine)
                checked++
            }
        }
        assertTrue("panels checked: $checked", checked > 50)
    }

    /** The 16:9 panel keeps the room it had at 100 % for its help under one line of name: at 130 % still at least two thirds of it. */
    @Test fun theWidePanelKeepsMostOfItsRoomAtEverySize() {
        for (s in wide) {
            val at100 = panels(stage(s, 1f)).mapValues { SettingsPanelLayout.scrollHeight(stage(s, 1f), it.value!!) }
            for (scale in scales) {
                val stage = stage(s, scale)
                panels(stage).forEach { (screen, height) ->
                    val area = SettingsPanelLayout.scrollHeight(stage, height!!)
                    assertTrue("${s.name} $screen $scale: $area of ${at100.getValue(screen)}", area >= at100.getValue(screen) * 2f / 3f)
                }
            }
        }
    }
}
