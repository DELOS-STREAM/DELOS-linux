package com.limelight.xbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.xbox.XboxStartContent.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The consoles on the start screen: what is kept, what the service says of them, and what the side shows. */
@RunWith(RobolectricTestRunner::class)
class XboxConsolesTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("xbox", Context.MODE_PRIVATE)

    @Before fun clean() { prefs.edit().clear().commit() }

    private fun console(id: String, power: String = "On", name: String = id, type: String = "XboxSeriesX", away: Boolean = false, wireless: Boolean = false) =
        XboxConsole(id, name, type, power, away, wireless)

    private fun XboxConsoleStore.names() = consoles.value.map { it.name }

    @Test fun theChosenConsolesSurviveARestartInTheirOrder() {
        val store = XboxConsoleStore(prefs)
        assertTrue(store.names().isEmpty())
        store.add(console("b"))
        store.add(console("a", type = "XboxOneX"))
        store.add(console("b", name = "again"))
        assertEquals(listOf("b", "a"), XboxConsoleStore(prefs).names())
        assertEquals("XboxOneX", XboxConsoleStore(prefs).consoles.value.last().type)
        prefs.edit().putString("consoles", "[{\"id\":1").commit()
        assertTrue("a damaged list is none", XboxConsoleStore(prefs).names().isEmpty())
    }

    @Test fun removingCanBeUndoneAtItsPlace() {
        val store = XboxConsoleStore(prefs)
        listOf("a", "b", "c").forEach { store.add(console(it)) }
        val undo = store.remove("b")
        assertEquals(listOf("a", "c"), store.names())
        undo()
        undo()
        assertEquals(listOf("a", "b", "c"), XboxConsoleStore(prefs).names())
        store.remove("unknown")()
        assertEquals(3, store.names().size)
        // Undone after another one went: at the end of what is left
        val last = store.remove("c")
        store.remove("a")
        last()
        assertEquals(listOf("b", "c"), store.names())
    }

    @Test fun clearingIsUndoneOnlyWhileNothingElseIsThere() {
        val store = XboxConsoleStore(prefs)
        store.add(console("a"))
        store.clear()()
        assertEquals(listOf("a"), store.names())
        val undo = store.clear()
        store.add(console("z"))
        undo()
        assertEquals(listOf("z"), store.names())
    }

    @Test fun aConsoleRenamedOnItselfGetsItsNewName() {
        val store = XboxConsoleStore(prefs)
        store.add(console("a", name = "Old"))
        store.add(console("b"))
        store.update(listOf(console("a", name = "New"), console("other")))
        assertEquals(listOf("New", "b"), XboxConsoleStore(prefs).names())
    }

    @Test fun everyStateAndModelOfTheServiceHasItsMeaning() {
        for ((power, status) in listOf("On" to XboxStatus.ON, "ConnectedStandby" to XboxStatus.ASLEEP, "Off" to XboxStatus.OFF, "Unknown" to XboxStatus.UNKNOWN, "Updating" to XboxStatus.UNKNOWN))
            assertEquals(power, status, XboxStatus.of(power))
        for ((type, name) in listOf("XboxSeriesX" to "XBOX Series X", "XboxSeriesS" to "XBOX Series S", "XboxOneX" to "XBOX One X", "XboxOneS" to "XBOX One S", "XboxOne" to "XBOX One", "Next" to "XBOX"))
            assertEquals(type, name, xboxModel(type))
    }

    @Test fun theListAndAFailedStartDecideWhatAKeptConsoleShows() {
        val kept = listOf("a", "b", "c").map { XboxKept(it, it, "XboxSeriesS") }
        assertEquals(List(3) { XboxStatus.UNKNOWN }, xboxEntries(kept, null, emptySet()).map { it.status })
        val listed = listOf(console("a", wireless = true), console("b", "ConnectedStandby", away = true, wireless = true), console("new"))
        val entries = xboxEntries(kept, listed, emptySet())
        // One the account does not list any more is not reachable, and the ones nobody chose stay out
        assertEquals(listOf(XboxStatus.ON, XboxStatus.ASLEEP, XboxStatus.UNREACHABLE), entries.map { it.status })
        assertEquals(listOf(setOf(XboxWarning.WIRELESS), setOf(XboxWarning.WIRELESS, XboxWarning.AWAY), emptySet()), entries.map { it.warnings })
        assertEquals(listOf("a", "a", "XBOX Series S"), entries.first().let { listOf(it.id, it.name, it.model) })
        assertEquals(XboxStatus.UNREACHABLE, xboxEntries(kept, listed, setOf("a")).first().status)
    }

    @Test fun theSideShowsSetupLoadingOrTheConsoles() {
        val kept = listOf(XboxKept("a", "a", "XboxSeriesX"))
        fun phase(state: XboxAccountState, consoles: List<XboxKept>) = XboxStartContent.of(state, consoles, cloud = false).phase
        assertEquals(Phase.LOADING, phase(XboxAccountState(), emptyList()))
        assertEquals("known consoles are there at once", Phase.READY, phase(XboxAccountState(), kept))
        assertEquals(Phase.SETUP, phase(XboxAccountState(signedIn = false), kept))
        assertEquals(Phase.LOADING, phase(XboxAccountState(signedIn = true, loading = true), emptyList()))
        assertEquals("a second request does not empty the side", Phase.READY, phase(XboxAccountState(signedIn = true, loading = true, listed = emptyList()), emptyList()))
        assertEquals("a failed one neither", Phase.READY, phase(XboxAccountState(signedIn = true, failure = XboxFailure.NO_NETWORK), emptyList()))
        assertTrue(XboxStartContent.of(XboxAccountState(signedIn = false), kept, cloud = false).consoles.isEmpty())
    }

    @Test fun aSignInThatMicrosoftEndedKeepsTheConsoles() {
        val kept = listOf(XboxKept("a", "a", "XboxSeriesX"))
        val ended = XboxAccountState(signedIn = false, failure = XboxFailure.SIGNED_OUT)
        val content = XboxStartContent.of(ended, kept, cloud = false)
        assertEquals(Phase.READY, content.phase)
        assertEquals(listOf(XboxStatus.UNKNOWN), content.consoles.map { it.status })
        assertEquals("nothing to keep", Phase.SETUP, XboxStartContent.of(ended, emptyList(), cloud = false).phase)
    }

    @Test fun theCloudIsNeverOneOfTheConsoles() {
        val kept = listOf(XboxKept("a", "a", "XboxSeriesX"))
        for (cloud in listOf(false, true)) {
            val content = XboxStartContent.of(XboxAccountState(signedIn = true), kept, cloud)
            assertEquals(cloud, content.cloud)
            assertEquals(listOf("a"), content.consoles.map { it.id })
        }
    }

    @Test fun nothingPersonalIsInWhatMayBeLogged() {
        assertFalse(Secrets.CONSOLE_NAME in "${XboxKept(Secrets.CONSOLE_ID, Secrets.CONSOLE_NAME, "XboxOne")}")
    }
}
