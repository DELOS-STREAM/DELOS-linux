package com.limelight.shell.ui

import com.limelight.shell.screens.SHOULDER_OUTSET
import com.limelight.shell.screens.TabRowLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The status bar of a full-size stage with a desktop window's buttons (DELOS for Linux's window chrome: minimise, full screen, close after
 * the clock): Home's navigation and the start screen's `PC | PlayStation` switch on the bar's line keep [StatusBarLayout.MIN_GAP] to both
 * clusters on the stage widths of a 1280 x 800 handheld from Automatic to 120 % (1920 down to 1600 stage px). At 120 % the switch, centred
 * on the stage, lay over the Wi-Fi icon (Steam Deck, 2026-12-18).
 *
 * Bar pixels as [StatusBarFitTest] measured them: the logo 40, the wordmark 175, 18 between them; Wi-Fi 30, the battery 48, "100%" 58.3
 * and the widest clock 104, [StatusBarLayout.STATUS_GAP] between them. The window buttons are three [WindowControls.BUTTON] circles 12
 * apart (WindowChrome.StatusBarButtons), one status gap after the clock. The PC pill (padding 18, dot 10, gap 10) holds a nine-letter name,
 * about 96 px of Figtree 20. The switch's visible row (L1, PC, PlayStation, R1) is 500 stage px: 400 of 1280 screen px on the Deck.
 */
class StatusBarWindowButtonsTest {
    private val c = StatusBarLayout
    private val zoom = BarZoom.DEFAULT
    private val stages = listOf(1600f, 1700f, 1800f, 1920f)

    private val windowButtons = 3 * WindowControls.BUTTON + 2 * 12f
    private val brand = 40f + 18f + 175f
    private val pcPill = 18f + 10f + 10f + 96f + 18f

    private fun statusWidth(step: StatusBarStep, buttons: Boolean = true): Float {
        val gap = if (step.tight) c.STATUS_GAP_TIGHT else c.STATUS_GAP
        val battery = 48f + if (step.percent) (if (step.tight) c.BATTERY_GAP_TIGHT else c.BATTERY_GAP) + 58.3f else 0f
        return 30f + gap + battery + gap + 104f + if (buttons) gap + windowButtons else 0f
    }

    @Test
    fun homesNavigationKeepsItsAirToTheWindowButtons() {
        val nav = c.navWidth(3, c.NAV_SIZE, c.NAV_GAP)
        val left = brand + 18f + pcPill
        for (stage in stages) {
            val width = stage / zoom
            val fit = fitStatusBar(width, c.SIDE, WindowControls.EDGE, c.MIN_GAP) { step -> StatusBarWidths(left, nav, statusWidth(step)) }
            val leftEnd = c.SIDE + left
            val rightStart = width - WindowControls.EDGE - statusWidth(fit.step)
            assertTrue("$stage fits", fit.fits)
            assertTrue("$stage left gap ${fit.navX - leftEnd}", fit.navX - leftEnd >= c.MIN_GAP - .01f)
            assertTrue("$stage right gap ${rightStart - fit.navX - nav}", rightStart - (fit.navX + nav) >= c.MIN_GAP - .01f)
        }
    }

    @Test
    fun windowButtonsOnTheLeftCountForTheBrandCluster() {
        val nav = c.navWidth(3, c.NAV_SIZE, c.NAV_GAP)
        // KDE or GNOME set to the left: the buttons, then the back button's gap, then the brand
        val left = windowButtons + c.BACK_GAP + brand + 18f + pcPill
        for (stage in stages) {
            val width = stage / zoom
            val fit = fitStatusBar(width, WindowControls.EDGE, c.SIDE, c.MIN_GAP) { step -> StatusBarWidths(left, nav, statusWidth(step, buttons = false)) }
            val leftEnd = WindowControls.EDGE + left
            val rightStart = width - c.SIDE - statusWidth(fit.step, buttons = false)
            assertTrue("$stage fits", fit.fits)
            assertTrue("$stage left gap ${fit.navX - leftEnd}", fit.navX - leftEnd >= c.MIN_GAP - .01f)
            assertTrue("$stage right gap ${rightStart - fit.navX - nav}", rightStart - (fit.navX + nav) >= c.MIN_GAP - .01f)
        }
    }

