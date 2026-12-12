// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.dp
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shell's focus when none of its elements has it (DELOS-STREAM/DELOS-linux#20): the controller is never left without one. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class ShellFocusTest {
    private fun press(keyCode: Int) = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, 0)

    /** A shell with three elements in a row; [focused] says which one has the focus (-1: none). */
    private class Shell(focus: ShellFocus, val third: FocusRequester = FocusRequester()) {
        var focused = -1
        val scene = ImageComposeScene(400, 200, coroutineContext = Dispatchers.Unconfined).apply {
            setContent {
                Box(with(focus) { Modifier.shellFocus() }.arrowFocus()) {
                    Row {
                        repeat(3) { index ->
                            Box(Modifier.size(50.dp).then(if (index == 2) Modifier.focusRequester(third) else Modifier)
                                .onFocusChanged { if (it.isFocused) focused = index }.focusable())
                        }
                    }
                }
            }
            render(0)
        }
    }

    /**
     * After a cancelled launch on the Deck the started game could not take the focus and nothing else did: the pad's D-pad moved
     * nothing. The first D-pad press now gives the focus to the shell's first element, and the next one moves on from there.
     */
    @Test fun aDpadPressWithNothingFocusedGivesTheFocusBack() {
        val focus = ShellFocus { { false } }
        val shell = Shell(focus)
        try {
            assertEquals(-1, shell.focused)
            assertTrue(focus.takesKey(press(ShellKeys.KEYCODE_DPAD_RIGHT)))
            shell.scene.render(0)
            assertEquals(0, shell.focused)
            assertFalse(focus.takesKey(press(ShellKeys.KEYCODE_DPAD_RIGHT)))
            shell.scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(Key.DirectionRight, KeyEventType.KeyDown))
            shell.scene.render(0)
            assertEquals(1, shell.focused)
        } finally {
            shell.scene.close()
        }
    }

    /** The screen's own element (the game that was started) takes the focus back when it can. */
    @Test fun theScreensElementTakesTheFocusFirst() {
        lateinit var shell: Shell
        val focus = ShellFocus { { shell.third.requestFocus() } }
        shell = Shell(focus)
        try {
            assertEquals(ShellFocus.Taker.SCREEN, focus.restore())
            shell.scene.render(0)
            assertEquals(2, shell.focused)
        } finally {
            shell.scene.close()
        }
    }
}
