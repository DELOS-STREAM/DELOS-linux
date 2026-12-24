package com.limelight.shell.companion

import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import com.limelight.shell.data.App
import com.limelight.shell.data.Library
import com.limelight.shell.data.Pc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure parts of the PC pages: what the page of a PC knows, its facts, its buttons per status and screen. */
class CompanionPcPageTest {
    private val online = PcCardData(
        "uuid-online-7c2a", "Gaming PC", "Gaming PC", PcStatus.ONLINE, canWake = true, isDefault = true, connected = true,
        software = HostSoftware.VIBEPOLLO, apps = 48, busy = true, runningGame = "Asterfall",
    )
    private val asleep = online.copy(status = PcStatus.ASLEEP, connected = false, isDefault = false, software = null, busy = false, runningGame = null, apps = 31)
    private val offlineNoMac = online.copy(status = PcStatus.OFFLINE, canWake = false, connected = false, isDefault = false, software = null, busy = false, runningGame = null, apps = null)

    private fun pc(online: Boolean, canWake: Boolean, runningGameId: Int = 0, details: ComputerDetails = ComputerDetails()) =
        Pc("pc-1", "Custom", "SERVER", online, true, runningGameId, canWake, details)

    // ---- Data from the shell's snapshot ----

    @Test fun statusIsOnlineThenAsleepWhenItCanWakeElseOffline() {
        assertEquals(PcStatus.ONLINE, PcCard.status(pc(true, false)))
        assertEquals(PcStatus.ONLINE, PcCard.status(pc(true, true)))
        assertEquals(PcStatus.ASLEEP, PcCard.status(pc(false, true)))
        assertEquals(PcStatus.OFFLINE, PcCard.status(pc(false, false)))
    }

    @Test fun softwareIsOnlyAssertedForAPcThatAnswers() {
        assertNull(PcCard.software(pc(false, true)))
        assertEquals(HostSoftware.SUNSHINE, PcCard.software(pc(true, true)))
        val geforce = ComputerDetails().apply { nvidiaServer = true }
        assertEquals(HostSoftware.GEFORCE, PcCard.software(pc(true, true, details = geforce)))
    }

    @Test fun theCardTakesCountAndRunningGameFromTheLibraryOfThatPcOnly() {
        val running = App(2, "Asterfall", false, true, NvApp())
        val idle = App(3, "Hades", false, false, NvApp())
        val me = pc(true, true, runningGameId = 2)
        val library = Library.Ready(me, listOf(running, idle), emptySet(), -1)
        val card = PcCard.of(me, defaultUuid = "pc-1", library = library)
        assertEquals(2, card.apps)
        assertEquals("Asterfall", card.runningGame)
        assertTrue(card.busy && card.connected && card.isDefault == true )
        // Another PC focused: nothing is counted, nothing queried
        val other = me.copy(uuid = "pc-2")
        val otherCard = PcCard.of(other, defaultUuid = "pc-1", library = library)
        assertNull(otherCard.apps)
        assertNull(otherCard.runningGame)
        assertFalse(otherCard.connected)
        assertEquals(false, otherCard.isDefault)
    }

    @Test fun theLibrarysDefaultStaysUnknown() {
        val off = pc(false, true)
        val library = Library.Ready(off, listOf(App(1, "A", false, false, NvApp())), emptySet(), -1)
        val card = PcCard.of(off, defaultUuid = null, library = library, defaultKnown = false)
        assertEquals(1, card.apps)
        assertNull(card.isDefault)
        assertFalse(card.busy)
    }

    // ---- Facts: only known ones, the most telling first ----

    @Test fun anOnlinePcShowsWhatIsKnownAndNothingElse() {
        assertEquals(
            listOf(PcFactKind.SESSION, PcFactKind.HOST, PcFactKind.LIBRARY, PcFactKind.LINK, PcFactKind.DEFAULT, PcFactKind.WAKE),
            PcCard.facts(online.copy(linkKbps = 460_000)),
        )
        // No library held, no link test, no default PC known: their boxes are not there
        assertEquals(listOf(PcFactKind.SESSION, PcFactKind.HOST, PcFactKind.WAKE), PcCard.facts(online.copy(apps = null, isDefault = null)))
    }

    @Test fun theHostNameIsOnlyAFactWhenTheUserNamedThePcDifferently() {
        assertFalse(PcFactKind.HOST_NAME in PcCard.facts(online))
        assertTrue(PcFactKind.HOST_NAME in PcCard.facts(online.copy(serverName = "DESKTOP-9KQ2L7M")))
    }

    @Test fun thereAreNeverMoreThanTwoRowsOfThree() {
        val all = PcCard.facts(online.copy(serverName = "DESKTOP-9KQ2L7M", linkKbps = 1))
        assertEquals(PcCard.FACTS, all.size)
        assertFalse("the host's own name is the first to go", PcFactKind.HOST_NAME in all)
    }

    @Test fun factsStandInEvenRows() {
        assertEquals(listOf(1, 1, 2, 3, 2, 3, 3), (0..6).map { factColumns(it) })
    }

    // ---- Buttons ----

    @Test fun anOnlinePcOpensItsLibraryAsThePrimaryAction() {
        assertEquals(listOf(PcActionKind.LIBRARY, PcActionKind.RENAME, PcActionKind.DEFAULT_OFF), PcCard.actions(online, PcContext.START))
        assertEquals(PcActionKind.DEFAULT_ON, PcCard.actions(online.copy(isDefault = false), PcContext.DEVICES).last())
    }

    @Test fun anAsleepPcWakesAndOneWithoutAMacSearchesWithNoFakeWake() {
        assertEquals(listOf(PcActionKind.WAKE, PcActionKind.RENAME), PcCard.actions(asleep, PcContext.START))
        assertEquals(listOf(PcActionKind.SEARCH, PcActionKind.RENAME), PcCard.actions(offlineNoMac, PcContext.DEVICES))
    }

    @Test fun theLibraryKnowsNoDefaultPcToChange() {
        assertEquals(listOf(PcActionKind.LIBRARY, PcActionKind.RENAME), PcCard.actions(online, PcContext.HOME))
    }

    // ---- Pages are values: an update of the same PC keeps the key, another PC changes it ----

    @Test fun pagesKeepTheirKeyOnAnUpdateAndChangeItAcrossPcs() {
        val calls = PcCallbacks({}, {}, {}, {}, {}, {})
        val a = PcPage(online, PcContext.START, calls)
        assertEquals(a.key, PcPage(online.copy(apps = 49), PcContext.START, calls).key)
        assertNotEquals(a.key, PcPage(online.copy(uuid = "uuid-other"), PcContext.START, calls).key)
        // The PIN page is a different page from the result: the turn shows the pairing moving on
        assertNotEquals(PinPage("u", "PC", "1234") {}.key, PairResultPage("u", "PC", {}, {}).key)
    }
}
