// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.input.GuideTapHold
import com.limelight.shell.platform.ShellKeys

/**
 * Guide and Back (View, Select) of the pads during a stream, ControllerHandler's two TapHoldButtons (issue #102), each with its own
 * state: a tap opens the stream menu and sends nothing to the PC. A hold of Guide is Guide on the PC; a hold of Back is Back on the
 * PC (the Steam Deck's Steam button belongs to Steam, so Back is how its player reaches the menu). With "Back opens Game Bar"
 * ([windowsBack], Android's backGameBar, which applies to every PC stream) a Back tap is a short Guide pulse and a hold Task View.
 * Pure state with injected time: [schedule] runs its action after the delay unless the returned cancel runs first; [changed] tells
 * the caller that the pads' Guide or Back for the PC changed.
 */
internal class PadMenuButtons(
    private val clock: () -> Long,
    private val schedule: (delayMs: Int, action: () -> Unit) -> () -> Unit,
    private val openMenu: () -> Unit,
    private val taskView: () -> Unit,
    private val changed: () -> Unit,
) {
    private class Button {
        val gesture = GuideTapHold()
        /** The SDL instance of the pad whose press this is: only that pad's button reaches the PC. */
        var pad = -1
        var cancelTimer: (() -> Unit)? = null
        var cancelPulse: (() -> Unit)? = null

        fun stopTimer() {
            cancelTimer?.invoke()
            cancelTimer = null
        }
    }

    private val guide = Button()
    private val back = Button()

    /** Guide is down on the PC: a held Guide, or the Windows Back mode's short pulse. */
    val guideDown: Boolean get() = guide.gesture.isGuideDown || back.cancelPulse != null

    /** The pad whose Guide reaches the PC. */
    val guidePad: Int get() = if (guide.gesture.isGuideDown) guide.pad else back.pad

    /** Back is held down on the PC. */
    val backDown: Boolean get() = back.gesture.isGuideDown

    /** The pad whose Back reaches the PC. */
    val backPad: Int get() = back.pad

    /**
     * A pad button's edge from the pad [pad]; returns whether it was Guide or Back (both are always decided here, never forwarded as
     * they are). [windowsBack] is captured for a Back press.
     */
    fun onKey(keyCode: Int, down: Boolean, repeatCount: Int, canceled: Boolean, pad: Int, windowsBack: Boolean): Boolean {
        val button = when (keyCode) {
            ShellKeys.KEYCODE_BUTTON_MODE -> guide
            ShellKeys.KEYCODE_BUTTON_SELECT, ShellKeys.KEYCODE_BACK -> back
            else -> return false
        }
        if (down) {
            if (repeatCount == 0 && button.gesture.onDown(clock(), button === back && windowsBack)) {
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
            return true
        }
        button.stopTimer()
        if (canceled) {
            if (button.gesture.reset()) changed()
            return true
        }
        when (button.gesture.onUp()) {
            GuideTapHold.Action.GUIDE_UP -> changed()
            GuideTapHold.Action.GUIDE_TAP -> pulseGuide(button)
            GuideTapHold.Action.TAP_MENU -> openMenu()
            else -> Unit
        }
        return true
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

    /** Forgets both buttons' presses (input stops, the menu takes the pads); returns whether the PC's Guide or Back was down. */
    fun reset(): Boolean {
        val wasDown = guideDown || backDown
        for (button in listOf(guide, back)) {
            button.stopTimer()
            button.cancelPulse?.invoke()
            button.cancelPulse = null
            button.gesture.reset()
        }
        return wasDown
    }

    companion object {
        /** ControllerHandler.GUIDE_TAP_PULSE_MS. */
        const val GUIDE_TAP_PULSE_MS = 80
    }
}