    @Test
    fun theStartSwitchStaysBetweenTheClusters() {
        val visible = 500f
        val gap = c.MIN_GAP * zoom
        for (stage in stages) {
            // The bar's edges in stage px (the bar is zoomed), as StatusBarEdges gives them to the start screen
            val leftEnd = (c.SIDE + brand) * zoom
            val rightStart = stage - (WindowControls.EDGE + statusWidth(StatusBarStep.FULL)) * zoom
            val row = TabRowLayout.between(stage, visible + 2f * SHOULDER_OUTSET, SHOULDER_OUTSET, leftEnd + gap, rightStart - gap)
            assertFalse("$stage needs no scroll", row.scrolls)
            val start = row.x + SHOULDER_OUTSET
            val end = row.x + row.width - SHOULDER_OUTSET
            assertTrue("$stage left gap ${start - leftEnd}", start - leftEnd >= gap - .01f)
            assertTrue("$stage right gap ${rightStart - end}", rightStart - end >= gap - .01f)
        }
        // Where the stage's middle leaves the air, the switch stays centred on it
        val wide = TabRowLayout.between(1920f, visible + 2f * SHOULDER_OUTSET, SHOULDER_OUTSET, (c.SIDE + brand) * zoom + gap,
            1920f - (WindowControls.EDGE + statusWidth(StatusBarStep.FULL)) * zoom - gap)
        assertEquals(960f, wide.x + wide.width / 2f, .01f)
    }

    @Test
    fun theStartSwitchStaysInTheHeaderOfACompactStage() {
        // Owner, 2026-12-18: the switch stays on the header's line on a compact stage too (phones, Thor's lower screen, 4:3), never
        // under the bar and never scrolling. Without window buttons (Android, Apple) and without the wordmark under the narrow stage:
        // the whole row where it fits, else the tab that is not selected shows its icon alone (TabPill's collapse: 5 + 18 + glyph + 18
        // + 5). Labels as Figtree SemiBold 25: "PC" 33, "PlayStation" 138; "L1" in Bold 21: 22. The PC pill is not on this bar
        val gap = c.MIN_GAP * zoom
        val full = com.limelight.shell.side.SideSwitchWidth.row(listOf(33f, 138f), 22f)
        val collapsed = full - 138f - 14f - 2f * (25f - 18f)
        for (stage in listOf(1080f, 1099f, 1191f, 1280f, 1488f, 1803f)) {
            val logo = 40f + if (stage >= Compact.NARROW_STAGE) 18f + 175f else 0f
            val room = stage - (c.SIDE + statusWidth(StatusBarStep.FULL, buttons = false)) * zoom - (c.SIDE + logo) * zoom - 2f * gap
            assertTrue("$stage: room $room, full $full, collapsed $collapsed", full <= room || collapsed <= room)
        }
        // The Odin's header holds the whole row
        val odin = 1920f - (c.SIDE + statusWidth(StatusBarStep.FULL, buttons = false)) * zoom - (c.SIDE + 40f + 18f + 175f) * zoom - 2f * gap
        assertTrue("odin room $odin, full $full", full <= odin)
    }

    @Test
    fun aSwitchWiderThanTheRoomScrollsInsideIt() {
        val left = 400f
        val right = 900f
        val row = TabRowLayout.between(1600f, 700f + 2f * SHOULDER_OUTSET, SHOULDER_OUTSET, left, right)
        assertTrue(row.scrolls)
        assertTrue(row.x + SHOULDER_OUTSET >= left - .01f)
        assertTrue(row.x + row.width - SHOULDER_OUTSET <= right + .01f)
    }
}
