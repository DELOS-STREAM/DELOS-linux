package com.limelight.shell.ps

import com.limelight.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The sign-in step tells where Sony's page opens: inside DELOS when the host has its own sign-in window (the Steam Deck's Game Mode
 * has no browser address to copy), else in the browser with the address taken from the clipboard.
 */
class PsDesktopSignInTest {
    @After
    fun noWindow() {
        PsDesktopSignIn.open = null
    }

    @Test
    fun withTheHostsWindowTheStepSaysThePageOpensInsideDelos() {
        PsDesktopSignIn.open = { _, _ -> }
        assertEquals(R.string.ps_sign_in_note, psSignInNote)
    }

    @Test
    fun withoutAWindowTheStepAsksForTheAddressFromTheBrowser() {
        assertEquals(R.string.ps_sign_in_note_desktop, psSignInNote)
    }
}
