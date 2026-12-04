package com.limelight.shell.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The TV remote's hints (issue #151): the keys a remote has decide which hints stay and what they show. */
class RemoteKeysTest {
    private val home = listOf(Hint(Glyph.A, "Start"), Hint(Glyph.Y, "Filter"), Hint(Glyph.MENU_LEFT, "Menu"), Hint(Glyph.MENU_RIGHT, "Options"))
    private val settings = listOf(
        Hint(Glyph.ADJUST, "Adjust"), Hint(Glyph.L1, "Previous tab"), Hint(Glyph.R1, "Next tab"), Hint(Glyph.Y, "Search"),
        Hint(Glyph.A, "Change"), Hint(Glyph.B, "Back"),
    )

    private fun remote(vararg codes: Int) = RemoteKeys.of { it in codes.toSet() }

    /** A TCL or Sony remote: the colour keys and Channel. */
    private val colourRemote = remote(
        KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_PROG_GREEN, KeyEvent.KEYCODE_PROG_YELLOW, KeyEvent.KEYCODE_PROG_BLUE,
        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MENU,
    )

    /** A Google TV remote: OK, Back and the D-pad only. */
    private val googleRemote = remote()

    /** A Fire TV remote: Menu and Play/Pause, no colour keys. */
    private val fireRemote = remote(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)

    @Test fun `OK is A and Back is B on every remote`() {
        for (r in listOf(colourRemote, googleRemote, fireRemote)) {
            assertEquals(RemoteKey.OK, r.forRole(GlyphRole.SOUTH))
            assertEquals(RemoteKey.BACK, r.forRole(GlyphRole.EAST))
        }
    }

    @Test fun `a remote with colour keys shows them where the remote map puts them`() {
        assertEquals(RemoteKey.RED, colourRemote.forRole(GlyphRole.MENU_LEFT))
        assertEquals(RemoteKey.GREEN, colourRemote.forRole(GlyphRole.MENU_RIGHT))
        assertEquals(RemoteKey.YELLOW, colourRemote.forRole(GlyphRole.NORTH))
        // Blue before Menu: both are X in the remote map
        assertEquals(RemoteKey.BLUE, colourRemote.forRole(GlyphRole.WEST))
        assertEquals(RemoteKey.CHANNEL_DOWN, colourRemote.forRole(GlyphRole.LEFT_SHOULDER))
        assertEquals(RemoteKey.CHANNEL_UP, colourRemote.forRole(GlyphRole.RIGHT_SHOULDER))
        assertEquals(home, home.adaptedTo(InputKind.CONTROLLER, colourRemote))
        assertEquals(settings, settings.adaptedTo(InputKind.CONTROLLER, colourRemote))
    }

    @Test fun `a remote without colour keys drops the hints it has no key for`() {
        assertEquals(listOf(Hint(Glyph.A, "Start")), home.adaptedTo(InputKind.CONTROLLER, googleRemote))
        assertEquals(
            listOf(Hint(Glyph.ADJUST, "Adjust"), Hint(Glyph.A, "Change"), Hint(Glyph.B, "Back")),
            settings.adaptedTo(InputKind.CONTROLLER, googleRemote),
        )
        assertNull(googleRemote.forRole(GlyphRole.WEST))
    }

    @Test fun `Menu stands in for blue and Play-Pause for green`() {
        assertEquals(RemoteKey.MENU, fireRemote.forRole(GlyphRole.WEST))
        assertEquals(RemoteKey.PLAY_PAUSE, fireRemote.forRole(GlyphRole.MENU_RIGHT))
        assertNull(fireRemote.forRole(GlyphRole.MENU_LEFT))
        assertEquals(listOf(Hint(Glyph.A, "Start"), Hint(Glyph.MENU_RIGHT, "Options")), home.adaptedTo(InputKind.CONTROLLER, fireRemote))
    }

    @Test fun `Page Up and Down count as Channel`() {
        val pages = remote(KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN)
        assertEquals(RemoteKey.CHANNEL_UP, pages.forRole(GlyphRole.RIGHT_SHOULDER))
        assertEquals(RemoteKey.CHANNEL_DOWN, pages.forRole(GlyphRole.LEFT_SHOULDER))
    }

    @Test fun `the D-pad cues stay for a remote`() {
        val browse = listOf(Hint(Glyph.DPAD_DOWN, "Game info"), Hint(Glyph.DPAD_HORIZONTAL, "Browse"))
        assertEquals(browse, browse.adaptedTo(InputKind.CONTROLLER, googleRemote))
    }

    @Test fun `no remote keeps every pad hint`() {
        assertEquals(home, home.adaptedTo(InputKind.CONTROLLER, null))
    }
}
