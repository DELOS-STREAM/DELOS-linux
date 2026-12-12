// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys

/**
 * The shell's focus while none of its elements has it (after a stream, a cancelled launch, a window that lost it). Android's window
 * gives a D-pad press that finds nothing focused to the screen (ViewRootImpl's default focus, which Compose takes downwards from the
 * top); Compose for Desktop drops it, and the pad then moved nothing until a touch focused something (DELOS-STREAM/DELOS-linux#20).
 * Here the screen's own element takes the focus back ([screen]: ShellState.restoreScreenFocus, the game that was started), else the
 * shell's first element as Android picks it. UI thread.
 */
internal class ShellFocus(private val screen: () -> (() -> Boolean)?) {
    /** What took the focus back, for the diagnostic log. */
    enum class Taker(val line: String) {
        SCREEN("the screen's element took it"),
        FIRST("the screen's first element took it"),
        NONE("the screen has none to take it"),
    }

    /** An element of the shell has the focus. Compose state, kept by [shellFocus]. */
    var held by mutableStateOf(false)
        private set

    /** The shell's focus group ([shellFocus]): entering it focuses the shell's first element. */
    private val group = FocusRequester()

    /** Gives the focus to the screen's element, else to the shell's first element. */
    fun restore(): Taker = when {
        runCatching { screen()?.invoke() == true }.getOrDefault(false) -> Taker.SCREEN
        runCatching { group.requestFocus(FocusDirection.Down) }.getOrDefault(false) -> Taker.FIRST
        else -> Taker.NONE
    }

    /**
     * [event] is about to reach the focused element: a D-pad press that finds none only gives the focus back, as on Android, and is
     * used up (true); the next press moves from there.
     */
    fun takesKey(event: KeyEvent): Boolean {
        if (held || event.action != KeyEvent.ACTION_DOWN || event.keyCode !in DPAD) return false
        com.limelight.diag.DiagLog.i("Window", "A D-pad press found no element focused: ${restore().line}") // l10n-ignore
        return true
    }

    /** The shell's root: its focus is [held], and [restore] enters it. */
    fun Modifier.shellFocus(): Modifier = onFocusChanged { held = it.hasFocus }.focusRequester(group).focusGroup()

    private companion object {
        val DPAD = setOf(ShellKeys.KEYCODE_DPAD_UP, ShellKeys.KEYCODE_DPAD_DOWN, ShellKeys.KEYCODE_DPAD_LEFT, ShellKeys.KEYCODE_DPAD_RIGHT)
    }
}
