package com.limelight.shell.screens

import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The per-game header (the eyebrow over the game's name) at the interface sizes 100 to 130 %: it used to keep a fixed 92 / 88 px, so the
 * name's marquee clipped its descenders on the Thor at 120 % and on 16:9 at 130 % (Fable's responsive audit, P1 #7).
 */
class GameSettingsHeaderTest {
    private val scales = listOf(1f, 1.1f, 1.2f, 1.3f)

    /** Line heights from the bundled fonts' hhea (fontTools): Figtree 1.20 em, Unbounded's ascender + descender 1.24 em. */
    private val figtreeLine = 1.2f
    private val unboundedInk = 1.24f

    private val shapes = listOf(
        1920f to 1080f to StageShape.STANDARD, 1920f to 1200f to StageShape.TALL, 2520f to 1080f to StageShape.WIDE,
        1098.6f to 956.8f to StageShape.COMPACT, 1190.7f to 893f to StageShape.COMPACT, 1107.6f to 830.7f to StageShape.COMPACT,
        1082.5f to 721.6f to StageShape.COMPACT, 1050.6f to 1050.6f to StageShape.COMPACT,
    )

    private fun stages() = shapes.flatMap { (size, shape) -> scales.map { scale ->
        "${size.first.toInt()}x${size.second.toInt()} $shape" to StageMetrics(dpPerPx = .43f, textScale = scale, stageWidth = size.first, stageHeight = size.second, shape = shape)
    } }

    /** The per-game header holds its eyebrow and the game's name (their scaled lines), so MarqueeText's clip never cuts a "g" or "y". */
    @Test fun thePerGameHeaderHoldsItsScaledLines() {
        for ((name, stage) in stages()) {
            val scale = stage.textScale
            val id = "$name $scale"
            val nameBox = GameSettingsLayout.headHeight(stage) - 16f * scale * figtreeLine - 4f
            assertTrue("$id: the name gets $nameBox px", nameBox >= 46f * scale * maxOf(1.35f, unboundedInk) - .01f)
        }
    }

    /** At 100 % nothing moves; at any size the tabs, the list and the panel keep their distances under the header, and the banner holds it. */
    @Test fun thePerGameHeaderGrowsWithoutMovingItsGaps() {
        for ((name, stage) in stages()) {
            val scale = stage.textScale
            val id = "$name $scale"
            val head = GameSettingsLayout.headTop(stage)
            val headHeight = GameSettingsLayout.headHeight(stage)
            if (stage.shape == StageShape.COMPACT) {
                if (scale == 1f) assertEquals(id, GameSettingsLayout.COMPACT_HEAD_HEIGHT, headHeight, 0f)
                assertEquals(id, head + headHeight, GameSettingsLayout.listTop(stage), .01f)
                assertTrue(id, GameSettingsLayout.bannerHeight(stage) - head - headHeight >= GameSettingsLayout.COMPACT_BANNER_BELOW_HEAD - GameSettingsLayout.COMPACT_HEAD_HEIGHT - .01f)
            } else {
                if (scale == 1f) assertEquals(id, GameSettingsLayout.HEAD_HEIGHT, headHeight, 0f)
                val under = head + headHeight
                assertEquals(id, GameSettingsLayout.HEAD_TO_TABS - GameSettingsLayout.HEAD_HEIGHT, GameSettingsLayout.tabsTop(stage) - under, .01f)
                assertEquals(id, GameSettingsLayout.HEAD_TO_LIST - GameSettingsLayout.HEAD_HEIGHT, GameSettingsLayout.listTop(stage) - under, .01f)
                assertEquals(id, GameSettingsLayout.HEAD_TO_PANEL - GameSettingsLayout.HEAD_HEIGHT, GameSettingsLayout.panelTop(stage) - under, .01f)
                assertTrue(id, GameSettingsLayout.bannerHeight(stage) >= GameSettingsLayout.tabsTop(stage) + SettingsLayout.TABS_HEIGHT)
            }
        }
    }
}
