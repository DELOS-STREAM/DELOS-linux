// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KeyboardGrabTest {
    private class Recorder(var succeeds: Boolean = true) : KeyboardGrab.Backend {
        val calls = mutableListOf<String>()
        override fun grab(): Boolean { calls += "grab"; return succeeds }
        override fun ungrab() { calls += "ungrab" }
    }

    @Test fun theKeyboardIsTheStreamsOnlyWhileItAsksAndTheWindowHasTheFocus() {
        val backend = Recorder()
        val grab = KeyboardGrab(backend)
        // The stream asks (the mouse is captured) while another window has the focus: nothing is taken yet
        grab.want(true)
        assertEquals(emptyList(), backend.calls)
        grab.focus(true)
        assertTrue(grab.grabbed)
        // Asked again, or the focus told again: one grab
        grab.want(true)
        grab.focus(true)
        assertEquals(listOf("grab"), backend.calls)
        // The focus goes: the desktop gets its keyboard back, and the stream takes it again with the focus
        grab.focus(false)
        grab.focus(true)
        assertEquals(listOf("grab", "ungrab", "grab"), backend.calls)
        // The mouse is freed (and the window is not full screen) or the stream ends
        grab.want(false)
        assertFalse(grab.grabbed)
        grab.release()
        assertEquals(listOf("grab", "ungrab", "grab", "ungrab"), backend.calls)
    }

    @Test fun aRefusedGrabIsTriedAgainWithTheNextChange() {
        val backend = Recorder(succeeds = false)
        val grab = KeyboardGrab(backend)
        grab.focus(true)
        grab.want(true)
        assertFalse(grab.grabbed)
        backend.succeeds = true
        grab.focus(true)
        assertTrue(grab.grabbed)
        grab.release()
        assertEquals(listOf("grab", "grab", "ungrab"), backend.calls)
    }
}
