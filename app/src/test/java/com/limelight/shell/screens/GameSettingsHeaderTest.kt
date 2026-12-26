package com.limelight.shell.screens

import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The per-game header row (the eyebrow over the game's name, the tabs and Reset all) on every shape at every interface size: a fixed
 * height once clipped the name's descenders (Fable's responsive audit, P1 #7).
 */
class GameSettingsHeaderTest {
    /** Line heights from the bundled fonts' hhea (fontTools): Figtree 1.20 em, Unbounded's ascender + descender 1.24 em. */
    private val figtreeLine = 1.2f
    private val unboundedInk = 1.24f

    private val panels = TestPanels.ALL + TestPanel("21:9", 2520f, 1080f, 369f) + TestPanel("RG DDS bottom", 960f, 720f, 300f)

    private fun stages() = panels.flatMap { panel -> TestPanels.SIZES.map { size -> panel.metrics(size).let { "$panel at $size (${it.stageWidth}x${it.stageHeight} ${it.shape})" to it } } }

    /** The header row holds its eyebrow and the game's name (their lines), so MarqueeText's clip never cuts a "g" or "y". */
    @Test fun thePerGameHeaderHoldsItsLines() {
        for ((id, stage) in stages() + ("tv" to TestPanels.tv())) {
            val nameBox = GameSettingsLayout.headHeight(stage) - stage.textPx(16f) * figtreeLine - 4f
            assertTrue("$id: the name gets $nameBox px", nameBox >= GameSettingsLayout.NAME_SIZE * maxOf(1.35f, unboundedInk) - .01f)
        }
    }

    /** The list and the panel keep the global settings' distances under the header row, and the banner holds the row. */
    @Test fun thePerGameHeaderKeepsTheSettingsGaps() {
        for ((id, stage) in stages()) {
            val under = GameSettingsLayout.headTop(stage) + GameSettingsLayout.headHeight(stage)
            val firstRow = GameSettingsLayout.listTop(stage) + if (stage.shape == StageShape.COMPACT) GameSettingsLayout.COMPACT_LIST_INNER_TOP else GameSettingsLayout.LIST_INNER_TOP
            val settingsRow = SettingsLayout.listTop(stage) + 14f
            assertEquals(id, settingsRow - SettingsLayout.top(stage) - SettingsLayout.TABS_HEIGHT, firstRow - under, 2.01f)
            if (stage.shape != StageShape.COMPACT) {
                // Lower only by what the title block is taller than the tab row (a small interface size, whose eyebrow has the smallest text's size)
                val taller = GameSettingsLayout.headHeight(stage) - SettingsLayout.TABS_HEIGHT
                assertTrue("$id: $taller", taller in 0f..6f)
                assertEquals(id, SettingsLayout.listTop(stage) + taller, GameSettingsLayout.panelTop(stage), .01f)
            }
            assertTrue(id, GameSettingsLayout.bannerHeight(stage) >= under)
        }
    }
}
