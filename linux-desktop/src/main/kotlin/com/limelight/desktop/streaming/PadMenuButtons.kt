// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.input.GuideTapHold
import com.limelight.shell.platform.ShellKeys

/**
 * ControllerHandler's pad shortcuts during a stream, 1:1 (issue #102), each button with its own state:
 * - Guide/Home: Guide on the PC from the press, never the stream menu ([GuideTapHold.pressGuide]; owner, 2026-12-20,
 *   DELOS-android#320; the menu opens with its buttons pressed together, StreamMenuSettings).
 * - The device's own Back key (KEYCODE_BACK, never a pad's Select) is the stream's button ([Back]): on a console its own button from the
 *   press to the release; on a PC a tap is a short Guide pulse and a hold Task View, or with "Back as Guide and Task View" (backGameBar)
 *   off a tap opens the stream menu and a hold of [GuideTapHold.HOLD_MS] is Guide.
 * - Start: a quick second Start ([QUICK_MENU_FIRST_STAGE_MS]) held past [START_DOWN_TIME_MOUSE_MODE_MS] opens the menu; a single
 *   Start held that long toggles mouse emulation (when the setting allows it). Start itself reaches the PC as it is.
 * - The Steam Deck's back buttons (built-in controller only): each press is one of the shortcuts above whose buttons the Deck lacks
 *   or Steam takes ([DECK_BACK_BUTTONS]); nothing else reaches the PC. The menu's own (R4) toggles it like the menu shortcut: a second
 *   press closes the open menu ([toggleMenu]); the others rest while the menu is open (it owns the pads).
 * Start+Select as Guide on a pad without Guide is the native bridge's (sdl_controller.cpp forwardedState).
 * Pure state with injected time: [schedule] runs its action after the delay unless the returned cancel runs first; [changed] tells
 * the caller that the PC's Guide changed.
 */
