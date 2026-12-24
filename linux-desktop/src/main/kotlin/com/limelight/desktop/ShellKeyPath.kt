// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.GlobalKeys
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.ui.HoldPace

/**
 * The way of a key through the shell before the window's focus gets it, in the order of ShellActivity.dispatchKeyEvent
 * (ShellActivity.android.kt:291-313): a button being recorded, the pace of a held direction ([HoldPace]), the global keys, then
 * [focusTakes], which uses up a D-pad press that found nothing focused ([ShellFocus.takesKey]). UI thread.
 */
internal class ShellKeyPath(private val keys: GlobalKeys, private val focusTakes: (KeyEvent) -> Boolean) {
    private val holdPace = HoldPace()

    /**
     * What the window's focus gets of [event], or null when it was used up or left out. [asShellKey]: the event as the shell sees it
     * (a keyboard's key as the pad's button). [typing]: a text field has the focus.
     */
    fun forward(event: KeyEvent, typing: Boolean, asShellKey: (KeyEvent) -> KeyEvent): KeyEvent? {
        // Recording a button wants the raw key; the tutorial wants the keys as the shell sees them
        if (keys.capture != null && !keys.captureMapped) return if (keys.dispatch(event)) null else event
        val shellEvent = asShellKey(event)
        // A held direction steps at one steady pace; the cursor of a text field keeps the system's
        val writes = shellEvent.repeatCount > 0 && typing
        if (!writes && holdPace.drops(shellEvent.keyCode, shellEvent.action, shellEvent.repeatCount, shellEvent.eventTime)) return null
        if (keys.dispatch(shellEvent)) return null
        // A D-pad press that finds no element focused only gives the focus back, as Android's window does
        return if (focusTakes(shellEvent)) null else shellEvent
    }
}
