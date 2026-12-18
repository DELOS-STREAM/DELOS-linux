package com.limelight.shell.screens

import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/DESIGN_SYSTEM.md L10: the start screens never scroll. The fit of the block on every shape (16:9 at 100 % keeping today's column,
 * its gaps tightened toward their floor) is [StartFitTest]'s; this checks where a compact stage's column starts and what it holds.
 */
class StartBlockTest {
    /** The compact panels of the audit: Thor's lower screen, the DS-style screens, the Retroid Mini, the Pocket Micro, 1:1, 4:3 at 369 dpi. */
    private val compactPanels = listOf(
        TestPanels.THOR, TestPanel("dds bottom", 960f, 720f, 300f), TestPanel("dds top", 1200f, 720f, 300f), TestPanels.RETROID_MINI,
        TestPanels.MICRO, TestPanels.SQUARE, TestPanels.FOUR_THREE,
    )

    @Test
    fun theCompactColumnStartsUnderTheModeSwitch() {
        // The PC | PlayStation switch stands where the settings' tab row does; the column started 24 px under the area's top, so the
        // heading lay under the switch (Fable's audit)
        for (panel in compactPanels) assertTrue("$panel", panel.plan().shape == StageShape.COMPACT)
        for (panel in compactPanels + TestPanels.STANDARD) for (size in TestPanels.SIZES) {
            val stage = panel.metrics(size)
            if (stage.shape != StageShape.COMPACT) continue
            val area = SettingsLayout.area(stage)
            val switchBottom = SettingsLayout.tabsY(stage) + SettingsLayout.TABS_HEIGHT
            assertTrue("$panel at $size", area.top + StartBlock.compactInset(stage) >= switchBottom - .001f)
        }
    }

    @Test
    fun theCompactColumnHoldsTheNoticeUnderThePill() {
        // The scrolling column only shows what its children report: the notice 48 under a 76 px pill must be part of the pill's height,
        // else the viewport cuts it away; a standard stage keeps it hanging in the notice's room
        val notice = 51
        assertEquals(76 + 48 + notice, StartBlock.pillExtent(76, notice, 48, compact = true))
        assertEquals(76, StartBlock.pillExtent(76, notice, 48, compact = false))
    }
}
