package com.limelight.shell.ps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pairing's "Also play over the internet": when the box is offered, when the sign-in keeps the PSN tokens, and the saved account. */
class PsPairInternetTest {
    @Test fun offeredOnlyForAPs5WhileInternetPlayIsOffOnAPlatformWithIt() {
        assertTrue(PsPairInternet.offered(platform = true, ps5 = true, internetOn = false))
        assertFalse("a PS4 keeps the LAN path", PsPairInternet.offered(platform = true, ps5 = false, internetOn = false))
        assertFalse("already on: the sign-in keeps the tokens anyway", PsPairInternet.offered(platform = true, ps5 = true, internetOn = true))
        assertFalse("no internet play on this platform", PsPairInternet.offered(platform = false, ps5 = true, internetOn = false))
    }

    @Test fun theTickedBoxMakesTheSignInKeepTheTokens() {
        assertTrue(PsPairInternet.keepsTokens(internetOn = false, offered = true, ticked = true))
        assertFalse("not ticked: the plain sign-in of pairing", PsPairInternet.keepsTokens(internetOn = false, offered = true, ticked = false))
        assertFalse("a box not offered (a PS4) never asks", PsPairInternet.keepsTokens(internetOn = false, offered = false, ticked = true))
        assertTrue("internet play on keeps them as before", PsPairInternet.keepsTokens(internetOn = true, offered = false, ticked = false))
    }

    @Test fun theSavedAccountGivesWayWhileTheBoxIsTicked() {
        assertEquals("AQIDBAUGBwg=", PsPairInternet.saved("AQIDBAUGBwg=", offered = true, ticked = false))
        assertNull("only a new sign-in gives the tokens", PsPairInternet.saved("AQIDBAUGBwg=", offered = true, ticked = true))
        assertEquals("AQIDBAUGBwg=", PsPairInternet.saved("AQIDBAUGBwg=", offered = false, ticked = true))
        assertNull(PsPairInternet.saved(null, offered = true, ticked = false))
    }
}
