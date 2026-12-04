// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.input.GuideTapHold
import com.limelight.shell.platform.ShellKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PadMenuButtonsTest {
    private var now = 0L
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()
    private var menus = 0
    private var taskViews = 0
    private var changes = 0
    private val buttons = PadMenuButtons(
        clock = { now },
        schedule = { delay, action ->
            val timer = now + delay to action
            timers += timer
            { timers.remove(timer) }
        },
        openMenu = { menus++ },
        taskView = { taskViews++ },
        changed = { changes++ },
    )

    private fun advance(ms: Long) {
        now += ms
        timers.filter { it.first <= now }.forEach { timers.remove(it); it.second() }
    }

    private fun key(code: Int, down: Boolean, pad: Int = 0, windowsBack: Boolean = false, canceled: Boolean = false) =
        buttons.onKey(code, down, 0, canceled, pad, windowsBack)

    @Test fun aBackTapOpensTheMenuAndNothingReachesThePc() {
        assertTrue(key(ShellKeys.KEYCODE_BUTTON_SELECT, true))
        advance(GuideTapHold.HOLD_MS - 1L)
        assertTrue(key(ShellKeys.KEYCODE_BUTTON_SELECT, false))
        assertEquals(1, menus)
        assertFalse(buttons.backDown)
        assertFalse(buttons.guideDown)
        assertEquals(0, changes)
    }

    @Test fun aBackHoldIsBackOnThePcFromTheHoldTimeUntilRelease() {
        key(ShellKeys.KEYCODE_BUTTON_SELECT, true, pad = 3)
        advance(GuideTapHold.HOLD_MS - 1L)
        assertFalse(buttons.backDown)
        advance(1)
        assertTrue(buttons.backDown)
        assertEquals(3, buttons.backPad)
        assertFalse(buttons.guideDown)
        key(ShellKeys.KEYCODE_BUTTON_SELECT, false, pad = 3)
        assertFalse(buttons.backDown)
        assertEquals(0, menus)
        assertEquals(2, changes)
    }

    @Test fun guideKeepsItsOwnTapHoldBesideBack() {
        key(ShellKeys.KEYCODE_BUTTON_MODE, true, pad = 1)
        advance(GuideTapHold.HOLD_MS.toLong())
        assertTrue(buttons.guideDown)
        assertEquals(1, buttons.guidePad)
        // Back tapped meanwhile is its own press: the menu, Guide stays down
        key(ShellKeys.KEYCODE_BUTTON_SELECT, true, pad = 2)
        key(ShellKeys.KEYCODE_BUTTON_SELECT, false, pad = 2)
        assertEquals(1, menus)
        assertTrue(buttons.guideDown)
        key(ShellKeys.KEYCODE_BUTTON_MODE, false, pad = 1)
        assertFalse(buttons.guideDown)
        // A Guide tap opens the menu too
        key(ShellKeys.KEYCODE_BUTTON_MODE, true)
        key(ShellKeys.KEYCODE_BUTTON_MODE, false)
        assertEquals(2, menus)
    }

    @Test fun windowsBackModeTapsGuideAndHoldsTaskView() {
        key(ShellKeys.KEYCODE_BUTTON_SELECT, true, pad = 4, windowsBack = true)
        key(ShellKeys.KEYCODE_BUTTON_SELECT, false, pad = 4, windowsBack = true)
        assertEquals(0, menus)
        assertTrue(buttons.guideDown)
        assertEquals(4, buttons.guidePad)
        advance(PadMenuButtons.GUIDE_TAP_PULSE_MS.toLong())
        assertFalse(buttons.guideDown)

        key(ShellKeys.KEYCODE_BUTTON_SELECT, true, windowsBack = true)
        advance(GuideTapHold.WINDOWS_HOLD_MS.toLong())
        assertEquals(1, taskViews)
        key(ShellKeys.KEYCODE_BUTTON_SELECT, false, windowsBack = true)
        assertEquals(0, menus)
        assertFalse(buttons.backDown)
    }

    @Test fun aCanceledOrResetPressLetsGoWithoutTheMenu() {
        key(ShellKeys.KEYCODE_BUTTON_SELECT, true)
        advance(GuideTapHold.HOLD_MS.toLong())
        assertTrue(buttons.reset())
        assertFalse(buttons.backDown)
        key(ShellKeys.KEYCODE_BUTTON_SELECT, false)
        key(ShellKeys.KEYCODE_BUTTON_MODE, true)
        key(ShellKeys.KEYCODE_BUTTON_MODE, false, canceled = true)
        assertEquals(0, menus)
        assertTrue(timers.isEmpty())
    }

    @Test fun otherButtonsAreNotTaken() {
        assertFalse(key(ShellKeys.KEYCODE_BUTTON_A, true))
        assertFalse(key(ShellKeys.KEYCODE_BUTTON_START, true))
    }
}
