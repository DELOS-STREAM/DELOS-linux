// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.LinuxInput
import javax.swing.JPanel
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LinuxInputTest {
    @Test fun keysReachTheLastFocusedElementWhenTheWindowGotTheFocusBackWithoutAFocusOwner() {
        val content = JPanel()
        // Full screen switched on KWin: the window has the focus again, AWT has given it to none of its components
        assertSame(content, LinuxInput.keyTarget(owner = null, windowFocused = true, recent = content))
    }

    @Test fun theFocusOwnerKeepsTheKeysAndAnUnfocusedWindowGetsNone() {
        val owner = JPanel()
        assertSame(owner, LinuxInput.keyTarget(owner, windowFocused = true, recent = JPanel()))
        assertNull("Another window has the focus", LinuxInput.keyTarget(owner = null, windowFocused = false, recent = JPanel()))
    }

    @Test fun aPointerStandingStillIsNoInput() {
        val moves = com.limelight.desktop.input.PointerMoves()
        org.junit.Assert.assertFalse("The window appeared under the pointer", moves.moved(400, 300))
        org.junit.Assert.assertFalse("A resize reported the same place", moves.moved(400, 300))
        org.junit.Assert.assertTrue("The player moved the mouse", moves.moved(401, 300))
    }
}
