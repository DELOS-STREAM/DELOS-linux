package com.limelight.shell

import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StagePlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What of the desktop's statistics stays over the open stream menu, where the menu's Screenshot button must keep clear of it
 * (StreamStatsPanel.android.kt menuBox, owner 2026-12-05/06): Full only in the top-left corner, the Compact notch at the top edge in
 * every corner setting, nothing while the overlay is off or has no numbers yet.
 */
class StreamStatsPanelTest {
    private val plan = StagePlanner.plan(1280f, 720f)

    private fun panel(position: StatsPosition, compact: Boolean, enabled: Boolean = true, numbers: Boolean = true) =
        StreamStatsPanel(position, compact, initiallyEnabled = enabled, arrivedAtStart = false).apply {
            onStage(plan)
            if (numbers) show(StreamStats(1920, 1080, 60f, 60f, 60f, "HEVC", false, "vaapi", null, 0f, 3, 1, 2f, 0f, -1f, -1f, -1f, -1f))
        }

    @Test
    fun fullStaysOverTheMenuOnlyInTheTopLeftCorner() {
        assertEquals(statsMenuBox(false, StageInsets(), plan.stageWidth, 1f), panel(StatsPosition.TOP_LEFT, compact = false).menuBox())
        for (position in listOf(StatsPosition.TOP_RIGHT, StatsPosition.BOTTOM_LEFT, StatsPosition.BOTTOM_RIGHT)) {
            assertNull(position.name, panel(position, compact = false).menuBox())
        }
    }

    @Test
    fun theCompactNotchStaysOverTheMenuInEveryCornerSetting() {
        for (position in StatsPosition.entries) {
            assertEquals(position.name, statsMenuBox(true, StageInsets(), plan.stageWidth, 1f), panel(position, compact = true).menuBox())
        }
    }

    @Test
    fun nothingStaysWhileTheOverlayIsOffOrHasNoNumbers() {
        assertNull(panel(StatsPosition.TOP_LEFT, compact = false, enabled = false).menuBox())
        assertNull(panel(StatsPosition.TOP_LEFT, compact = true, numbers = false).menuBox())
    }

    @Test
    fun aNewSizeFromTheMenuMovesTheButtonsBoxWithTheOverlay() {
        val stats = panel(StatsPosition.TOP_LEFT, compact = true)
        stats.setSize(115)
        assertEquals(statsMenuBox(true, StageInsets(), plan.stageWidth, 1.15f), stats.menuBox())
        // A stored value off the slider's range or step draws the nearest size the slider has
        stats.setSize(200)
        assertEquals(statsMenuBox(true, StageInsets(), plan.stageWidth, 1.2f), stats.menuBox())
    }

    @Test
    fun turningTheOverlayOffDuringTheStreamLetsTheButtonBack() {
        val stats = panel(StatsPosition.TOP_LEFT, compact = false)
        stats.setEnabled(false)
        assertNull(stats.menuBox())
    }
}
