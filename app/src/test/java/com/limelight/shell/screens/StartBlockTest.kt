package com.limelight.shell.screens

import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/DESIGN_SYSTEM.md L10: the start screens never scroll; on 16:9 both tabs fit the 64/56 area as they always did. */
class StartBlockTest {
    private val area = contentArea(1080f, 1f, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)

    @Test
    fun bothTabsFitTheContentAreaOnSixteenByNine() {
        // The PC and the PlayStation tab share the block (heading with its status line, circles, pill) and the notice's room
        for (tab in listOf("PC", "PlayStation")) {
            assertTrue(tab, StartBlock.fits(area))
            val top = StartBlock.top(area)
            assertTrue("$tab top $top", top >= area.top - .5f)
            assertTrue("$tab notice", top + StartBlock.REFERENCE_HEIGHT + StartBlock.NOTICE_ROOM <= area.stageHeight - area.bottom + .5f)
        }
    }

    @Test
    fun aTwoLineCircleLabelIsCountedInTheBlock() {
        // The measured block at interface size 1, one label line; every further line adds one scaled 31.2 px line (Fable's audit:
        // a full-size label wraps to two lines, "Spárovat nové PC" at 120 %)
        assertEquals(StartBlock.REFERENCE_HEIGHT, StartBlock.height(1f), .001f)
        assertEquals(StartBlock.LABEL_LINE * 1.2f, StartBlock.height(1.2f, 2) - StartBlock.height(1.2f, 1), .001f)
        // The audit's growth with the interface size: about 503.6 + 170.2 × the size (707.8 at 120 %)
        assertEquals(707.8f, StartBlock.height(1.2f), .5f)
        // A second label line at 16:9 and 100 % no longer fits: the L10 variant chain (an approved prototype) has to take over there
        assertTrue(StartBlock.fits(area, StartBlock.height(1f)))
        assertTrue(!StartBlock.fits(area, StartBlock.height(1f, 2)))
    }

    private fun stage(widthPx: Float, heightPx: Float, dpi: Float, textScale: Float): StageMetrics {
        val plan = StagePlanner.plan(widthPx / (dpi / 160f), heightPx / (dpi / 160f))
        return StageMetrics(plan.dpPerPx, textScale, plan.stageWidth, plan.stageHeight, plan.shape)
    }

    /** The compact stages of the audit: Thor's lower screen, the DS-style screens, the Retroid Mini, the Pocket Micro, 1:1, 4:3 at 369 dpi. */
    private fun compactStages(s: Float) = listOf(
        "thor bottom" to stage(1240f, 1080f, 420f, s), "dds bottom" to stage(960f, 720f, 300f, s), "dds top" to stage(1200f, 720f, 300f, s),
        "retroid mini" to stage(1280f, 960f, 430f, s), "micro" to stage(960f, 640f, 330f, s), "1:1" to stage(720f, 720f, 255f, s),
        "4:3" to stage(1440f, 1080f, 369f, s),
    )

    @Test
    fun theCompactColumnStartsUnderTheModeSwitch() {
        // The PC | PlayStation switch stands where the settings' tab row does; the column started 24 px under the area's top, so the
        // heading lay under the switch (Fable's audit)
        for (s in listOf(1f, 1.2f, 1.3f)) for ((name, stage) in compactStages(s)) {
            assertTrue(name, stage.shape == StageShape.COMPACT)
            val area = SettingsLayout.area(stage)
            val switchBottom = SettingsLayout.tabsY(stage) + SettingsLayout.TABS_HEIGHT
            assertTrue("$name at $s", area.top + StartBlock.compactInset(stage) >= switchBottom - .001f)
        }
    }

    @Test
    fun theCompactColumnHoldsTheNoticeUnderThePill() {
        // The scrolling column only shows what its children report: the notice 48 under a 76 px pill must be part of the pill's height,
        // else the viewport cuts it away; a standard stage keeps it hanging in NOTICE_ROOM
        val notice = 51
        assertEquals(76 + 48 + notice, StartBlock.pillExtent(76, notice, 48, compact = true))
        assertEquals(76, StartBlock.pillExtent(76, notice, 48, compact = false))
    }

    @Test
    fun theSixteenByNineBlockIsCentredWithItsNoticeInTheArea() {
        // The measured 790 px block (heading to notice) in the 792 px area: a pixel of air above the heading and under the notice
        val air = StartBlock.top(area) - area.top
        assertEquals(area.height - StartBlock.REFERENCE_HEIGHT - StartBlock.NOTICE_ROOM, 2f * air, .001f)
        assertTrue("air $air", air >= 0f)
    }
}
