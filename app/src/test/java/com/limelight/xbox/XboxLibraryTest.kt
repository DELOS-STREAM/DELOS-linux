package com.limelight.xbox

import com.google.gson.JsonObject
import com.limelight.online.HttpsAnswer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.test.core.app.ApplicationProvider
import com.limelight.shell.data.CompletionTime
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.HdrEvidence
import com.limelight.shell.data.MetadataCandidate
import com.limelight.shell.data.MetadataProviders
import java.io.IOException
import java.time.LocalDate

/** The cloud library against a scripted service, catalogue and picture host. Calls run where they are made: what a function starts is over when it returns. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class XboxLibraryTest {
    @get:Rule val folder = TemporaryFolder()
    private val clock = FakeClock()
    private val service = FakeService(clock)
    private val store = FakeStore(refreshToken = Secrets.REFRESH)
    private val lines = ArrayList<String>()
    private val log = XboxLog { lines += it }
    private var thrown: Throwable? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + CoroutineExceptionHandler { _, e -> thrown = e })
    private val tokens = XboxTokens(service, clock, store, log)
    private var wall = System.currentTimeMillis()
    private var streaming = false
    private var metered = false
    private var language = "cs-CZ"

    // ---- The service ----

    private class Game(val id: String, val playable: Boolean = false, var cover: String? = "//store-images.s-microsoft.com/image/apps.$id.1.cover", var name: String = "Game $id")
    private var games = listOf(Game("GAME1", playable = true), Game("GAME2"), Game("GAME3", playable = true), Game("GAME4"))
    private var recent = listOf("GAME3")
    private var shelves = mapOf(XboxCatalog.NEW to listOf("game4", "ELSEWHERE"), XboxCatalog.LEAVING to emptyList(), XboxCatalog.POPULAR to listOf("GAME1", "GAME2"))
    private var special: (XboxRequest) -> HttpsAnswer? = { null }
    private var time: () -> Pair<Int, ByteArray> = { 404 to ByteArray(0) }
    private val fetched = ArrayList<String>()
    private var fetch: (String) -> ByteArray = { JPEG }

    private fun title(g: Game, played: String? = null) = json("titleId" to "T${g.id}", "details" to json("productId" to g.id.lowercase(), "hasEntitlement" to g.playable,
        "userSubscriptions" to listOf("XGPSTARTER"), "supportedInputTypes" to listOf("Controller") + if (g.id == "GAME1") listOf("NativeTouch") else emptyList())).apply {
        played?.let { add("titleHistory", json("lastTimePlayed" to it)) }
    }

    private fun asked(r: XboxRequest) = parseObject(r.body!!)!!.getAsJsonArray("Products").map { it.asString }

    private fun record(g: Game): JsonObject = json("ProductTitle" to g.name, "PublisherName" to "Somebody", "DeveloperName" to "Someone", "LocalizedCategories" to listOf("Bojové\u00a0hry"),
        "ProductDescription" to "Long", "OriginalReleaseDate" to "2026-06-11T15:00:00Z", "Attributes" to listOf(json("Name" to "SinglePlayer", "LocalizedName" to "jeden hráč"), json("Name" to "XblLocalCoop", "LocalizedName" to "spolupráce  (2)")),
        "Image_Hero" to json("URL" to "//store-images.s-microsoft.com/image/wide.${g.id}"), "Screenshots" to listOf(json("URL" to "//store-images.s-microsoft.com/image/shot.${g.id}")),
        "ContentRating" to json("LongName" to "PEGI 12", "Description" to "Od dvanácti let", "Age" to 12, "LocalizedDescriptors" to listOf("Násilí")),
        "Trailers" to listOf(json("Caption" to "First", "FormatURL" to json("Hls" to "https://cdn.trailers.xboxservices.com/a.m3u8"), "PreviewImageURL" to "https://store-images.s-microsoft.com/image/poster"), json("Caption" to "No stream"))).apply {
        g.cover?.let { add("Image_Poster", json("URL" to it)) }
    }

    init {
        service.override = { r, _ -> special(r) ?: when (r.step) {
            "free cloud login" -> FakeService.error(403, "OfferingAccessDenied")
            "titles" -> FakeService.ok(json("results" to games.map(::title)))
            "recent titles" -> FakeService.ok(json("results" to recent.map { id -> title(Game(id), "2026-12-28T15:39:00Z") }))
            "title names", "game details" -> FakeService.ok(json("Products" to JsonObject().apply { asked(r).forEach { id -> games.firstOrNull { it.id == id }?.let { add(id, record(it)) } } }))
            "shelf" -> HttpsAnswer(200, json("a" to listOf<Any>(json("title" to "Shelf")) + shelves.getValue(r.url.substringAfter("id=").substringBefore('&')).map { json("id" to it) }).get("a").toString())
            else -> null
        } }
    }

    /** The blocking calls that wait while this is set, in place of running at once. */
    private var held: ArrayDeque<Runnable>? = null
    private val io = object : kotlinx.coroutines.CoroutineDispatcher() {
        override fun isDispatchNeeded(context: kotlin.coroutines.CoroutineContext) = held != null
        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { held?.add(block) ?: block.run() }
    }
    private fun letGo() { while (true) held!!.removeFirstOrNull()?.run() ?: break }

    private val waiting = ArrayList<CompletableDeferred<Unit>>()
    private fun library() = XboxLiveLibrary(scope, service, { tokens }, store, XboxLibraryStore(folder.root, log), { url, _ -> fetched += url; XboxPictureFile(fetch(url), null) },
        { XboxPlayTime(tokens, log, { wall }) { _, _ -> time() } }, clock, log, { language }, { streaming }, { metered }, facts, played, io, { wall }, { CompletableDeferred<Unit>().also(waiting::add).await() })

    // ---- The PC side's sources ----

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val played = XboxPlayed.store(context)
    private var entries = listOf<MetadataCandidate>()
    private var companies = "Someone"
    private var sourceDown = false
    private val looked = ArrayList<String>()
    /** Where the sources are asked; a thread of its own where a test holds an answer back. */
    private var asking: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined
    private val facts by lazy { XboxGameFacts(GameMetadataStore(java.io.File(folderOfFacts(), "facts"), { context.getSharedPreferences("facts", 0) }, object : MetadataProviders {
        override val proxyAvailable = true
        private fun <T> asked(what: String, answer: T): T { looked += what; if (sourceDown) throw IOException("offline"); return answer }
        override fun search(query: String) = asked("search $query", entries)
        override fun game(id: Long) = error("only for a match by hand")
        override fun hdr(candidate: MetadataCandidate): HdrEvidence = error("not for the cloud")
        override fun steamTags(candidate: MetadataCandidate): List<String> = error("not for the cloud")
        override fun completion(candidate: MetadataCandidate) = timeWaits.await().let { asked("time", CompletionTime(1, candidate.name, 5 * 3600L + 90, "https://example.com")) }
        override fun details(id: Long) = asked("details", json("id" to id, "name" to "Any", "rating" to 81.4, "ratingCount" to 210, "criticRating" to 77.6, "criticRatingCount" to 9,
            "companies" to listOf(json("name" to companies, "developer" to true))).toString())
    }, { wall }, asking, Dispatchers.Unconfined)) }
    private fun folderOfFacts() = java.nio.file.Files.createTempDirectory("facts").toFile().also { it.deleteOnExit() }

    /** Ends the waits of a pause. */
    private fun goOn() = waiting.toList().also { waiting.clear() }.forEach { it.complete(Unit) }

    private fun covers() = fetched.filter { "cover" in it }.map { it.substringAfter("apps.").substringBefore(".1") }
    private fun later(ms: Long) { wall += ms; clock.sleep(ms) }

    @After fun nothingSecretWasLogged() {
        scope.cancel()
        thrown?.let { throw it }
        for (secret in Secrets.all + listOf("GAME1", "TGAME1", "Game GAME1")) assertFalse("$secret in $lines", lines.any { secret in it })
    }

    // ---- Opening ----

    @Test fun theFirstOpeningTakesThreeStepsAndShowsEverything() {
        time = { 200 to playTime(left = 592 * 60, most = 36_000) }
        val library = library()
        val steps = ArrayList<CloudOpening>()
        fun look() { library.state.value.opening?.let(steps::add) }
        special = { look(); null }
        fetch = { look(); JPEG }
        library.shown()
        assertEquals(listOf(CloudStep.TITLES, CloudStep.NAMES, CloudStep.COVERS), steps.map { it.step }.distinct())
        assertEquals("names of all, covers of what can be played", listOf(4, 2), listOf(CloudStep.NAMES, CloudStep.COVERS).map { s -> steps.last { it.step == s }.total })
        val now = library.state.value
        assertNull(now.opening)
        assertEquals(CloudAccess.ALLOWED, now.access)
        assertEquals("Game Pass Starter Edition", now.plan)
        assertEquals(CloudTime(592, 600, resets = CloudReset.MONTHLY), now.time)
        assertEquals(listOf("GAME1", "GAME3"), now.playable.map { it.id })
        val first = now.byId.getValue("GAME1")
        assertEquals(listOf("Game GAME1", "Somebody", "Bojové hry", "xgpuweb TGAME1"), listOf(first.name, first.publisher, first.categories.single(), first.target.text))
        assertTrue(first.touch && !now.byId.getValue("GAME2").touch)
        assertEquals("from the full records, which follow the covers", setOf(CloudPlayers.SOLO, CloudPlayers.LOCAL) to LocalDate.of(2026, 6, 11), first.players to first.released)
        assertEquals(listOf(CloudPlayed("GAME3", 1_798_472_340_000L)), now.recent)
        assertEquals("only games of the lists, whatever their case", listOf(listOf("GAME4"), emptyList(), listOf("GAME1", "GAME2")), listOf(now.new, now.leaving, now.popular))
        assertEquals("the playable ones first", listOf("GAME1", "GAME3", "GAME2", "GAME4"), covers())
        assertTrue(now.ahead!!.finished)
        assertNotNull(library.kept(first.cover!!, CloudPicture.COVER))
        assertEquals("https://store-images.s-microsoft.com/image/apps.GAME1.1.cover?w=480&format=jpg", fetched.first())
    }

    @Test fun theNextRunHasItAllAtOnceAndAsksOnlyForWhatChanged() {
        library().shown()
        service.requests.clear()
        fetched.clear()
        val next = library()
        next.shown()
        assertEquals("nothing is asked in the first minutes", emptyList<String>(), service.steps())
        assertEquals(4, next.state.value.games.size)
        assertEquals(setOf(CloudPlayers.SOLO, CloudPlayers.LOCAL), next.state.value.games.first().players)
        // One came, one went
        games = games.drop(1) + Game("GAME5", playable = true)
        later(XboxLiveLibrary.FRESH_MS)
        next.shown()
        assertEquals(listOf("GAME2", "GAME3", "GAME4", "GAME5"), next.state.value.games.map { it.id })
        assertEquals("only the new game's name", listOf(listOf("GAME5")), service.requests.filter { it.step == "title names" }.map(::asked))
        assertEquals(listOf(listOf("GAME5")), service.requests.filter { it.step == "game details" }.map(::asked))
        assertEquals(listOf("GAME5"), covers())
        assertFalse("the cover of the game that left is gone", folder.root.walk().any { "GAME1" in it.name })
        assertFalse(next.state.value.checking)
    }

    @Test fun onceADayAllNamesAreAskedForAndAChangedCoverComes() {
        val library = library()
        library.shown()
        fetched.clear()
        games[1].cover = "//store-images.s-microsoft.com/image/apps.GAME2.1.cover2"
        games[1].name = "Renamed"
        later(XboxLiveLibrary.FRESH_MS)
        library.shown()
        assertEquals("Game GAME2", library.state.value.byId.getValue("GAME2").name)
        later(XboxLiveLibrary.NAMES_FRESH_MS)
        library.shown()
        assertEquals("Renamed", library.state.value.byId.getValue("GAME2").name)
        assertEquals(1, fetched.size)
    }

    // ---- What can go wrong ----

    @Test fun theStartScreenLearnsThePlanAndTheHoursWithoutTheCatalogue() {
        val library = library()
        library.glance()
        assertEquals(CloudAccess.ALLOWED to "Game Pass Starter Edition", library.state.value.run { access to plan })
        assertTrue(library.state.value.games.isEmpty())
        assertNull("no loader for it", library.state.value.opening)
        fun steps() = service.requests.map { it.step }
        assertTrue("${steps()}", steps().none { it == "title names" || it == "game details" || it == "shelf" })
        val asked = steps().size
        library.glance()
        assertEquals("not again within the minute", asked, steps().size)
        library.shown()
        assertEquals("the dashboard still opens it all", 4, library.state.value.games.size)
    }

    @Test fun aDashboardOpenedRightAfterTheStartScreenIsNotForgotten() {
        val library = library()
        library.resume()
        library.glance()
        library.shown()
        assertEquals(4, library.state.value.games.size)
        val known = library.state.value
        later(11 * 60_000L)
        special = { r -> if (r.step == "titles") throw XboxException(XboxFailure.NO_NETWORK, r.step) else null }
        library.glance()
        assertEquals("without a connection all stays, and nothing says otherwise", known.copy(ahead = null), library.state.value.copy(ahead = null))
    }

    @Test fun aFailedOpeningSaysSoAndTheWishTriesAgain() {
        special = { r -> if (r.step == "titles") throw IOException("offline") else null }
        val library = library()
        library.shown()
        assertEquals(XboxFailure.NO_NETWORK, library.state.value.failure)
        assertEquals("the page says how far it came", CloudStep.TITLES, library.state.value.opening?.step)
        library.shown()
        assertEquals("not at every showing", 1, service.count("titles"))
        special = { null }
        library.refresh()
        assertNull(library.state.value.failure)
        assertNull(library.state.value.opening)
        assertEquals(4, library.state.value.games.size)
    }

    @Test fun afterAStreamTheHoursAndTheGamesPlayedLastAreAskedForAgain() {
        time = { 200 to playTime(left = 592 * 60, most = 36_000) }
        val library = library()
        library.shown()
        goOn()
        val before = service.count("title names")
        recent = listOf("GAME1")
        time = { 200 to playTime(left = 500 * 60, most = 36_000) }
        streaming = true
        played.add(XboxPlayed.key(store.account, "GAME1")!!, 90_000)
        val hours = library.hours { 90_000 }
        goOn()
        assertEquals("nothing is asked for during a stream", 592, library.state.value.time!!.leftMinutes)
        streaming = false
        hours.end()
        library.shown()
        scope.launch { library.awaitCount() }
        after(XboxLiveLibrary.COUNTED_MS)
        assertEquals(500, library.state.value.time!!.leftMinutes)
        assertEquals(listOf("GAME1"), library.state.value.recent.map { it.id })
        assertEquals("not the whole check", before, service.count("title names"))
    }

    @Test fun theOwnCountStandsUntilMicrosoftCountedTheStream() {
        val counted = wall / 1000 - 9_000
        time = { 200 to playTime(left = 592 * 60, most = 36_000, counted = counted) }
        val library = library()
        library.shown()
        goOn()
        var ms = 0L
        streaming = true
        val hours = library.hours { ms }
        ms = 40 * 60_000L
        hours.end()
        assertEquals("at once, before Microsoft is asked", 552, library.state.value.time!!.leftMinutes)
        streaming = false
        after(XboxLiveLibrary.COUNTED_MS)
        library.glance()
        goOn()
        library.refresh()
        goOn()
        assertEquals("the old answer does not bring the old hours back", 552, library.state.value.time!!.leftMinutes)
        time = { 200 to playTime(left = 551 * 60, most = 36_000, counted = counted + 9_000) }
        library.refresh()
        goOn()
        assertEquals(551, library.state.value.time!!.leftMinutes)
    }

    /** The next wait of the library ends after [ms]. */
    private fun after(ms: Long) { later(ms); goOn() }

    private fun played(library: XboxLiveLibrary, minutes: Int) {
        streaming = true
        val hours = library.hours { minutes * 60_000L }
        streaming = false
        hours.end()
    }

    @Test fun anOpenLibraryAsksTwiceForTheHoursOfTheLastGame() {
        val counted = wall / 1000 - 7_200
        var asked = 0
        var answer = playTime(left = 592 * 60, most = 36_000, counted = counted)
        time = { asked++; 200 to answer }
        val library = library()
        library.shown()
        goOn()
        val checks = service.count("titles")
        val page = scope.launch { library.awaitCount() }
        val before = asked
        played(library, 5)
        library.refresh()
        assertEquals("Microsoft has not counted it that soon", before to 587, asked to library.state.value.time!!.leftMinutes)
        after(XboxLiveLibrary.COUNTED_MS)
        assertEquals("not counted yet", before + 1 to 587, asked to library.state.value.time!!.leftMinutes)
        assertTrue("$lines", "play time in the library: ${587 * 60} s left were shown, the own count stays" in lines)
        answer = playTime(left = 586 * 60, most = 36_000, counted = wall / 1000 + 30)
        after(XboxLiveLibrary.COUNTED_LATER_MS - XboxLiveLibrary.COUNTED_MS)
        assertEquals(before + 2 to 586, asked to library.state.value.time!!.leftMinutes)
        assertTrue("$lines", "play time: ${586 * 60} s left of 36000 s, counted 30 s ago" in lines)
        assertTrue("$lines", "play time in the library: ${587 * 60} s left were shown, the answer is taken" in lines)
        repeat(3) { after(XboxLiveLibrary.COUNTED_LATER_MS) }
        assertEquals("then it is known", before + 2, asked)
        assertEquals("only the hours, but for the wish", checks + 1, service.count("titles"))
        played(library, 5)
        repeat(4) { after(XboxLiveLibrary.COUNTED_LATER_MS) }
        assertEquals("the next game has its own two, of which one was enough so late", before + 3 to 581, asked to library.state.value.time!!.leftMinutes)
        page.cancel()
    }

    @Test fun aLibraryThatWasLeftAsksWhenItIsOpenedAgain() {
        var asked = 0
        time = { asked++; 200 to playTime(left = 592 * 60, most = 36_000, counted = 5) }
        val library = library()
        library.shown()
        goOn()
        val before = asked
        val page = scope.launch { library.awaitCount() }
        played(library, 5)
        page.cancel()
        repeat(3) { after(60_000) }
        assertEquals("nobody looks", before, asked)
        time = { asked++; throw IOException("offline") }
        scope.launch { library.awaitCount() }.cancel()
        assertEquals("a call that fails changes nothing", before + 1 to 587, asked to library.state.value.time!!.leftMinutes)
        time = { asked++; 200 to playTime(left = 587 * 60, most = 36_000, counted = 500) }
        scope.launch { library.awaitCount() }.cancel()
        assertEquals(before + 2 to 500L, asked to library.state.value.time!!.countedAt)
        scope.launch { library.awaitCount() }.cancel()
        assertEquals(before + 2, asked)
    }

    @Test fun anAnswerThatNeverCountsTheStreamWinsAfterAWhile() {
        time = { 200 to playTime(left = 592 * 60, most = 36_000, counted = 5) }
        val library = library()
        library.shown()
        goOn()
        library.hours { 40 * 60_000L }.apply { take(library.state.value.time) }.end()
        goOn()
        clock.sleep(XboxLiveLibrary.COUNT_HOLDS_MS)
        library.refresh()
        goOn()
        assertEquals(592, library.state.value.time!!.leftMinutes)
    }

    @Test fun aLookDuringAStreamAsksOnlyForTheHours() {
        time = { 200 to playTime(left = 592 * 60, most = 36_000, counted = 5) }
        val library = library()
        library.shown()
        goOn()
        val titles = service.count("titles")
        val hours = library.hours { 0 }
        time = { 200 to playTime(left = 300 * 60, most = 36_000, counted = wall / 1000) }
        hours.look()
        assertEquals(300, hours.time!!.leftMinutes)
        clock.sleep(XboxHours.ASK_MS)
        time = { throw IOException("offline") }
        hours.look()
        assertEquals("no answer: the last value goes on", 300, hours.time!!.leftMinutes)
        assertEquals(titles, service.count("titles"))
    }

    @Test fun onePassingRefusalIsNotNoPlan() {
        val library = library()
        library.shown()
        clock.sleep(5 * 60 * 60_000L)
        // The free offering always refuses this account; the paid one only now
        special = { r -> if (r.step == "cloud login") HttpsAnswer(429, "") else null }
        library.refresh()
        assertEquals(CloudAccess.ALLOWED to 4, library.state.value.run { access to games.size })
        assertNotNull(library.state.value.failure)
    }

    @Test fun theStartScreenLearnsThatThereIsNoPlanAndTheLibraryGoesOn() {
        special = { r -> if (r.step in setOf("cloud login", "free cloud login")) FakeService.error(403, "OfferingAccessDenied") else null }
        val library = library()
        library.glance()
        assertEquals(CloudAccess.NO_PLAN, library.state.value.access)
        special = { null }
        later(XboxLiveLibrary.FRESH_MS)
        library.shown()
        assertEquals(4, library.state.value.games.size)
        assertNotNull("what is done for one game still works", runBlocking { library.details("GAME1") })
    }

    @Test fun aSignedOutLibrarySaysSo() {
        val library = library()
        tokens.signOut()
        library.shown()
        assertEquals(XboxFailure.SIGNED_OUT, library.state.value.failure)
    }

    @Test fun aFailedCheckLeavesTheLibraryAsItIs() {
        val library = library()
        library.shown()
        for (answer in listOf<(XboxRequest) -> HttpsAnswer?>({ throw IOException("offline") }, { HttpsAnswer(503, "") }, { r -> if (r.step == "titles") FakeService.ok(json("results" to emptyList<String>())) else null })) {
            special = answer
            later(XboxLiveLibrary.FRESH_MS)
            library.refresh()
            assertNotNull(library.state.value.failure)
            assertEquals(4, library.state.value.games.size)
            assertFalse(library.state.value.checking)
        }
        assertEquals("and so it is after a restart", 4, library().also { special = { null }; it.resume() }.state.value.games.size)
    }

    @Test fun aLoginWithAFaultTakesNoGamesAway() {
        val library = library()
        library.shown()
        special = { r -> when (r.step) {
            "cloud login" -> HttpsAnswer(503, "")
            "free cloud login" -> FakeService.ok(json("gsToken" to Secrets.GS_TOKEN, "market" to "CZ", "durationInSeconds" to 14_400, "offeringSettings" to json("regions" to listOf(json("name" to "First", "baseUri" to "https://first.xboxlive.com/", "isDefault" to true)))))
            "titles" -> FakeService.ok(json("results" to listOf(title(Game("FREE")))))
            else -> null
        } }
        clock.sleep(5 * 60 * 60_000L)
        later(XboxLiveLibrary.FRESH_MS)
        library.refresh()
        assertEquals(XboxFailure.SERVICE_DOWN, library.state.value.failure)
        assertEquals(4, library.state.value.games.size)
        assertNotNull(library.kept(library.state.value.games.first().cover!!, CloudPicture.COVER))
    }

    /** Another language: the covers are there, its lists are not. A login that did not work this once must not cost the covers of its games. */
    @Test fun aLoginWithAFaultDeletesNoCoversWithoutListsEither() {
        val library = library()
        library.shown()
        val covers = library.state.value.games.map { it.cover!! }
        fun free(vararg listed: Game) = { r: XboxRequest -> when (r.step) {
            "free cloud login" -> FakeService.ok(json("gsToken" to Secrets.GS_TOKEN, "market" to "CZ", "durationInSeconds" to 14_400, "offeringSettings" to json("regions" to listOf(json("name" to "First", "baseUri" to "https://first.xboxlive.com/", "isDefault" to true)))))
            "titles" -> FakeService.ok(json("results" to listed.map { title(it) }))
            else -> null
        } }
        games += Game("FREE")
        clock.sleep(5 * 60 * 60_000L)
        later(XboxLiveLibrary.FRESH_MS)
        language = "de-DE"
        special = { r -> if (r.step == "cloud login") HttpsAnswer(503, "") else free(Game("FREE"))(r) }
        library.shown()
        assertEquals(listOf("FREE"), library.state.value.games.map { it.id })
        assertNull("not the whole library: it is asked for again soon", library.state.value.checkedAt)
        assertTrue(covers.all { library.kept(it, CloudPicture.COVER) != null })
        special = { null }
        later(XboxLiveLibrary.AGAIN_MS)
        library.shown()
        assertEquals(5, library.state.value.games.size)
        assertNotNull(library.state.value.checkedAt)
    }

    private fun picture(n: Int) = "https://store-images.s-microsoft.com/image/ask.$n"

    /** What several places ask for at once is one picture and one turn; the limit stays what it is. */
    @Test fun noMoreThanSixPicturesAreOnTheirWay() {
        val library = library()
        held = ArrayDeque()
        for (n in 1..3) repeat(3) { scope.launch { library.picture(picture(n), CloudPicture.SHOT) } }
        assertEquals(3, held!!.size)
        for (n in 4..12) scope.launch { library.picture(picture(n), CloudPicture.SHOT) }
        assertEquals(6, held!!.size)
        letGo()
        assertEquals(12, fetched.size)
    }

    @Test fun thoseWhoWaitedWhenTheAccountWentCostNoTurn() {
        val library = library()
        held = ArrayDeque()
        for (n in 1..12) scope.launch { library.picture(picture(n), CloudPicture.SHOT) }
        scope.launch { library.forget() }
        letGo()
        for (n in 21..32) scope.launch { library.picture(picture(n), CloudPicture.SHOT) }
        assertEquals(6, held!!.size)
        letGo()
    }

    @Test fun aSignInThatIsOverTakesItsListsAlong() {
        val library = library()
        library.shown()
        clock.sleep(5 * 60 * 60_000L)
        special = { r -> if (r.step == "token renewal") FakeService.error(400, "invalid_grant") else null }
        library.refresh()
        assertEquals(CloudLibrary(failure = XboxFailure.SIGNED_OUT), library.state.value)
        assertFalse(folder.root.walk().any { it.name.startsWith("lists-") })
    }

    @Test fun anotherAccountDoesNotSeeTheListsThatWereKept() {
        library().shown()
        store.account = "another"
        streaming = true
        special = { throw IOException("offline") }
        val next = library()
        next.resume()
        assertTrue(next.state.value.games.isEmpty())
        assertFalse(folder.root.walk().any { it.name.startsWith("lists-") })
    }

    @Test fun shelvesAndHoursThatDoNotComeStopNothing() {
        special = { r -> if (r.step in setOf("shelf", "recent titles")) HttpsAnswer(404, "") else null }
        val library = library()
        library.shown()
        val now = library.state.value
        assertNull(now.failure)
        assertEquals(listOf(4, 0, 0, 0), listOf(now.games.size, now.recent.size, now.new.size, now.popular.size))
        assertNull(now.time)
    }

    @Test fun namesThatDidNotComeAreAskedForAtTheNextShowing() {
        games = (1..60).map { Game("GAME$it", playable = it == 1) }
        shelves = shelves.mapValues { emptyList() }
        recent = emptyList()
        special = { r -> if (r.step == "title names" && asked(r).size < XboxCatalog.AT_ONCE) HttpsAnswer(504, "") else null }
        val library = library()
        library.shown()
        assertEquals("a game without a name is not shown", XboxCatalog.AT_ONCE, library.state.value.games.size)
        special = { null }
        later(XboxLiveLibrary.AGAIN_MS)
        library.shown()
        assertEquals(60, library.state.value.games.size)
    }

    /** After a new sign-in the lists are gone and the covers are not: names that broke off must not take them along. */
    @Test fun aFetchOfNamesThatBreaksOffKeepsTheCovers() {
        games = (1..60).map { Game("GAME$it", playable = it == 1) }
        shelves = shelves.mapValues { emptyList() }
        recent = emptyList()
        library().run { shown(); runBlocking { forget() } }
        fun kept() = java.io.File(folder.root, "pictures/cover").list()!!.size
        assertEquals(60, kept())
        special = { r -> if (r.step == "title names" && asked(r).size < XboxCatalog.AT_ONCE) throw IOException("offline") else null }
        val library = library()
        library.shown()
        assertEquals(XboxCatalog.AT_ONCE, library.state.value.games.size)
        assertEquals("nothing to fetch again", 60, kept())
    }

    @Test fun anAccountWithoutTheCloudIsToldWhyAndKeepsNothing() {
        val library = library()
        library.shown()
        for ((answer, access) in listOf(FakeService.error(403, "OfferingAccessDenied") to CloudAccess.NO_PLAN, HttpsAnswer(404, "") to CloudAccess.NOT_IN_COUNTRY)) {
            special = { r -> if (r.step in setOf("cloud login", "free cloud login")) answer else null }
            clock.sleep(5 * 60 * 60_000L)
            library.refresh()
            assertEquals(access, library.state.value.access)
            assertTrue(library.state.value.games.isEmpty())
            assertNull(library.state.value.failure)
        }
        assertFalse(folder.root.walk().any { it.name.startsWith("lists-") })
    }

    // ---- Ahead ----

    @Test fun nothingIsFetchedAheadDuringAStreamOrOnAMeteredNetwork() {
        metered = true
        val library = library()
        library.shown()
        assertEquals("only what is on the screen comes, when it is asked for", emptyList<String>(), covers())
        assertNotNull(runBlocking { library.picture(library.state.value.byId.getValue("GAME2").cover!!, CloudPicture.COVER) })
        assertEquals(CloudAhead(0, 4, CloudPause.METERED), library.state.value.ahead)
        metered = false
        streaming = true
        goOn()
        assertEquals(CloudAhead(1, 4, CloudPause.STREAM), library.state.value.ahead)
        goOn()
        assertEquals("still", CloudPause.STREAM, library.state.value.ahead?.pause)
        streaming = false
        goOn()
        assertEquals(CloudAhead(4, 4), library.state.value.ahead)
        assertEquals("nothing twice", 4, covers().size)
        assertEquals(1, service.count("game details"))
    }

    @Test fun whatIsOnTheScreenComesFirst() {
        streaming = true
        val library = library()
        library.shown()
        library.visible(listOf("GAME4", "GAME1"))
        streaming = false
        goOn()
        assertEquals(listOf("GAME4", "GAME1"), covers().take(2))
    }

    @Test fun aLostConnectionWaitsAndAMissingPictureDoesNot() {
        games = (1..12).map { Game("GAME$it", playable = it == 1) }
        shelves = shelves.mapValues { emptyList() }
        recent = emptyList()
        fetch = { url -> if ("GAME1." in url) JPEG else throw IOException("offline") }
        val library = library()
        library.shown()
        assertEquals(CloudAhead(1, 12, CloudPause.NO_NETWORK), library.state.value.ahead)
        // Back, but one cover is no picture
        fetch = { url -> if ("GAME7." in url) "<html>".toByteArray() else JPEG }
        later(XboxLiveLibrary.OFFLINE_MS)
        goOn()
        assertEquals(CloudAhead(11, 11), library.state.value.ahead)
        assertNull(library.kept(library.state.value.byId.getValue("GAME7").cover!!, CloudPicture.COVER))
    }

    /** The host's "there is none" is no lost connection, or the same covers would be asked for as long as the app lives. */
    @Test fun manyMissingCoversHoldNothingUp() {
        games = (1..20).map { Game("GAME$it", playable = it < 9) }
        shelves = shelves.mapValues { emptyList() }
        recent = emptyList()
        fetch = { url -> if (Regex("GAME[1-8]\\.").containsMatchIn(url)) throw XboxNoPicture(404) else if ("GAME9." in url) throw XboxNoPicture(503) else JPEG }
        val library = library()
        library.shown()
        assertEquals(CloudAhead(11, 11), library.state.value.ahead)
        assertEquals("one that had a fault is asked for twice", 2, covers().count { it == "GAME9" })
        assertEquals("the records came as well", 1, service.count("game details"))
        assertTrue(library.state.value.games.all { it.released != null })
    }

    /** A host that wants fewer questions gets fewer, each time for longer, and the covers come once it answers. */
    @Test fun aHostThatRefusesForNowIsLeftAloneForAWhile() {
        games = (1..20).map { Game("GAME$it") }
        shelves = shelves.mapValues { emptyList() }
        recent = emptyList()
        fetch = { throw XboxNoPicture(429) }
        val library = library()
        library.shown()
        assertEquals("six refusals, and what the other workers had begun", 6 + 5, covers().size)
        fun asksAfter(ms: Long): Boolean { val before = covers().size; later(ms); goOn(); return covers().size > before }
        assertTrue(asksAfter(XboxLiveLibrary.OFFLINE_MS))
        assertFalse("the second pause is longer", asksAfter(XboxLiveLibrary.OFFLINE_MS))
        fetch = { JPEG }
        assertTrue(asksAfter(XboxLiveLibrary.OFFLINE_MS))
        assertEquals(CloudAhead(20, 20), library.state.value.ahead)
    }

    /** Holding Down through covers that are not there: what scrolled away is not fetched, what shows now is next. */
    @Test fun aGridThatRunsAsksForWhatItShowsNow() = runBlocking {
        val turns = NewestFirst(2)
        val got = ArrayList<Int>()
        val asks = (1..6).map { i -> launch(Dispatchers.Unconfined) { turns.take(); got += i } }
        assertEquals("two at a time", listOf(1, 2), got)
        asks[5].cancel()
        turns.giveBack()
        turns.giveBack()
        assertEquals(listOf(1, 2, 5, 4), got)
        asks[2].cancel()
        turns.giveBack()
        turns.giveBack()
        turns.take()
        assertEquals("a turn nobody waits for stays free", listOf(1, 2, 5, 4), got)
    }

    @Test fun aFullDeviceEndsTheFetchingAhead() {
        java.io.File(folder.root, "details-cs-CZ").writeText("in the way")
        val library = library()
        library.shown()
        assertEquals("not again and again", 1, service.count("game details"))
        java.io.File(folder.root, "details-cs-CZ").delete()
        library.shown()
        assertEquals("not in this run", 1, service.count("game details"))
        runBlocking { library.deletePictures() }
        java.io.File(folder.root, "pictures/cover").run { parentFile!!.mkdirs(); writeText("in the way") }
        fetched.clear()
        library.shown()
        assertTrue(covers().toString(), covers().size <= 6)
    }

    @Test fun aRestartGoesOnWhereTheLastRunStopped() {
        streaming = true
        library().shown()
        service.requests.clear()
        fetched.clear()
        streaming = false
        val next = library()
        next.resume()
        assertEquals("what was missing, without a question to the account", listOf("GAME1", "GAME3", "GAME2", "GAME4"), covers())
        assertEquals(listOf("POST game details"), service.steps())
        assertEquals(CloudAhead(4, 4), next.state.value.ahead)
    }

    // ---- One game ----

    @Test fun theFullRecordIsKeptAndAPictureComesOnce() = runBlocking {
        val library = library()
        library.shown()
        service.requests.clear()
        val details = library.details("GAME2")!!
        assertEquals("from the device", 0, service.count("game details"))
        assertEquals(listOf("Long", "Someone", "PEGI 12", "Násilí"), listOf(details.description, details.developer, details.rating!!.name, details.rating!!.reasons.single()))
        assertEquals(listOf("jeden hráč", "spolupráce (2)"), details.features)
        assertEquals("one without a stream is none", listOf(CloudTrailer("First", "https://cdn.trailers.xboxservices.com/a.m3u8", "https://store-images.s-microsoft.com/image/poster")), details.trailers)
        fetched.clear()
        val file = library.picture(details.wide!!, CloudPicture.WIDE)!!
        assertEquals(JPEG.size.toLong(), file.length())
        assertEquals(file, library.picture(details.wide!!, CloudPicture.WIDE))
        assertEquals(listOf("https://store-images.s-microsoft.com/image/wide.GAME2?w=1600&format=jpg"), fetched)
        assertNull("nobody else's host", library.picture("https://example.com/a.jpg", CloudPicture.SHOT))
        assertNull("no such game", library.details("GAME99"))
        // An old record is asked for again, and stays without an answer
        special = { r -> if (r.step == "game details") throw IOException("offline") else null }
        wall = System.currentTimeMillis() + XboxLiveLibrary.RECORD_FRESH_MS + 60_000
        assertEquals("Long", library.details("GAME2")?.description)
        assertTrue(service.count("game details") > 0)
    }

    /** The player opens a trailer's address by itself: it is held to the hosts the catalogue uses, also one that was kept before that rule. */
    @Test fun aTrailerPlaysOnlyFromMicrosoftsHosts() {
        fun trailers(vararg streams: String) = XboxCatalog.details("ABCD", json("Trailers" to streams.map { json("Caption" to "T", "FormatURL" to json("Hls" to it)) })).trailers.map { it.stream }
        val real = listOf("https://cdn.trailers.xboxservices.com/a/b.m3u8?x=1", "https://video.akamai.steamstatic.com/a.m3u8", "https://CDN.trailers.xboxservices.com/a.m3u8", "https://store-videos.s-microsoft.com/a.m3u8")
        assertEquals("none is lost or changed", real, trailers(*real.toTypedArray()))
        assertNull("a picture is Microsoft's", XboxCatalogPictures.url("https://video.akamai.steamstatic.com/a.jpg", 300))
        assertEquals(emptyList<String>(), trailers("https://example.com/a.m3u8", "http://cdn.trailers.xboxservices.com/a.m3u8", "https://xboxservices.com.example.com/a.m3u8", "https://notxboxservices.com/a.m3u8",
            "https://cdn.trailers.xboxservices.com@example.com/a.m3u8", "https://example.com\\@cdn.trailers.xboxservices.com/a.m3u8", "https://cdn.trailers.xboxservices.com:8443/a.m3u8", "file:///data/a.m3u8"))
        // A real host that DELOS does not know yet shows in the log, and only its name
        special = { r -> if (r.step == "game details") FakeService.ok(json("Products" to json("ABCD" to json("Trailers" to listOf(json("FormatURL" to json("Hls" to "https://media.example.com/secret/a.m3u8"))))))) else null }
        assertEquals(emptyList<CloudTrailer>(), XboxCatalog(service, log, "CZ", "cs-CZ").details(listOf("ABCD")).getValue("ABCD").trailers)
        assertEquals("game details: 1 trailers left out, at media.example.com", lines.last())
        val files = XboxLibraryStore(folder.root, log)
        assertTrue(files.write("cs-CZ", CloudDetails("ABCD", trailers = listOf(CloudTrailer("Old", "https://example.com/a.m3u8", null), CloudTrailer("Good", real[0], null)))))
        assertEquals(listOf(real[0]), files.details("cs-CZ", "ABCD")!!.first.trailers.map { it.stream })
    }

    /** All records are written together and grow old together: from then on no game may wait for the network. */
    @Test fun anOldRecordShowsBeforeTheNewOneIsAskedFor() = runBlocking {
        val library = library()
        library.shown()
        special = { r -> if (r.step == "game details") FakeService.ok(json("Products" to json("GAME2" to record(games[1]).apply { addProperty("ProductDescription", "Newer") }))) else null }
        val asked = service.count("game details")
        wall = System.currentTimeMillis() + XboxLiveLibrary.RECORD_FRESH_MS + 60_000
        val before = library.state.value.games
        assertEquals("the kept one, not the one that is asked for", "Long", library.details("GAME2")?.description)
        assertEquals("behind it", asked + 1, service.count("game details"))
        assertEquals("the next time", "Newer", library.details("GAME2")?.description)
        goOn()
        assertTrue("the same facts make no new list", before === library.state.value.games)
    }

    @Test fun theWaitAndASessionThatStillRuns() = runBlocking {
        val library = library()
        assertNull("nothing is known before the library", library.wait("GAME1"))
        assertNull(library.running())
        library.shown()
        assertEquals("400 s", 6, library.wait("GAME1"))
        assertEquals("asked, and none runs", 0, library.running()!!.sessions)
        fun session(title: String?) = FakeService.ok(json("results" to listOf(json("sessionPath" to "v5/sessions/cloud/only-here").apply { title?.let { addProperty("titleId", it) } })))
        special = { r -> if (r.step == "active sessions") session("TGAME3") else null }
        assertEquals("GAME3", library.running()?.game?.id)
        special = { r -> if (r.step == "active sessions") session(null) else null }
        assertEquals("one runs, nobody says which", CloudRunning(null), library.running())
        special = { r -> if (r.step == "active sessions") session(null) else if (r.step == "session end") HttpsAnswer(500, "") else null }
        library.running()
        assertFalse(library.endRunning())
        special = { null }
        assertTrue(library.endRunning())
        assertEquals("DELETE session end", service.steps().last())
        val two = FakeService.ok(json("results" to listOf(json("sessionPath" to "v5/sessions/cloud/tv-1"), json("sessionPath" to "v5/sessions/cloud/tv-2"))))
        special = { r -> if (r.step == "active sessions" && "xgpuweb." !in r.url) two else null }
        assertTrue("all of them are told", library.running()!!.sessions >= 2)
        special = { throw IOException("offline") }
        assertNull(library.wait("GAME1"))
        assertNull(library.running())
        assertFalse("nobody knows whether one runs", library.endRunning())
    }

    /** The start card must know what the stream will meet once it goes to the service's own server ([XboxSession.start]). */
    @Test fun aChosenServerThatRefusesDoesNotHideWhatRunsOnTheDefault() = runBlocking {
        val library = library()
        library.shown()
        store.server = "Second"
        val runs = FakeService.ok(json("results" to listOf(json("sessionPath" to "v5/sessions/cloud/tv", "titleId" to "TGAME3"))))
        fun chosen(r: XboxRequest) = "second.xboxlive.com" in r.url
        for (status in listOf(401, 403, 500, 503)) {
            special = { r -> if (chosen(r)) HttpsAnswer(status, "") else if (r.step == "active sessions" && "/cloud/" in r.url) runs else null }
            assertEquals("HTTP $status", "GAME3" to 1, library.running()!!.run { game?.id to sessions })
            assertEquals("HTTP $status: the wait where it will play", 6, library.wait("GAME1"))
        }
        assertTrue("and it can be ended", library.endRunning())
        assertEquals("https://first.xboxlive.com/v5/sessions/cloud/tv", service.requests.last { it.step == "session end" }.url)
        // Nothing runs, and the start is offered
        special = { r -> if (chosen(r)) HttpsAnswer(500, "") else null }
        assertEquals(0 to 6, library.running()!!.sessions to library.wait("GAME1"))
        assertEquals("the chosen one is not blamed for a look", "Second", tokens.region(XboxOffering.CLOUD).name)
        // Neither server answers: nobody knows
        special = { r -> if (r.step == "active sessions" || r.step == "waiting time") HttpsAnswer(500, "") else null }
        assertNull(library.running())
        assertNull(library.wait("GAME1"))
        // The stream does not go elsewhere without a network, so the card does not promise it
        special = { r -> if (chosen(r)) throw IOException("offline") else null }
        assertNull(library.running())
        assertNull(library.wait("GAME1"))
        // A chosen server that answers without a number is not corrected by another one's
        special = { r -> if (chosen(r) && r.step == "waiting time") FakeService.ok(json()) else null }
        assertNull(library.wait("GAME1"))
    }

    /** The time to beat is answered once this is open. */
    @Volatile private var timeWaits = java.util.concurrent.CountDownLatch(0)

    @Test fun ratingsAndTimeToBeatOfTheOneGameThatIsLookedAt() = runBlocking {
        entries = listOf(MetadataCandidate(7, "GAME GAME1", 2026), MetadataCandidate(8, "Game GAME1 II", 2026))
        val library = library()
        library.shown()
        assertEquals("never for the catalogue", emptyList<String>(), looked)
        val expected = CloudFacts(CloudScore(78, 9), CloudScore(81, 210), 301)
        assertEquals(expected, library.facts("GAME1"))
        assertEquals("the ratings first, the time takes longer", listOf("search Game GAME1", "details", "time"), looked)
        assertEquals(expected, library.facts("GAME1"))
        assertEquals("kept for a week", 3, looked.size)
        wall += 8 * 24 * 60 * 60_000L
        sourceDown = true
        assertEquals("the old ones stay without an answer", expected, library.facts("GAME1"))
        assertTrue(looked.size > 3)
        assertNull("no such game", library.facts("GAME99"))
        library.forget()
        sourceDown = false
        library.shown()
        looked.clear()
        library.facts("GAME1")
        assertEquals("signing out forgot them", 3, looked.size)
    }

    @Test fun theRatingsDoNotWaitForTheTimeToBeat() = runBlocking {
        entries = listOf(MetadataCandidate(7, "Game GAME1", 2026))
        asking = Dispatchers.IO
        val library = library()
        library.shown()
        timeWaits = java.util.concurrent.CountDownLatch(1)
        val ratings = CloudFacts(CloudScore(78, 9), CloudScore(81, 210))
        val rested = kotlinx.coroutines.CompletableDeferred<CloudFacts?>()
        val first = async { library.facts("GAME1") { rested.complete(it) } }
        assertEquals(ratings, withTimeout(5_000) { rested.await() })
        // Opened while the lookup of the game that was rested on still runs
        val opened = kotlinx.coroutines.CompletableDeferred<CloudFacts?>()
        val second = async { library.facts("GAME1") { opened.complete(it) } }
        assertEquals(ratings, withTimeout(5_000) { opened.await() })
        timeWaits.countDown()
        assertEquals(301, first.await()!!.beatMinutes)
        assertEquals(301, second.await()!!.beatMinutes)
        assertEquals("asked once", listOf("search Game GAME1", "details", "time"), looked)
    }

    @Test fun theSourcesAreAskedByTheEnglishName() = runBlocking {
        special = { r -> if (r.step == "title names" && "language=en-US" in r.url) FakeService.ok(json("Products" to json("GAME1" to json("ProductTitle" to "The Wild Hunt")))) else null }
        entries = listOf(MetadataCandidate(7, "The Wild Hunt", 2026))
        val library = library()
        library.shown()
        assertNotNull(library.facts("GAME1"))
        assertEquals("search The Wild Hunt", looked.first())
        val asked = service.count("title names")
        library.facts("GAME1")
        assertEquals("and only for a search", asked, service.count("title names"))
    }

    @Test fun withoutASureMatchNothingIsSaid() = runBlocking {
        val library = library()
        library.shown()
        assertNull("no entry", library.facts("GAME1"))
        entries = listOf(MetadataCandidate(7, "Game GAME2", 1994))
        companies = "Another House"
        assertNull("one name, another studio and another year", library.facts("GAME2"))
        entries = listOf(MetadataCandidate(7, "Game GAME3", 2026), MetadataCandidate(8, "Game GAME3", 2025))
        assertNull("two of one name and about one year", library.facts("GAME3"))
        entries = listOf(MetadataCandidate(7, "Game GAME4", 1994), MetadataCandidate(8, "Game GAME4", 2026))
        assertNotNull("the year decides", library.facts("GAME4"))
        assertFalse(lines.any { "GAME" in it })
    }

    @Test fun theTimePlayedIsKeptPerAccountAndGame() {
        val library = library()
        assertNull("nobody is known yet", library.played("GAME1"))
        library.shown()
        assertNotNull("learned with the library", store.account)
        assertFalse("a hash, not the id", Secrets.USER_ID in store.account!!)
        val console = XboxPlayed.ofStream(context, Secrets.CONSOLE_ID, "GAME1")
        assertNull("a console's game is not known", console)
        val before = library.playedChanges.value
        played.add(XboxPlayed.key(store.account, "GAME1")!!, 90_000)
        played.add(XboxPlayed.key(store.account, "GAME1")!!, 30_000)
        assertEquals(120_000L, library.played("GAME1")!!.millis)
        assertTrue(library.played("GAME1")!!.lastAt > 0 && library.playedChanges.value > before)
        assertNull(library.played("GAME2"))
        assertEquals("the PC side's sum knows nothing of it", 0L, com.limelight.shell.data.PlaytimeStore({ context.getSharedPreferences("other", 0) }).total(null).totalMillis)
        val account = store.account
        store.account = "somebody-else"
        assertNull(library.played("GAME1"))
        store.account = account
        assertEquals("and back after signing in again", 120_000L, library.played("GAME1")!!.millis)
        assertNull(XboxPlayed.key(account, ""))
    }

    // ---- Settings, languages, signing out ----

    @Test fun picturesAreCountedAndDeletedAndComeAgain() = runBlocking {
        val library = library()
        library.shown()
        assertEquals(4L * JPEG.size, library.picturesSize())
        library.deletePictures()
        assertEquals(0L, library.picturesSize())
        assertEquals(CloudAhead(0, 4), library.state.value.ahead)
        library.shown()
        assertEquals(CloudAhead(4, 4), library.state.value.ahead)
    }

    @Test fun everyLanguageHasItsOwnLists() {
        val library = library()
        library.shown()
        games[0].name = "Hra"
        language = "en-US"
        library.shown()
        assertEquals("Hra", library.state.value.games.first().name)
        assertTrue(service.requests.last { it.step == "title names" }.url.contains("language=en-US"))
        language = "cs-CZ"
        library.shown()
        assertEquals("Game GAME1", library.state.value.games.first().name)
    }

    @Test fun signingOutDeletesTheListsAndNobodySignedInAsksNothing() = runBlocking {
        val library = library()
        library.shown()
        library.picture(library.details("GAME1")!!.wide!!, CloudPicture.WIDE)
        library.forget()
        assertEquals(CloudLibrary(), library.state.value)
        assertEquals("only the covers, which are everybody's", setOf("cover"), folder.root.walk().filter { it.isFile }.map { it.parentFile!!.name }.toSet())
        tokens.signOut()
        service.requests.clear()
        library.shown()
        library.resume()
        assertEquals(emptyList<String>(), service.steps())
    }

    // ---- The files ----

    @Test fun aDamagedFileIsNoLibraryAndAnOddIdNoFile() {
        val files = XboxLibraryStore(folder.root, log)
        java.io.File(folder.root, "lists-cs-CZ.json").writeText("{\"version\":1,\"games\":[{}]}")
        assertNull(files.read("cs-CZ"))
        files.write("cs-CZ", CloudDetails("../../GAME1"))
        assertEquals(emptySet<String>(), files.details("cs-CZ"))
        assertNull(files.details("cs-CZ", "../../GAME1"))
        assertTrue("an address without a name of its own is hashed", Regex("[0-9a-f]{64}").matches(XboxLibraryStore.name("https://a.b/image/..")))
    }

    @Test fun everyValueSurvivesTheDevice() {
        val game = CloudGame("ABCD", XboxTarget(XboxOffering.CLOUD_FREE, "A TITLE"), "Name", false, null, listOf("A", "B"), null, true, setOf(CloudPlayers.ONLINE), null)
        val library = CloudLibrary(CloudAccess.ALLOWED, null, CloudTime(5, 600, false, CloudReset.WEEKLY, leftSeconds = 342, countedAt = 1_800_000_000), listOf(game), listOf(CloudPlayed("ABCD", null)), listOf("ABCD"), checkedAt = 5)
        val files = XboxLibraryStore(folder.root, log)
        files.write("cs-CZ", KeptLibrary(library, "CZ", 7))
        assertEquals(Triple(library, "CZ", 7L), files.read("cs-CZ")!!.run { Triple(this.library, market, namesAt) })
        val bare = CloudDetails("ABCD")
        files.write("cs-CZ", bare)
        assertEquals(bare, files.details("cs-CZ", "ABCD")!!.first)
    }

    @Test fun aPlanIsNamedOnlyWhenItIsKnown() {
        for ((codes, name) in listOf(setOf("GPULTIMATE", "XGPSTARTER") to "Game Pass Ultimate", setOf("XGPSTANDARD") to "Game Pass Premium", setOf("GPCORE") to "Game Pass Essential", setOf("CALLISTO") to null, emptySet<String>() to null))
            assertEquals(name, XboxLiveLibrary.plan(codes))
    }

    @Test fun theHoursOfThePlanAsTheServiceTellsThem() {
        fun time(status: Int, body: ByteArray) = XboxPlayTime(tokens, log, { wall }) { _, _ -> status to body }.time("CZ")
        // As on the owner's account, 2026-12-28
        assertEquals(CloudTime(592, 600, resets = CloudReset.MONTHLY), time(200, playTime(592 * 60, 36_000)))
        assertEquals(CloudTime(9, 10, resets = CloudReset.MONTHLY, leftSeconds = 599, countedAt = 77), time(200, playTime(599, 600, counted = 77)))
        assertNull("games with advertisements and bought hours are not the plan's", time(200, playTime(-1, -1, kind = XboxPlayTime.ADVERTISEMENTS)))
        assertNull(time(200, playTime(600, 600, kind = XboxPlayTime.BOUGHT)))
        assertEquals(CloudTime(0, null, unlimited = true), time(200, playTime(-1, -1)))
        assertNull("an account without any", time(200, ByteArray(0)))
        assertEquals(XboxFailure.UNREADABLE, org.junit.Assert.assertThrows(XboxException::class.java) { time(200, byteArrayOf(0x0A, 9)) }.failure)
        assertEquals(XboxFailure.REFUSED, org.junit.Assert.assertThrows(XboxException::class.java) { time(401, ByteArray(0)) }.failure)
    }

    private companion object {
        val JPEG = ByteArray(200).also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte(); it[2] = 0xFF.toByte() }

        fun varint(value: Long): ByteArray {
            var rest = value
            val out = ArrayList<Byte>()
            do {
                val more = rest ushr 7 != 0L
                out += ((rest and 0x7F) or if (more) 0x80 else 0).toByte()
                rest = rest ushr 7
            } while (more)
            return out.toByteArray()
        }
        fun inside(n: Int, bytes: ByteArray) = varint(n * 8L + 2) + varint(bytes.size.toLong()) + bytes

        /** The answer of 3.6 with the plan's time alone, in seconds. */
        fun playTime(left: Long, most: Long, kind: Int, counted: Long? = null) = inside(3, inside(1, Secrets.USER_ID.toByteArray()) + inside(2, inside(kind, varint(16) + varint(left) + (counted?.let { varint(24) + varint(it) } ?: ByteArray(0)) + varint(32) + varint(most) + varint(40) + varint(4))))
        fun playTime(left: Int, most: Int, kind: Int = XboxPlayTime.PLAN, counted: Long? = null) = playTime(left.toLong(), most.toLong(), kind, counted)
    }
}
