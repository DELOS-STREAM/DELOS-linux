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
}
