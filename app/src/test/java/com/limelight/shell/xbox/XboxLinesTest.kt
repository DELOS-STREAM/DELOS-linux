package com.limelight.shell.xbox

import com.limelight.shell.ui.Symbols
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxConsole
import com.limelight.xbox.XboxEntry
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxKept
import com.limelight.xbox.XboxStatus
import com.limelight.xbox.XboxWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XboxLinesTest {
    private val signedIn = XboxAccountState(signedIn = true)
    private fun line(status: XboxStatus, account: XboxAccountState = signedIn, vararg warnings: XboxWarning) =
        XboxLine.of(XboxEntry(XboxKept("a", "a", "XboxSeriesX"), status, warnings.toSet()), account)

    @Test fun aConsolesLineSaysWhatMattersMost() {
        assertEquals(listOf(XboxLine.ON, XboxLine.ASLEEP, XboxLine.OFF, XboxLine.UNREACHABLE, XboxLine.CHECKING),
            listOf(XboxStatus.ON, XboxStatus.ASLEEP, XboxStatus.OFF, XboxStatus.UNREACHABLE, XboxStatus.UNKNOWN).map { line(it) })
        val both = arrayOf(XboxWarning.WIRELESS, XboxWarning.AWAY)
        assertEquals("another network matters more than Wi-Fi", XboxLine.AWAY, line(XboxStatus.ASLEEP, signedIn, *both))
        assertEquals(XboxLine.WIRELESS, line(XboxStatus.ON, signedIn, XboxWarning.WIRELESS))
        assertEquals("a console that cannot be played needs no warning", XboxLine.OFF, line(XboxStatus.OFF, signedIn, *both))
    }

    @Test fun anUnknownStateSaysWhetherAnAnswerIsStillComing() {
        val offline = signedIn.copy(failure = XboxFailure.NO_NETWORK)
        assertEquals(XboxLine.UNKNOWN, line(XboxStatus.UNKNOWN, offline))
        assertEquals(XboxLine.CHECKING, line(XboxStatus.UNKNOWN, offline.copy(loading = true)))
        assertEquals(XboxLine.SIGNED_OUT, line(XboxStatus.UNKNOWN, offline.copy(loading = true, failure = XboxFailure.SIGNED_OUT)))
    }

    @Test fun onlyAConsoleThatIsOnHasAFullGlyph() {
        val strength = XboxStatus.entries.associateWith(::glyphAlpha)
        assertTrue(strength.getValue(XboxStatus.ON) > strength.getValue(XboxStatus.ASLEEP) && strength.getValue(XboxStatus.ASLEEP) > strength.getValue(XboxStatus.OFF))
        assertEquals("a state on its way is no fault of the console", 1f, strength.getValue(XboxStatus.UNKNOWN), 0f)
        assertEquals(listOf(Symbols.CONSOLE_XBOX_S, Symbols.CONSOLE_XBOX, Symbols.CONSOLE_XBOX), listOf("XboxSeriesS", "XboxSeriesX", "Next").map(::xboxIcon))
    }

    @Test fun theListOfConsolesIsBelievedEmptyOnlyByAnAnswer() {
        val console = XboxConsole("a", "a", "XboxSeriesX", "On", false, false)
        fun page(account: XboxAccountState) = XboxListPage.of(account)
        assertEquals(XboxListPage.Searching, page(signedIn))
        assertEquals(XboxListPage.Searching, page(signedIn.copy(listed = emptyList(), loading = true)))
        assertEquals(XboxListPage.None, page(signedIn.copy(listed = emptyList())))
        val again = page(signedIn.copy(listed = listOf(console), loading = true, failure = XboxFailure.NO_NETWORK))
        assertEquals("a list that is there stays", listOf(console), (again as XboxListPage.Consoles).consoles)
        fun failed(failure: XboxFailure) = (page(signedIn.copy(failure = failure)) as XboxListPage.Failed).problem
        assertEquals(XboxProblem.SERVICE to XboxProblem.SIGN_IN, failed(XboxFailure.NO_NETWORK) to failed(XboxFailure.SIGNED_OUT))
    }

    @Test fun theAccountSaysOnlyWhatIsKnownAndOffered() {
        val hours = XboxPlaytime(680, 900)
        val player = XboxPlayer("name", plan = "Ultimate", subscribed = true, playtime = hours)
        XboxAccountFacts(player, cloud = true).run { assertEquals(Triple("Ultimate", hours, false), Triple(plan, playtime, withoutPlan)) }
        XboxAccountFacts(player.copy(subscribed = false), cloud = true).run { assertEquals(Triple(null, null, true), Triple(plan, playtime, withoutPlan)) }
        XboxAccountFacts(player.copy(subscribed = null), cloud = true).run { assertEquals(Triple("Ultimate", hours, false), Triple(plan, playtime, withoutPlan)) }
        for (facts in listOf(XboxAccountFacts(player.copy(subscribed = false), cloud = false), XboxAccountFacts(player, cloud = false), XboxAccountFacts(null, cloud = true)))
            assertEquals(Triple(null, null, false), Triple(facts.plan, facts.playtime, facts.withoutPlan))
        assertEquals(listOf(680f / 900, 0f, 1f), listOf(hours, XboxPlaytime(5, 0), XboxPlaytime(900, 600)).map { it.share })
    }

    @Test fun theCodeIsReadInTwoHalvesAndItsTimeInMinutes() {
        assertEquals(listOf("ABCD", "1234"), codeHalves("ABCD-1234"))
        assertEquals(listOf("ABCD", "123"), codeHalves("ABCD123"))
        assertEquals(emptyList<String>(), codeHalves("-"))
        assertEquals(listOf("15:00", "0:59", "0:00"), listOf(900, 59, 0).map(::codeTime))
    }
}
