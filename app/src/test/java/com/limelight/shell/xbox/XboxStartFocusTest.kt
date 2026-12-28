package com.limelight.shell.xbox

import com.limelight.shell.screens.StartFocus
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxKept
import com.limelight.xbox.XboxStartContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the focus goes on the XBOX side, on both halves, with and without an account, on a handheld and on a TV. */
class XboxStartFocusTest {
    private val signedIn = XboxAccountState(signedIn = true)
    private val kept = listOf("a", "b").map { XboxKept(it, it, "XboxSeriesX") }

    private fun focus(account: XboxAccountState = signedIn, consoles: List<XboxKept> = kept, cloud: Boolean = false, offered: Boolean = true, tv: Boolean = false) =
        XboxStartFocus(XboxStartContent.of(account, consoles, offered), halves = offered && account.signedIn == true, cloud = cloud, tv = tv)

    @Test fun theLineIsTheConsolesThenAddConsole() {
        val focus = focus()
        assertEquals(listOf("a", "b", StartFocus.ADD), focus.line)
        assertEquals(listOf(null, "b"), listOf(-1, 1).map { focus.beside("a", it) })
        assertEquals(listOf("b", null), listOf(-1, 1).map { focus.beside(StartFocus.ADD, it) })
        assertNull("the settings are not in the line", focus.beside(StartFocus.SETTINGS, 1))
        assertNull("a handheld switches the halves with L2 and R2", focus.over)
    }

    @Test fun withoutAnAccountTheCirclesAreTheWaysToSignIn() {
        val out = XboxAccountState(signedIn = false)
        assertEquals(listOf(StartFocus.ENTRY, StartFocus.ENTRY_CLOUD), focus(out).line)
        assertEquals(listOf(StartFocus.ENTRY), focus(out, offered = false).line)
        assertEquals("no switch without two halves", listOf(StartFocus.SETTINGS), focus(out, tv = true).always)
    }

    @Test fun theFocusComesBackToWhereItWas() {
        val focus = focus()
        assertEquals("b", focus.first(last = "b", console = "a"))
        assertEquals(StartFocus.SETTINGS, focus.first(StartFocus.SETTINGS, null))
        assertEquals("the console left last when the element is gone", "b", focus.first("gone", "b"))
        assertEquals("a", focus.first(null, "gone"))
        assertEquals("the account is on the other half", "a", focus.first(StartFocus.CARD, null))
        assertEquals(StartFocus.CARD, focus(cloud = true).first("a", "a"))
    }

    @Test fun whileTheListLoadsTheFocusWaitsOnTheSettings() {
        val loading = signedIn.copy(loading = true)
        val focus = focus(loading, emptyList())
        assertTrue(focus.waiting && focus.line.isEmpty())
        assertEquals(StartFocus.SETTINGS, focus.first(null, null))
        assertNull("up leads nowhere yet", focus.fromSettings(null, null))
        assertEquals("the account is there at once", false, focus(loading, emptyList(), cloud = true).waiting)
    }

    @Test fun onlyAnElementOfNeitherHalfIsGone() {
        val focus = focus()
        assertEquals("removed", focus.gone("removed"))
        assertEquals(listOf(null, null, null, null), listOf("a", StartFocus.SETTINGS, StartFocus.CARD, null).map(focus::gone))
        assertEquals("there is no account to focus without the cloud", StartFocus.CARD, focus(offered = false).gone(StartFocus.CARD))
    }

    @Test fun upGoesToTheSwitchOnATvAndBackIntoTheLineFromTheSettings() {
        assertEquals(StartFocus.HALF_CONSOLES to StartFocus.HALF_CLOUD, focus(tv = true).over to focus(tv = true, cloud = true).over)
        assertEquals("b", focus().fromSettings("b", "a"))
        assertEquals("a", focus().fromSettings(StartFocus.CARD, "a"))
        assertEquals(StartFocus.CARD, focus(cloud = true).fromSettings("b", "b"))
    }
}
