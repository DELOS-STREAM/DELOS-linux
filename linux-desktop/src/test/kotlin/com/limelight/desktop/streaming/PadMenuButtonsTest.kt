// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.input.GuideTapHold
import com.limelight.desktop.streaming.PadMenuButtons.Companion.QUICK_MENU_FIRST_STAGE_MS
import com.limelight.desktop.streaming.PadMenuButtons.Companion.START_DOWN_TIME_MOUSE_MODE_MS
import com.limelight.shell.platform.ShellKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PadMenuButtonsTest {
    @Test fun outsideAStreamR4IsTheStreamMenusKeyAndL4Guides() {
        // The tutorial's stream lesson on the Deck waits for R4, as a stream opens its menu with it; L4 is Guide in both
        assertEquals(ShellKeys.KEYCODE_DECK_R4, PadMenuButtons.shellKey(0))
        assertEquals(ShellKeys.KEYCODE_BUTTON_MODE, PadMenuButtons.shellKey(1))
        assertEquals(null, PadMenuButtons.shellKey(2))
        assertEquals(null, PadMenuButtons.shellKey(3))
    }

    private var now = 0L
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()
    private var menus = 0
    /** The stream menu as StreamMenu.toggle leaves it. */
    private var menuOpen = false
    private var taskViews = 0
    private val mouseToggles = mutableListOf<Int>()
    private val buttons = PadMenuButtons(
        clock = { now },
        schedule = { delay, action ->
            val timer = now + delay to action
            timers += timer
            { timers.remove(timer) }
        },
        openMenu = { menus++ },
        toggleMenu = { menuOpen = !menuOpen },
        toggleMouseEmulation = { mouseToggles += it },
        taskView = { taskViews++ },
        changed = {},
        homeOpen = { !chorded },
        homeChorded = { chorded },
    )

    /** The native bridge saw something else used with Home. */
    private var chorded = false

    private fun advance(ms: Long) {
        now += ms
        timers.filter { it.first <= now }.forEach { timers.remove(it); it.second() }
    }

    private fun key(code: Int, down: Boolean, pad: Int = 0, console: Boolean = false, homeIsGuide: Boolean = console, canceled: Boolean = false,
                    mouseEmulation: Boolean = true, repeat: Int = 0) =
        buttons.onKey(code, down, repeat, canceled, pad, console, homeIsGuide, mouseEmulation)

    // The Steam Deck's back buttons: R4 PADDLE1, L4 PADDLE2, R5 PADDLE3, L5 PADDLE4

    private fun paddle(index: Int, down: Boolean) = buttons.onPaddle(index, down, pad = 2, menuOpen = menuOpen)

    @Test fun deckR4OpensTheMenuOnPressAndASecondPressClosesIt() {
        paddle(0, true)
        assertTrue(menuOpen)
        paddle(0, false)
        assertTrue(menuOpen)
        // The open menu owns the pads, yet R4 is its own button: the second press closes it, as a Guide or shortcut press does
        paddle(0, true)
        assertFalse(menuOpen)
        paddle(0, false)
        assertFalse(menuOpen)
        assertFalse(buttons.guideDown)
    }

    @Test fun theOtherBackButtonsRestWhileTheMenuIsOpen() {
        paddle(0, true)
        paddle(0, false)
        paddle(1, true)
        paddle(2, true)
        paddle(3, true)
        assertFalse(buttons.guideDown)
        assertEquals(emptyList(), mouseToggles)
        assertEquals(0, taskViews)
        assertTrue(menuOpen)
    }

    @Test fun deckL4IsGuideOnThePcWhileHeld() {
        paddle(1, true)
        assertTrue(buttons.guideDown)
        assertEquals(2, buttons.guidePad)
        paddle(1, false)
        assertFalse(buttons.guideDown)
        assertEquals(0, menus)
        assertFalse(menuOpen)
    }

    @Test fun deckR5TogglesMouseEmulationOnPress() {
        paddle(2, true)
        paddle(2, false)
        assertEquals(listOf(2), mouseToggles)
    }

    @Test fun deckL5IsTaskView() {
        paddle(3, true)
        paddle(3, false)
        assertEquals(1, taskViews)
        assertEquals(0, menus)
        assertFalse(menuOpen)
    }

    @Test fun selectIsNeverTaken() {
        assertFalse(key(ShellKeys.KEYCODE_BUTTON_SELECT, true))
        advance(GuideTapHold.HOLD_MS.toLong())
        assertFalse(key(ShellKeys.KEYCODE_BUTTON_SELECT, false))
        assertEquals(0, menus)
        assertFalse(buttons.guideDown)
    }

    // HomeOnAPcTest and BackIsGuideTest: on a PC a tap is a short Guide pulse, a hold Task View

    @Test fun aTapIsAShortGuideAndAHoldTaskView() {
        for (button in listOf(ShellKeys.KEYCODE_BUTTON_MODE, ShellKeys.KEYCODE_BACK)) {
            taskViews = 0
            assertTrue(key(button, true, pad = 1))
            assertFalse(buttons.guideDown, "undecided")
            advance(GuideTapHold.HOLD_MS - 1L)
            key(button, false, pad = 1)
            assertTrue(buttons.guideDown)
            assertEquals(1, buttons.guidePad)
            advance(PadMenuButtons.GUIDE_TAP_PULSE_MS.toLong())
            assertFalse(buttons.guideDown)
            key(button, true)
            advance(GuideTapHold.HOLD_MS.toLong())
            assertEquals(1, taskViews)
            advance(5_000)
            key(button, false)
            assertFalse(buttons.guideDown)
            assertEquals(1, taskViews)
        }
        assertEquals(0, menus)
        assertTrue(timers.isEmpty())
    }

    @Test fun homeUsedWithSomethingElseIsNoTapAndNoHold() {
        for (held in listOf(50L, 1_000L)) {
            key(ShellKeys.KEYCODE_BUTTON_MODE, true)
            chorded = true
            advance(held)
            key(ShellKeys.KEYCODE_BUTTON_MODE, false)
            assertFalse(buttons.guideDown, "its Guide was the native bridge's")
            chorded = false
        }
        assertEquals(0, taskViews)
    }

    @Test fun theMenuForgetsAnUndecidedHome() {
        key(ShellKeys.KEYCODE_BUTTON_MODE, true)
        buttons.reset()
        advance(GuideTapHold.HOLD_MS.toLong())
        key(ShellKeys.KEYCODE_BUTTON_MODE, true, repeat = 4)
        key(ShellKeys.KEYCODE_BUTTON_MODE, false)
        assertFalse(buttons.guideDown)
        assertEquals(0, taskViews)
    }

    /** A console's own button, and one the player recorded for the stream menu. */
    @Test fun homeOfTheHostIsGuideFromThePress() {
        for (console in listOf(true, false)) {
            assertTrue(key(ShellKeys.KEYCODE_BUTTON_MODE, true, pad = 1, console = console, homeIsGuide = true))
            assertTrue(buttons.guideDown)
            assertEquals(1, buttons.guidePad)
            advance(GuideTapHold.HOLD_MS.toLong())
            assertTrue(buttons.guideDown)
            key(ShellKeys.KEYCODE_BUTTON_MODE, false, pad = 1, console = console, homeIsGuide = true)
            assertFalse(buttons.guideDown)
        }
        assertEquals(0, menus)
        assertEquals(0, taskViews)
        assertTrue(timers.isEmpty())
    }

    // BackIsGuideTest: on a console Back is its own button, from the press to the release

    @Test fun aConsolesBackIsHeldForAsLongAsTheFingerHoldsIt() {
        assertTrue(key(ShellKeys.KEYCODE_BACK, true, pad = 4, console = true))
        assertTrue(buttons.guideDown, "on the press, not after a hold")
        assertEquals(4, buttons.guidePad)
        advance(3_000)
        key(ShellKeys.KEYCODE_BACK, true, pad = 4, console = true, repeat = 1)
        assertTrue(buttons.guideDown)
        key(ShellKeys.KEYCODE_BACK, false, pad = 4, console = true)
        assertFalse(buttons.guideDown)
        assertEquals(0, menus)
        assertEquals(0, taskViews)
    }

    @Test fun aMenuLetsGoOfAConsolesBackAndTheRestOfTheHoldDoesNotPressAgain() {
        key(ShellKeys.KEYCODE_BACK, true, console = true)
        assertTrue(buttons.reset())
        key(ShellKeys.KEYCODE_BACK, true, console = true, repeat = 9)
        assertFalse(buttons.guideDown)
        key(ShellKeys.KEYCODE_BACK, false, console = true)
        assertFalse(buttons.guideDown)
        assertEquals(0, menus)
    }

    @Test fun holdingStartTogglesMouseEmulationAndStartStillReachesThePc() {
        assertFalse(key(ShellKeys.KEYCODE_BUTTON_START, true, pad = 1))
        advance(START_DOWN_TIME_MOUSE_MODE_MS + 1L)
        assertFalse(key(ShellKeys.KEYCODE_BUTTON_START, false, pad = 1))
        assertEquals(listOf(1), mouseToggles)
        // Not without the setting, nor a short press
        advance(1_000)
        key(ShellKeys.KEYCODE_BUTTON_START, true, mouseEmulation = false)
        advance(START_DOWN_TIME_MOUSE_MODE_MS + 1L)
        key(ShellKeys.KEYCODE_BUTTON_START, false, mouseEmulation = false)
        advance(1_000)
        key(ShellKeys.KEYCODE_BUTTON_START, true)
        advance(100)
        key(ShellKeys.KEYCODE_BUTTON_START, false)
        assertEquals(listOf(1), mouseToggles)
        assertEquals(0, menus)
    }

    @Test fun aQuickDoubleStartHeldOpensTheMenuInsteadOfMouseEmulation() {
        key(ShellKeys.KEYCODE_BUTTON_START, true)
        advance(50)
        key(ShellKeys.KEYCODE_BUTTON_START, false)
        advance(QUICK_MENU_FIRST_STAGE_MS.toLong())
        key(ShellKeys.KEYCODE_BUTTON_START, true)
        advance(START_DOWN_TIME_MOUSE_MODE_MS + 1L)
        key(ShellKeys.KEYCODE_BUTTON_START, false)
        assertEquals(1, menus)
        assertEquals(emptyList(), mouseToggles)
    }

    @Test fun aResetLetsGoOfGuide() {
        paddle(1, true)
        key(ShellKeys.KEYCODE_BUTTON_MODE, true)
        assertTrue(buttons.reset())
        assertFalse(buttons.guideDown)
        key(ShellKeys.KEYCODE_BUTTON_MODE, false)
        assertEquals(0, menus)
        assertTrue(timers.isEmpty())
    }
}
