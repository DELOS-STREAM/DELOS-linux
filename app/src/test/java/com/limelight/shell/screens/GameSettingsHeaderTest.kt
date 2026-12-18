package com.limelight.shell.screens

import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The per-game header (the eyebrow over the game's name) on every shape at every interface size: it used to keep a fixed 92 / 88 px, so
 * the name's marquee clipped its descenders on the Thor and on 16:9 with larger text (Fable's responsive audit, P1 #7).
 */
class GameSettingsHeaderTest {
    /** Line heights from the bundled fonts' hhea (fontTools): Figtree 1.20 em, Unbounded's ascender + descender 1.24 em. */
    private val figtreeLine = 1.2f
    private val unboundedInk = 1.24f

    private val panels = TestPanels.ALL + TestPanel("21:9", 2520f, 1080f, 369f) + TestPanel("RG DDS bottom", 960f, 720f, 300f)

    private fun stages() = panels.flatMap { panel -> TestPanels.SIZES.map { size -> panel.metrics(size).let { "$panel at $size (${it.stageWidth}x${it.stageHeight} ${it.shape})" to it } } }

    /** The per-game header holds its eyebrow and the game's name (their lines), so MarqueeText's clip never cuts a "g" or "y". */
    @Test fun thePerGameHeaderHoldsItsLines() {
        for ((id, stage) in stages()) {
            val nameBox = GameSettingsLayout.headHeight(stage) - 16f * figtreeLine - 4f
            assertTrue("$id: the name gets $nameBox px", nameBox >= 46f * maxOf(1.35f, unboundedInk) - .01f)
        }
    }

    /** The tabs, the list and the panel keep their distances under the header, and the banner holds it. */
    @Test fun thePerGameHeaderKeepsItsGaps() {
        for ((id, stage) in stages()) {
            val head = GameSettingsLayout.headTop(stage)
            val headHeight = GameSettingsLayout.headHeight(stage)
            if (stage.shape == StageShape.COMPACT) {
                assertEquals(id, maxOf(GameSettingsLayout.COMPACT_HEAD_HEIGHT, GameSettingsLayout.TITLE_HEIGHT), headHeight, 0f)
                assertEquals(id, head + headHeight, GameSettingsLayout.listTop(stage), .01f)
                assertTrue(id, GameSettingsLayout.bannerHeight(stage) - head - headHeight >= GameSettingsLayout.COMPACT_BANNER_BELOW_HEAD - GameSettingsLayout.COMPACT_HEAD_HEIGHT - .01f)
            } else {
                assertEquals(id, maxOf(GameSettingsLayout.HEAD_HEIGHT, GameSettingsLayout.TITLE_HEIGHT), headHeight, 0f)
                val under = head + headHeight
                assertEquals(id, GameSettingsLayout.HEAD_TO_TABS - GameSettingsLayout.HEAD_HEIGHT, GameSettingsLayout.tabsTop(stage) - under, .01f)
                assertEquals(id, GameSettingsLayout.HEAD_TO_LIST - GameSettingsLayout.HEAD_HEIGHT, GameSettingsLayout.listTop(stage) - under, .01f)
                assertEquals(id, GameSettingsLayout.HEAD_TO_PANEL - GameSettingsLayout.HEAD_HEIGHT, GameSettingsLayout.panelTop(stage) - under, .01f)
                assertTrue(id, GameSettingsLayout.bannerHeight(stage) >= GameSettingsLayout.tabsTop(stage) + SettingsLayout.TABS_HEIGHT)
            }
        }
    }
}
