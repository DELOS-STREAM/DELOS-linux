package com.limelight.xbox

import com.limelight.shell.xbox.serverEntries
import com.limelight.shell.xbox.serverName
import com.limelight.shell.xbox.serverNote
import com.limelight.R
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The choice of the cloud's server: what is asked and when, the order, and what plays. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class XboxServersTest {
    private val clock = FakeClock()
    private val log = XboxLog {}
    private val service = FakeService(clock)
    private val store = FakeStore(Secrets.REFRESH).apply { account = "me" }
    private val tokens = XboxTokens(service, clock, store, log)
    private val names = listOf("AUSTRALIAEAST", "UKSOUTH", "WESTEUROPE", "NOWHERE", "SWEDENCENTRAL")
    private var streaming = false
    private val asked = ArrayList<String>()
    private var closed = 0
    private val waited = ArrayList<Long>()
    private var way: (String) -> Int? = { mapOf("AUSTRALIAEAST" to 280, "UKSOUTH" to 40, "WESTEUROPE" to 18, "SWEDENCENTRAL" to 31)[it] }
    private val ping = object : XboxPing {
        override fun ms(server: String): Int? { synchronized(asked) { asked += server }; return way(server) }
        override fun close() { closed++ }
    }
    private val servers = XboxLiveServers({ tokens }, store, clock, log, { streaming }, Dispatchers.Unconfined, { waited += it }) { ping }
    private val now get() = servers.state.value
    private val res = RuntimeEnvironment.getApplication().resources

    init {
        login(names)
    }

    private fun login(regions: List<String>) {
        service.override = { r, _ -> when (r.step) {
            "cloud login" -> FakeService.ok(json("gsToken" to Secrets.GS_TOKEN, "durationInSeconds" to 14_400, "offeringSettings" to json("regions" to
                regions.map { json("name" to it, "baseUri" to "https://${it.lowercase()}.xboxlive.com", "isDefault" to (it == "WESTEUROPE")) })))
            "free cloud login" -> FakeService.error(403, "OfferingAccessDenied")
            else -> null
        } }
    }

    @After fun rested() = XboxRegions.rested()

    @Test fun theLikelyNearestAreAskedFirstAndTheListEndsInTheOrderOfTheNumbers() = runBlocking {
        servers.measure()
        assertEquals("Microsoft's own, then by distance, an unknown place last", listOf("WESTEUROPE", "UKSOUTH", "SWEDENCENTRAL", "AUSTRALIAEAST", "NOWHERE"), asked)
        assertEquals(listOf("WESTEUROPE", "SWEDENCENTRAL", "UKSOUTH", "AUSTRALIAEAST", "NOWHERE"), now.servers)
        assertEquals("WESTEUROPE" to CloudServers.SILENT, now.automatic to now.ms["NOWHERE"])
        assertEquals("the free offer refuses this account and that says nothing", false, now.failed)
        assertEquals(1, closed)
        assertEquals("the last number is read first", listOf(XboxLiveServers.SETTLED_MS), waited)
        asked.clear()
        servers.measure()
        servers.opened()
        assertEquals("known numbers are not asked for again within the minute", emptyList<String>(), asked)
    }

    @Test fun theListIsSortedOnceAllAreInAndOldNumbersChangeInTheirPlaces() = runBlocking {
        servers.measure()
        val order = now.servers
        clock.sleep(XboxLiveServers.FRESH_MS)
        way = { mapOf("UKSOUTH" to 10, "WESTEUROPE" to 60)[it] ?: 90 }
        val seen = ArrayList<List<String>>()
        val old = way
        way = { seen += now.servers; assertEquals("the old numbers stay until the new ones come", names.toSet(), now.ms.keys); old(it) }
        servers.opened()
        assertEquals(listOf(order), seen.distinct())
        assertEquals(order to 10, now.servers to now.ms["UKSOUTH"])
        servers.arrange()
        assertEquals("the next opening has the new order", "UKSOUTH", now.servers.first())
    }

    @Test fun signedOutAsksNobody() = runBlocking {
        val out = XboxLiveServers({ XboxTokens(service, clock, FakeStore(), log) }, FakeStore(), clock, log, { false }, Dispatchers.Unconfined, { waited += it }) { ping }
        out.measure()
        out.opened()
        assertEquals(0 to 0, service.requests.size to asked.size)
        assertTrue(out.state.value.failed)
    }

    @Test fun leavingCutsOffWhatStillWaits() {
        val scope = CoroutineScope(Dispatchers.Default)
        val asking = CountDownLatch(1)
        val cut = CountDownLatch(1)
        val gone = CountDownLatch(1)
        val waiting = object : XboxPing {
            override fun ms(server: String): Int? { asking.countDown(); cut.await(5, TimeUnit.SECONDS); return null }
            override fun close() { cut.countDown() }
        }
        val slow = XboxLiveServers({ tokens }, store, clock, log, { false }, Dispatchers.IO, {}) { waiting }
        val page = scope.launch { try { slow.measure() } finally { gone.countDown() } }
        assertTrue(asking.await(5, TimeUnit.SECONDS))
        page.cancel()
        assertTrue("at once, not after its time", gone.await(1, TimeUnit.SECONDS) && cut.await(1, TimeUnit.SECONDS))
        assertEquals("what was cut off is no answer", emptyMap<String, Int>(), slow.state.value.ms)
        scope.cancel()
    }

    @Test fun aStreamAsksNobodyAndTheRestFollowsLater() = runBlocking {
        way = { if (it == "UKSOUTH") streaming = true; 5 }
        servers.measure()
        assertEquals(listOf("WESTEUROPE", "UKSOUTH"), asked)
        streaming = false
        way = { 7 }
        servers.measure()
        assertEquals("only those without a number", listOf("SWEDENCENTRAL", "AUSTRALIAEAST", "NOWHERE"), asked.drop(2))
        assertEquals(5 to 7, now.ms["UKSOUTH"] to now.ms["NOWHERE"])
    }

    @Test fun eightAtOnceAndNoMore() {
        login((1..19).map { "R$it" } + "WESTEUROPE")
        var running = 0
        var most = 0
        val all = CompletableDeferred<Unit>()
        val lock = Any()
        val counting = object : XboxPing {
            override fun ms(server: String): Int? {
                synchronized(lock) { running++; most = maxOf(most, running) }
                Thread.sleep(10)
                synchronized(lock) { running-- }
                return 1
            }
            override fun close() { all.complete(Unit) }
        }
        val many = XboxLiveServers({ tokens }, store, clock, log, { false }, Dispatchers.IO, {}) { counting }
        runBlocking { many.measure(); all.await() }
        assertEquals(XboxLiveServers.AT_ONCE to 20, most to many.state.value.ms.size)
    }

    @Test fun theChoicePlaysIsKeptForItsAccountAndFallsBackWhenItIsGoneOrRefuses() = runBlocking {
        servers.measure()
        servers.choose("UKSOUTH")
        assertEquals("UKSOUTH" to "UKSOUTH", store.server to now.plays)
        assertEquals("UKSOUTH", tokens.region(XboxOffering.CLOUD).name)
        assertNull(serverNote(now))
        tokens.refuse(tokens.region(XboxOffering.CLOUD))
        assertEquals("WESTEUROPE", tokens.region(XboxOffering.CLOUD).name)
        servers.leave()
        servers.measure()
        assertEquals("WESTEUROPE" to R.string.xbox_server_refused, now.plays to serverNote(now))
        servers.choose("UKSOUTH")
        assertEquals("chosen again it may try again", "UKSOUTH", now.plays)
        store.server = "GONE"
        servers.leave()
        servers.measure()
        assertEquals(true to "WESTEUROPE", now.gone to now.plays)
        assertEquals(R.string.xbox_server_gone, serverNote(now))
        servers.choose(null)
        assertNull(store.server)
    }

    @Test fun theListHasAutomaticOnTopAndSaysWhatEachIs() = runBlocking {
        fun entries() = serverEntries(res, now)
        assertEquals("before anything is known", listOf("Automatic" to null), entries().map { it.label to it.reading!!.text })
        servers.measure()
        assertEquals(listOf("Automatic · Western Europe · 18 ms", "Western Europe · null · 18 ms", "Sweden · null · 31 ms", "Southern Britain · null · 40 ms", "Australia, Sydney · null · 280 ms", "Nowhere · null · no answer"),
            entries().map { "${it.label} · ${it.detail} · ${it.reading!!.text}" })
        store.server = "GONE"
        servers.leave()
        servers.measure()
        assertEquals("shown, but not to be chosen", "Gone" to false, entries()[1].run { label to enabled })
        assertEquals("the room is the same whatever it says", 1, entries().mapNotNull { it.reading?.widest }.distinct().size)
    }

    @Test fun everyServerOfTheLoginHasAName() {
        // The login of 2026-12-28
        for (name in listOf("AUSTRALIAEAST", "AUSTRALIASOUTHEAST", "BRAZILSOUTH", "CENTRALINDIA", "CHILECENTRAL", "EASTUS", "EASTUS2", "JAPANEAST", "KOREACENTRAL", "MEXICOCENTRAL", "NORTHCENTRALUS",
            "SOUTHCENTRALUS", "SOUTHINDIA", "SWEDENCENTRAL", "UKSOUTH", "WESTEUROPE", "WESTUS", "WESTUS2", "WESTUS3")) {
            assertTrue(name, serverName(res::getString, Locale.ENGLISH, name) != name)
            assertEquals("$name has a place", listOf(name, "WHO"), XboxPlaces.near("WESTEUROPE", listOf("WHO", name)))
        }
    }

    @Test fun aServerThatIsNotOfferedHasAReadableNameToo() {
        fun name(id: String, language: String = "en") = serverName(res::getString, Locale(language), id)
        assertEquals(listOf("Norway, Oslo", "Ireland", "USA, Iowa"), listOf("NORWAYEAST", "NorthEurope", "CENTRALUS").map { name(it) })
        assertEquals("Norsko, Oslo", name("NORWAYEAST", "cs"))
        assertEquals("nobody knows them", listOf("Mars Central 2", "West US 9", "North Moon", "Atlantis"), listOf("MARSCENTRAL2", "WESTUS9", "NORTHMOON", "ATLANTIS").map { name(it) })
    }

    @Test fun eachAccountHasItsOwnChoice() {
        val prefs = XboxPrefs.prefs(RuntimeEnvironment.getApplication())
        XboxPrefs.setServer(prefs, "a", "UKSOUTH")
        assertEquals("UKSOUTH" to null, XboxPrefs.server(prefs, "a") to XboxPrefs.server(prefs, "b"))
        XboxPrefs.setServer(prefs, "a", null)
        assertNull(XboxPrefs.server(prefs, "a"))
    }

    @Test fun theWayIsAConnectionAndARefusedOneIsAnAnswerToo() {
        val here = InetAddress.getByName("127.0.0.1")
        val open = ServerSocket(0, 5, here)
        XboxAzurePing().use { ping ->
            assertTrue(ping.ms(here, open.localPort)!! >= 1)
            open.close()
            assertTrue(ping.ms(here, open.localPort)!! >= 1)
            assertNull("no name of a host", ping.ms("a.b"))
        }
        XboxAzurePing().run { close(); assertNull("closed", ms(here, open.localPort)) }
    }
}
