package com.limelight.shell.screens

import com.limelight.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** The start screen's hint bar names what A does on the focused element (Steam Deck, 2026-12-19: "Connect" on PC settings). */
class StartFocusTest {
    @Test
    fun `A connects on a PC or a console, pairs on the add circle and opens the settings and profiles`() {
        assertEquals(R.string.shell_hint_connect, StartFocus.aHint("0f6c2a1e-pc-uuid"))
        assertEquals(R.string.shell_hint_connect, StartFocus.aHint(null))
        assertEquals(R.string.shell_hint_pair, StartFocus.aHint(StartFocus.ADD))
        assertEquals(R.string.shell_hint_open, StartFocus.aHint(StartFocus.SETTINGS))
        assertEquals("the XBOX account opens the cloud's games", R.string.shell_hint_open, StartFocus.aHint(StartFocus.CARD))
        assertEquals(R.string.shell_hint_open, StartFocus.aHint(StartFocus.PROFILE))
    }
}