internal class PadMenuButtons(
    private val clock: () -> Long,
    private val schedule: (delayMs: Int, action: () -> Unit) -> () -> Unit,
    private val openMenu: () -> Unit,
    /** Opens the stream menu, or closes the open one as the menu shortcut's second press does (StreamMenu.toggle). */
    private val toggleMenu: () -> Unit,
    /** Mouse emulation goes on or off for the pad (ControllerHandler.toggleMouseEmulation). */
    private val toggleMouseEmulation: (pad: Int) -> Unit,
    private val taskView: () -> Unit,
    private val changed: () -> Unit,
) {
    private class Button {
        val gesture = GuideTapHold()
        /** The pad whose press this is (its SDL instance): only that pad's Guide reaches the PC. */
        var pad = -1
        var cancelTimer: (() -> Unit)? = null
        var cancelPulse: (() -> Unit)? = null

        fun stopTimer() {
            cancelTimer?.invoke()
            cancelTimer = null
        }
    }

    /** ControllerHandler's startDownTime, startUpTime and backMenuPending of one pad. */
    private class Start {
        var down = false
        var downAt = 0L
        var upAt = Long.MIN_VALUE / 2
        var menuPending = false
    }

    private val guide = Button()
    private val back = Button()
    private val starts = HashMap<Int, Start>()
    /** The pad whose Deck Guide button (L4) is held, or -1. */
    private var deckGuidePad = -1

    /** Guide is down on the PC: a held Guide, Back or Deck Guide, or the Windows Back mode's short pulse. */
    val guideDown: Boolean get() = guide.gesture.isGuideDown || back.gesture.isGuideDown || back.cancelPulse != null || deckGuidePad >= 0

    /** The pad whose Guide reaches the PC. */
    val guidePad: Int get() = when {
        guide.gesture.isGuideDown -> guide.pad
        deckGuidePad >= 0 -> deckGuidePad
        else -> back.pad
    }

    /**
     * A pad key from the pad [pad]; returns whether the stream must not treat it further (Guide and the device's Back are decided
     * here). Start is watched and still reaches the PC. [mouseEmulation] is the setting allowing Start's hold.
     */
    fun onKey(keyCode: Int, down: Boolean, repeatCount: Int, canceled: Boolean, pad: Int, backIs: Back, mouseEmulation: Boolean): Boolean {
        when (keyCode) {
            ShellKeys.KEYCODE_BUTTON_MODE -> guideEdge(guide, down, repeatCount, canceled, pad)
            ShellKeys.KEYCODE_BACK -> if (backIs == Back.GUIDE) guideEdge(back, down, repeatCount, canceled, pad)
                else edge(back, down, repeatCount, canceled, pad, backIs == Back.WINDOWS)
            ShellKeys.KEYCODE_BUTTON_START, ShellKeys.KEYCODE_MENU -> {
                start(down, repeatCount, pad, mouseEmulation)
                return false
            }
            else -> return false
        }
        return true
    }

    /** ControllerHandler's Start down and up (handleButtonDown / handleButtonUp). */
    private fun start(down: Boolean, repeatCount: Int, pad: Int, mouseEmulation: Boolean) {
        val start = starts.getOrPut(pad) { Start() }
        val now = clock()
        if (down) {
            if (repeatCount == 0) {
                start.downAt = now
                start.menuPending = now - start.upAt <= QUICK_MENU_FIRST_STAGE_MS
            }
            start.down = true
            return
        }
        start.upAt = now
        // A spurious up (a pad going away) does nothing: Start must really have been down
        if (start.down && start.upAt - start.downAt > START_DOWN_TIME_MOUSE_MODE_MS) {
            if (start.menuPending) {
                start.menuPending = false
                openMenu()
            } else if (mouseEmulation) {
                toggleMouseEmulation(pad)
            }
        }
        start.down = false
    }

    /**
     * A Steam Deck back button ([index] 0..3: SDL's PADDLE1..4) of the pad [pad]: a press runs its [DeckShortcut]. While the menu is
     * open ([menuOpen]) only the menu's own button acts.
     */
    fun onPaddle(index: Int, down: Boolean, pad: Int, menuOpen: Boolean) {
        val shortcut = DECK_BACK_BUTTONS[index] ?: return
        if (down && menuOpen && shortcut != DeckShortcut.MENU) return
        when (shortcut) {
            DeckShortcut.MENU -> if (down) toggleMenu()
            DeckShortcut.GUIDE -> {
                val held = if (down) pad else -1
                if (held == deckGuidePad) return
                deckGuidePad = held
                changed()
            }
            DeckShortcut.MOUSE_EMULATION -> if (down) toggleMouseEmulation(pad)
            DeckShortcut.TASK_VIEW -> if (down) taskView()
        }
    }

    /**
     * Guide/Home, and a console's Back: down on the host with the press, up with the release. Held over the end of a menu or a lost
     * focus, it repeats: only a new press counts.
     */
    private fun guideEdge(button: Button, down: Boolean, repeatCount: Int, canceled: Boolean, pad: Int) {
        if (down) {
            if (repeatCount == 0 && button.gesture.pressGuide(clock())) {
                button.pad = pad
                changed()
            }
            return
        }
        if (if (canceled) button.gesture.reset() else button.gesture.onUp() == GuideTapHold.Action.GUIDE_UP) changed()
    }

    private fun edge(button: Button, down: Boolean, repeatCount: Int, canceled: Boolean, pad: Int, windowsBack: Boolean) {
        if (down) {
            if (repeatCount == 0 && button.gesture.onDown(clock(), windowsBack)) {
                button.pad = pad
                button.stopTimer()
                button.cancelTimer = schedule(button.gesture.holdMs()) {
                    button.cancelTimer = null
                    when (button.gesture.onHoldTimeout(clock())) {
                        GuideTapHold.Action.GUIDE_DOWN -> changed()
                        GuideTapHold.Action.TASK_VIEW -> taskView()
                        else -> Unit
                    }
                }
            }
            return
        }
        button.stopTimer()
        if (canceled) {
            if (button.gesture.reset()) changed()
            return
        }
        when (button.gesture.onUp()) {
            GuideTapHold.Action.GUIDE_UP -> changed()
            GuideTapHold.Action.GUIDE_TAP -> pulseGuide(button)
            GuideTapHold.Action.TAP_MENU -> openMenu()
            else -> Unit
        }
    }

    /** ControllerHandler.TapHoldButton.pulseGuide: Guide for [GUIDE_TAP_PULSE_MS]. */
    private fun pulseGuide(button: Button) {
        button.cancelPulse?.invoke()
        button.cancelPulse = schedule(GUIDE_TAP_PULSE_MS) {
            button.cancelPulse = null
            changed()
        }
        changed()
    }

    /** Forgets every press (input stops, the menu takes the pads); returns whether the PC had Guide down. */
    fun reset(): Boolean {
        val wasDown = guideDown
        for (button in listOf(guide, back)) {
            button.stopTimer()
            button.cancelPulse?.invoke()
            button.cancelPulse = null
            button.gesture.reset()
        }
        deckGuidePad = -1
        starts.values.forEach { it.down = false; it.menuPending = false }
        return wasDown
    }

    /** What the device's own Back key is on this stream. */
    enum class Back {
        /** A PC with the setting off: a tap opens the stream menu, a hold is Guide. */
        MENU,
        /** A PC: a tap is Guide, a hold Task View. */
        WINDOWS,
        /** A console: its own button (PS, XBOX), held as long as the finger holds it. */
        GUIDE,
    }

    /** The existing shortcut a Deck back button stands in for. */
    enum class DeckShortcut {
        /** The Guide/Back tap and the double Start. */
        MENU,
        /** Holding Guide (and Start+Select on a pad without Guide): Guide on the PC while held. */
        GUIDE,
        /** Holding Start. */
        MOUSE_EMULATION,
        /** "Back opens Game Bar"'s hold: Win+Tab. */
        TASK_VIEW,
    }

    companion object {
        /** ControllerHandler.GUIDE_TAP_PULSE_MS. */
        const val GUIDE_TAP_PULSE_MS = 80
        /** ControllerHandler.START_DOWN_TIME_MOUSE_MODE_MS. */
        const val START_DOWN_TIME_MOUSE_MODE_MS = 750
        /** ControllerHandler.QUICK_MENU_FIRST_STAGE_MS. */
        const val QUICK_MENU_FIRST_STAGE_MS = 200

        /**
         * The Steam Deck's back buttons by SDL paddle index (SDL's Steam Deck driver: PADDLE1 R4, PADDLE2 L4, PADDLE3 R5, PADDLE4 L5),
         * each the stand-in for an existing shortcut (owner, 2026-12-04).
         */
        val DECK_BACK_BUTTONS: Map<Int, DeckShortcut> = mapOf(
            0 to DeckShortcut.MENU, // R4
            1 to DeckShortcut.GUIDE, // L4
            2 to DeckShortcut.MOUSE_EMULATION, // R5
            3 to DeckShortcut.TASK_VIEW, // L5
        )

        /**
         * The key the shell hears outside a stream for the Deck's back button [index] (SDL's PADDLE1..4), or null: R4 is the stream
         * menu's ([ShellKeys.KEYCODE_DECK_R4], the tutorial's stream lesson on the Deck waits for it; owner, 2026-12-21: the lesson said
         * L4), L4 Guide's ([ShellKeys.KEYCODE_BUTTON_MODE], as in a stream); R5 and L5 act only in a stream.
         */
        fun shellKey(index: Int): Int? = when (DECK_BACK_BUTTONS[index]) {
            DeckShortcut.MENU -> ShellKeys.KEYCODE_DECK_R4
            DeckShortcut.GUIDE -> ShellKeys.KEYCODE_BUTTON_MODE
            else -> null
        }
    }
}
