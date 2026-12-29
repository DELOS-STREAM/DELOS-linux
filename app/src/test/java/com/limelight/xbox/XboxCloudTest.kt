package com.limelight.xbox

import com.limelight.online.HttpsAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** The cloud against the scripted service: who is let in, what the titles say, and that no session is ever left open. */
class XboxCloudTest {
    private val clock = FakeClock()
    private val service = FakeService(clock)
    private val lines = ArrayList<String>()
    private val log = XboxLog { lines += it }
    private val store = FakeStore()
    private val tokens by lazy { XboxSignIn(service, clock, log).let { signIn -> XboxTokens(service, clock, store, log).apply { signIn(signIn.await(signIn.start())) } } }
    private val cloud by lazy { XboxCloud(service, tokens, store, clock, log) }

    private fun answer(vararg answers: Pair<String, (XboxRequest) -> HttpsAnswer>) { service.override = { r, _ -> answers.firstOrNull { it.first == r.step }?.second?.invoke(r) } }
    private fun assertSilent() { for (secret in Secrets.all) assertFalse("$secret in $lines", lines.any { secret in it }) }

    // ---- Logins ----

    @Test fun aRefusedLoginSaysWhyAndLeavesTheOtherAlone() {
        answer("cloud login" to { FakeService.error(403, "OfferingAccessDenied") })
        val (paid, free) = cloud.logins()
        assertNull(paid.grant)
        assertEquals("The account has no access to this offer.", paid.meaning)
        assertEquals(403 to "OfferingAccessDenied", paid.refusal!!.run { status to code })
        assertEquals("CZ" to listOf("Second", "First"), free.grant!!.run { market to regions.map { it.name } })
        assertTrue(service.requests.any { it.url == "https://xgpuwebf2p.gssv-play-prod.xboxlive.com/v2/login/user" && "\"offeringId\":\"xgpuwebf2p\"" in it.body!! })
        answer("cloud login" to { HttpsAnswer(404, "") }, "free cloud login" to { HttpsAnswer(503, "") })
        assertEquals(listOf("The offer is not available in this country.", XboxFailure.SERVICE_DOWN.sentence), cloud.logins().map { it.meaning })
        answer("cloud login" to { throw IOException("offline") })
        assertEquals("no network is no answer about the account", XboxFailure.NO_NETWORK, assertThrows(XboxException::class.java) { cloud.logins() }.failure)
        assertSilent()
    }

    @Test fun aTestServerIsANameAndNothingElse() {
        for ((host, taken) in listOf("a.b.example" to true, "192.168.1.1" to false, "a.example:80" to false, "a.example/x" to false, "localhost" to false)) {
            val o = json("gsToken" to "t", "offeringSettings" to json("regions" to listOf(json("name" to "R", "baseUri" to "https://r.xboxlive.com", "networkTestHostname" to host))))
            assertEquals(host, taken, XboxTokens.readGrant(o, 0)!!.regions.single().testHost != null)
        }
    }

    // ---- Titles ----

    private fun title(id: String, entitled: Boolean = false, programs: List<String> = emptyList(), plan: List<String> = listOf("GPULTIMATE"), free: Boolean = false) = json("titleId" to id,
        "details" to json("productId" to "9product$id", "hasEntitlement" to entitled, "isFreeInStore" to free, "programs" to programs, "userSubscriptions" to plan, "supportedInputTypes" to listOf("Controller"),
            "maxSessionLengthInSeconds" to 3600))

    @Test fun theRightsOfEveryTitleAreCountedWithoutNamingOne() {
        answer("titles" to { FakeService.ok(json("totalItems" to 5, "results" to listOf(title(Secrets.TITLE, entitled = true, programs = listOf("GPULTIMATE")), title("B", programs = listOf("GPULTIMATE")),
            title("C", entitled = true, programs = listOf("BYOG")), title("D", programs = listOf("OTHER"), free = true), json("details" to json())))) })
        val titles = cloud.titles(XboxOffering.CLOUD)
        assertEquals("an entry without an id cannot be played", listOf(Secrets.TITLE, "B", "C", "D"), titles.map { it.id })
        assertEquals(listOf(true, true, true, false), titles.map { it.playable })
        val counts = XboxTitleCounts(titles).lines()
        assertEquals("4 titles, 3 playable by the rule of the specification", counts[0])
        assertEquals("hasEntitlement: 2; in the plan: 2; free in the store: 1", counts[1])
        assertEquals("hasEntitlement and in the plan: 1; only hasEntitlement: 1; only in the plan: 1; neither: 1", counts[2])
        assertEquals("Only hasEntitlement, by program: BYOG 1", counts[3])
        assertEquals("Programs: GPULTIMATE 2, BYOG 1, OTHER 1", counts[4])
        assertEquals("hasEntitlement yes, in the plan no, free in the store no, programs BYOG, subscriptions GPULTIMATE, own programs none, inputs Controller, longest session 60 min", titles[2].rights())
        assertTrue(lines.any { "5 stated, 5 sent, more to come no" in it })
        val request = service.requests.last()
        assertEquals("https://first.xboxlive.com/v2/titles" to "Bearer ${Secrets.GS_TOKEN}xgpuweb", request.url to request.headers["Authorization"])
        assertEquals(listOf("0 titles, 0 playable by the rule of the specification"), XboxTitleCounts(emptyList()).lines())
        assertSilent()
    }

    @Test fun namesComeFromThePublicCatalogueInPartsWithoutTheAccount() {
        fun titles(n: Int) = (1..n).map { XboxTitle.read(XboxOffering.CLOUD_FREE, title("$it"))!! }
        answer("title names" to { r ->
            val ids = parseObject(r.body!!)!!.getAsJsonArray("Products").map { it.asString }
            // One part as a map, one as a list, and one product without a name
            if (ids.size == XboxCatalog.AT_ONCE) HttpsAnswer(200, json("Products" to json(*ids.map { it.lowercase() to json("ProductTitle" to "Game $it") }.toTypedArray())).toString())
            else FakeService.ok(json("Products" to listOf(json("StoreId" to ids[0], "ProductTitle" to Secrets.GAME), json("StoreId" to ids[1]))))
        })
        val names = cloud.names(titles(XboxCatalog.AT_ONCE + 2), "CZ", "cs-CZ")
        assertEquals(XboxCatalog.AT_ONCE + 1, names.size)
        assertEquals("Game 9PRODUCT7" to Secrets.GAME, names["9PRODUCT7"] to names["9PRODUCT${XboxCatalog.AT_ONCE + 1}"])
        assertEquals(2, service.count("title names"))
        assertTrue(service.requests.none { it.step == "title names" && ("Authorization" in it.headers || "market=CZ&language=cs-CZ" !in it.url) })
        assertSilent()
    }

    @Test fun aPartOfTheNamesThatDoesNotComeIsAskedForAgainAndThenLeftOut() {
        fun titles(n: Int) = (1..n).map { XboxTitle.read(XboxOffering.CLOUD, title("$it"))!! }
        var asked = 0
        val named = { r: XboxRequest -> HttpsAnswer(200, json("Products" to parseObject(r.body!!)!!.getAsJsonArray("Products").map { json("StoreId" to it.asString, "ProductTitle" to "Game") }).toString()) }
        // The first part comes at the second try, the second part never
        answer("title names" to { r -> if (++asked == 2) named(r) else HttpsAnswer(504, "") })
        assertEquals(XboxCatalog.AT_ONCE, cloud.names(titles(XboxCatalog.AT_ONCE + 2), "CZ", "cs-CZ").size)
        assertEquals(4, asked)
        answer("title names" to { _ -> HttpsAnswer(504, "") })
        assertEquals(XboxFailure.SERVICE_DOWN, assertThrows(XboxException::class.java) { cloud.names(titles(2), "CZ", "cs-CZ") }.failure)
    }

    // ---- One session ----

    private val waits = ArrayList<Pair<String, Long?>>()
    private fun session() = XboxSession(XboxApi(service, tokens, XboxIdentity.WINDOWS, log, XboxOffering.CLOUD), tokens, store, clock, log) { waits += it.state to it.waitSeconds }
    private fun XboxSession.play() = start(XboxTarget(XboxOffering.CLOUD, Secrets.TITLE), "cs-CZ", 60)
    private fun states(vararg names: String) { service.states.clear(); service.states += names.map { FakeService.state(it) } }

    @Test fun aQueueIsAskedForItsLengthNowAndThenAndTheSessionIsEnded() {
        states("Provisioning", *Array(40) { "WaitingForResources" }, "ReadyToConnect", "Provisioned")
        service.override = { r, before -> if (r.step == "waiting time" && before == 1) HttpsAnswer(500, "") else null }
        session().use { session ->
            session.play()
            assertEquals(listOf("play", "Provisioning", "WaitingForResources", "ReadyToConnect", "Provisioned"), session.states)
            assertEquals(40_000L, session.queueMs)
            assertEquals("at once and every 15 s, and a failed question changes nothing", listOf("Provisioning" to null, "WaitingForResources" to 400L, "WaitingForResources" to null, "WaitingForResources" to 400L), waits)
            val body = parseObject(service.requests.single { it.step == "session start" }.body!!)!!
            assertEquals(Secrets.TITLE to "", body.text("titleId") to body.text("serverId"))
            assertEquals("windows", body.child("settings")!!.text("osName"))
            assertTrue("while it plays, a crash can still end it", store.pendingSession!!.startsWith("xgpuweb https://first.xboxlive.com/v5/sessions/cloud/${Secrets.SESSION} "))
        }
        assertEquals("DELETE session end", service.steps().last())
        assertNull(store.pendingSession)
        assertSilent()
    }

    @org.junit.After fun noRegionRefused() { XboxRegions.rested(); XboxLeftSessions(store, log, clock) { error("asks nobody") }.starting() }

    @Test fun everyCallOfASessionGoesToTheChosenRegion() {
        states("ReadyToConnect", "Provisioned")
        store.server = "Second"
        session().use { it.play() }
        val hosts = service.requests.filter { "/v5/sessions/" in it.url && it.step != "active sessions" }.map { it.url.substringAfter("//").substringBefore('/') }.toSet()
        assertEquals(setOf("second.xboxlive.com"), hosts)
        store.server = "Gone"
        assertEquals("a region the login no longer lists", "First", tokens.region(XboxOffering.CLOUD).name)
    }

    @Test fun aGameOnTheServicesOwnServerIsFoundFromAChosenOne() {
        store.server = "Second"
        fun list(vararg paths: String) = FakeService.ok(json("sessions" to paths.map { json("sessionPath" to it) }))
        service.override = { r, _ -> if (r.step != "active sessions") null else if ("second." in r.url) list("/v5/sessions/cloud/both") else list("/v5/sessions/cloud/both", "/v5/sessions/cloud/there") }
        assertEquals("each once, each at its own host", listOf("https://second.xboxlive.com/v5/sessions/cloud/both", "https://first.xboxlive.com/v5/sessions/cloud/there"), cloud.active(XboxOffering.CLOUD))
        service.override = { r, _ -> if (r.step == "active sessions" && "first." in r.url) FakeService.error(500, "Down") else if (r.step == "active sessions") list() else null }
        assertEquals("the second look keeps no start back", emptyList<String>(), cloud.active(XboxOffering.CLOUD))
        store.server = null
        val before = service.count("active sessions")
        service.override = { r, _ -> if (r.step == "active sessions") list() else null }
        cloud.active(XboxOffering.CLOUD)
        assertEquals("Automatic asks once", before + 1, service.count("active sessions"))
    }

    @Test fun aRegionThatRefusesGivesWayToTheDefaultForAWhile() {
        states("ReadyToConnect", "Provisioned")
        store.server = "Second"
        service.override = { r, _ -> if (r.step == "session start" && "second." in r.url) FakeService.error(400, "RegionNotAllowed") else null }
        fun starts() = service.requests.filter { it.step == "session start" }.map { it.url.substringAfter("//").substringBefore('.') }
        session().use { it.play() }
        assertEquals(listOf("second", "first"), starts())
        assertNull(store.pendingSession)
        states("ReadyToConnect", "Provisioned")
        session().use { it.play() }
        assertEquals("not tried again at once", listOf("second", "first", "first"), starts())
        clock.sleep(XboxRegions.REFUSED_MS)
        assertEquals("Second", tokens.region(XboxOffering.CLOUD).name)
        // The default's own refusal is the start's
        store.server = null
        service.override = { r, _ -> if (r.step == "session start") FakeService.error(400, "NotEntitled") else null }
        assertEquals("NotEntitled", assertThrows(XboxException::class.java) { session().use { it.play() } }.code)
        assertEquals(4, starts().size)
    }

    private val refusals = ArrayList<String>()
    private fun telling() = XboxSession(XboxApi(service, tokens, XboxIdentity.WINDOWS, log, XboxOffering.CLOUD), tokens, store, clock, log, serverRefused = { refusals += it })

    /** The look at the running sessions is a server's first answer of a start, and may be its refusal. */
    @Test fun aChosenServerThatRefusesTheListOfSessionsGivesWayToo() {
        for (status in listOf(401, 403, 500, 503)) {
            XboxRegions.rested()
            refusals.clear()
            service.requests.clear()
            states("ReadyToConnect", "Provisioned")
            store.server = "Second"
            service.override = { r, _ -> if (r.step == "active sessions" && "second." in r.url) FakeService.error(status, "RegionNotAllowed") else null }
            telling().use { it.play() }
            assertEquals("$status", listOf("https://first.xboxlive.com/v5/sessions/cloud/play"), service.requests.filter { it.step == "session start" }.map { it.url })
            assertEquals("it rests, and the player is told once", "First" to listOf("Second"), tokens.region(XboxOffering.CLOUD).name to refusals)
        }
        // What plays on another device is still asked about, now that the default's list was looked at
        XboxRegions.rested()
        service.requests.clear()
        service.override = { r, _ -> if (r.step != "active sessions") null else if ("second." in r.url) FakeService.error(403, "RegionNotAllowed") else FakeService.ok(json("a" to json("path" to "v5/sessions/cloud/tv"))) }
        assertEquals("other_session", assertThrows(XboxException::class.java) { telling().use { it.play() } }.code)
        // And one the chosen server itself lists is no refusal of it
        service.override = { r, _ -> if (r.step == "active sessions") FakeService.ok(json("a" to json("path" to "v5/sessions/cloud/tv"))) else null }
        assertEquals("other_session", assertThrows(XboxException::class.java) { telling().use { it.play() } }.code)
        assertEquals(0 to "Second", service.count("session start") to tokens.region(XboxOffering.CLOUD).name)
    }

    /** The patience with a service that does not answer begins with the question, not with an old one that got no answer either. */
    @Test fun anAnswerLostLongAgoDoesNotCostTheMicrophone() {
        states("ReadyToConnect", "Provisioned")
        service.override = { r, before -> when (r.step) {
            "candidates" -> throw java.io.IOException("lost")
            "microphone answer" -> if (before == 0) throw java.io.IOException("lost") else FakeService.ok(json("exchangeResponse" to json("sdp" to "second").toString()))
            "microphone offer" -> FakeService.ok(json())
            else -> null
        } }
        session().use {
            it.play()
            assertNull(it.candidates())
            clock.sleep(XboxSession.PATIENCE_MS)
            assertEquals("second", it.exchangeMicrophone("offer", "first").text("sdp"))
        }
    }

    @Test fun theDefaultGetsThePatienceAChosenServerUsedUp() {
        store.server = "Second"
        states("ReadyToConnect", "Provisioned")
        var lost = 0
        service.override = { r, _ -> if (r.step == "session state" && ("second." in r.url || lost++ == 0)) FakeService.error(503, "Down") else null }
        telling().use { it.play() }
        assertEquals("First" to listOf("Second"), tokens.region(XboxOffering.CLOUD).name to refusals)
    }

    @Test fun aRefusalOfEveryServerIsNoneOfTheChosenOnes() {
        store.server = "Second"
        for ((name, answer) in listOf("NoPlaytime" to FakeService.error(400, "NoPlaytime"), "Down" to FakeService.error(503, "Down"))) {
            service.requests.clear()
            service.override = { r, _ -> if (r.step == "session start") answer else null }
            assertEquals(name, assertThrows(XboxException::class.java) { telling().use { it.play() } }.code)
            assertEquals("the default had its try", listOf("second", "first"), service.requests.filter { it.step == "session start" }.map { it.url.substringAfter("//").substringBefore('.') })
            assertEquals("$name: the next game tries it again", "Second" to emptyList<String>(), tokens.region(XboxOffering.CLOUD).name to refusals)
        }
        // The default takes the start and the session then fails
        service.override = { r, _ -> if (r.step == "session start" && "second." in r.url) FakeService.error(400, "RegionNotAllowed") else null }
        states("Failed")
        assertThrows(XboxException::class.java) { telling().use { it.play() } }
        assertEquals("Second" to emptyList<String>(), tokens.region(XboxOffering.CLOUD).name to refusals)
    }

    private fun failed(setUp: () -> Unit): XboxException {
        setUp()
        return assertThrows(XboxException::class.java) { session().use { it.play() } }
    }

    @Test fun aGameOnAnotherDeviceIsNeverEndedWithoutAsking() {
        val other = json("sessions" to listOf(json("sessionPath" to "/v5/sessions/cloud/other-1/"), json("path" to "/v5/titles/x")))
        val e = failed { answer("active sessions" to { FakeService.ok(other) }) }
        assertEquals("other_session", e.code)
        assertEquals("nothing was started or ended", 0 to 0, service.count("session start") to service.count("session end"))
        // The player agreed: it goes, and the list that lags behind is no obstacle
        val open = cloud.active(XboxOffering.CLOUD)
        assertEquals(listOf("https://first.xboxlive.com/v5/sessions/cloud/other-1"), open)
        assertTrue(cloud.end(XboxOffering.CLOUD, open))
        states("Provisioned")
        session().use { it.play() }
        assertEquals(2, service.count("session end"))
    }

    @Test fun aRefusedStartLeavesNothing() {
        val e = failed { answer("session start" to { FakeService.error(400, "NoPlaytime") }) }
        assertEquals(Triple(XboxFailure.CANNOT_START, 400, "NoPlaytime"), Triple(e.failure, e.status, e.code))
        assertNull(store.pendingSession)
        assertEquals("a refusal has no session to end, and is not repeated", 0 to 1, service.count("session end") to service.count("session start"))
        states("Failed")
        service.override = { _, _ -> null }
        assertEquals(XboxFailure.REFUSED, failed {}.failure)
        assertEquals("one that failed later is ended", "DELETE session end", service.steps().last())
        assertNull(store.pendingSession)
    }

    @Test fun aStartWhoseAnswerWasLostIsFoundInTheListAndEnded() {
        var lost = false
        service.override = { r, _ -> when {
            r.step == "session start" -> { lost = true; throw IOException("offline") }
            r.step == "active sessions" && lost -> FakeService.ok(json("x" to listOf(json("sessionPath" to "v5/sessions/cloud/lost-1", "titleId" to Secrets.TITLE), json("sessionPath" to "v5/sessions/cloud/tv", "titleId" to "ANOTHER"))))
            else -> null
        } }
        assertEquals(XboxFailure.NO_NETWORK, failed {}.failure)
        assertEquals("a game of another title is another device's", listOf("https://first.xboxlive.com/v5/sessions/cloud/lost-1"), service.requests.filter { it.step == "session end" }.map { it.url })
        assertNull(store.pendingSession)
        // Still offline at the end: asked again
        service.override = { r, _ -> if (r.step == "session start" || lost && r.step == "active sessions" && service.count("session start") > 1) throw IOException("offline") else null }
        failed {}
        assertNull("nothing for the next start of the app, when it may play somewhere else", store.pendingSession)
        answer("active sessions" to { if (service.count("session end") > 1) FakeService.ok(json()) else FakeService.ok(json("a" to json("path" to "v5/sessions/cloud/lost-2", "titleId" to Secrets.TITLE), "b" to json("path" to "v5/sessions/cloud/nameless"))) })
        cloud.endLeft()
        assertFalse("one without a title may be the TV's", service.requests.any { "nameless" in it.url })
        assertEquals("https://first.xboxlive.com/v5/sessions/cloud/lost-2", service.requests.last { it.step == "session end" }.url)
        val asked = service.count("active sessions")
        cloud.endLeft()
        assertEquals("and then it is over", asked, service.count("active sessions"))
    }

    @Test fun anUnansweredStartIsForgottenSoonAndByAnotherAccount() {
        service.override = { r, _ -> if (r.step == "session start") throw IOException("offline") else null }
        failed {}
        answer("active sessions" to { FakeService.ok(json("sessionPath" to "v5/sessions/cloud/later", "titleId" to Secrets.TITLE)) })
        clock.sleep(40_000)
        cloud.endLeft()
        assertEquals("the same game, on the TV by now", 0, service.count("session end"))
        store.account = "a"
        service.override = { r, _ -> if (r.step == "session start") throw IOException("offline") else null }
        failed {}
        store.account = "b"
        answer("active sessions" to { FakeService.ok(json("sessionPath" to "v5/sessions/cloud/later", "titleId" to Secrets.TITLE)) })
        cloud.endLeft()
        assertEquals(0, service.count("session end"))
    }

    @Test fun aSessionIsEndedWithItsOwnAccountOnly() {
        assertTrue(tokens.signedIn)
        val now = System.currentTimeMillis()
        fun line(path: String, account: String, at: Long = now) = "xgpuweb https://first.xboxlive.com/v5/sessions/cloud/$path $account $at"
        store.pendingSession = listOf(line("hers", "b"), line("mine", "a"), line("unknown", "-"), line("old", "a", now - 25 * 60 * 60_000L)).joinToString("\n")
        store.account = null
        cloud.endLeft()
        assertEquals("whose sign-in this is, is not known yet", listOf("unknown"), service.requests.filter { it.step == "session end" }.map { it.url.substringAfterLast('/') })
        store.account = "a"
        cloud.endLeft()
        assertEquals(listOf("unknown", "mine"), service.requests.filter { it.step == "session end" }.map { it.url.substringAfterLast('/') })
        assertNull(store.pendingSession)
    }

    /** Whose session it was is not known, so the next account's token must not go there. */
    /** Signed out, or another account in its place, while a game plays: its session is ended with the token it was started with, never with another's. */
    @Test fun aSessionThatPlaysIsEndedWithItsOwnAccountAfterASignOut() {
        states("Provisioned")
        for (another in listOf(false, true)) {
            val session = session().apply { play() }
            tokens.signOut()
            if (another) {
                val live = { _: XboxRequest -> FakeService.ok(json("Token" to Secrets.XSTS, "DisplayClaims" to json("xui" to listOf(json("uhs" to Secrets.HASH, "gtg" to Secrets.GAMERTAG, "xid" to "2533274899999999"))))) }
                answer("user token" to live, "web token" to live, "streaming token" to live, "cloud login" to { FakeService.ok(json("gsToken" to "another account's", "offeringSettings" to json("regions" to listOf(json("name" to "First", "baseUri" to "https://first.xboxlive.com/", "isDefault" to true))))) })
                val signIn = XboxSignIn(service, clock, log)
                tokens.signIn(signIn.await(signIn.start()))
                assertEquals("another account's", tokens.streaming(XboxOffering.CLOUD).token)
            }
            clock.sleep(XboxSession.KEEPALIVE_MS + 1)
            session.close()
            val ends = service.requests.filter { it.step == "session end" }
            assertEquals("Bearer ${Secrets.GS_TOKEN}xgpuweb", ends.last().headers["Authorization"])
            assertNull(store.pendingSession)
            assertNull(session.ended)
            if (!another) { val signIn = XboxSignIn(service, clock, log); tokens.signIn(signIn.await(signIn.start())) }
        }
        assertEquals(2, service.count("session end"))
        assertSilent()
    }

    /** A network that is back after minutes: the tries start over instead of sleeping on. */
    @Test fun aNewReasonStartsTheWaitsOver() {
        states("Provisioned")
        answer("session end" to { throw java.io.IOException("offline") })
        session().apply { play() }.close()
        val waits = ArrayList<Long>()
        XboxLeftSessions(store, log, clock) { XboxApi(service, tokens, XboxIdentity.WINDOWS, log, it) }.endInTime { wait ->
            waits += wait
            (waits.size == 6).also { if (it) service.override = { _, _ -> null } }
        }
        assertEquals("woken in the sixth wait, done at once", listOf(0L, 3_000, 5_000, 10_000, 20_000, 40_000), waits)
        assertNull(store.pendingSession)
        answer("session end" to { throw java.io.IOException("offline") })
        session().apply { play() }.close()
        waits.clear()
        XboxLeftSessions(store, log, clock) { XboxApi(service, tokens, XboxIdentity.WINDOWS, log, it) }.endInTime { wait -> waits += wait; waits.size == 6 }
        assertEquals("then from the start, but for the try just made", listOf(3_000L, 5_000), waits.subList(6, 8))
    }

    /** The clean-up of an unanswered start may ask for half a minute: a player who starts the next game and leaves again must get away. */
    @Test fun aStartThatWaitsForAnothersCleanUpCanBeLeft() {
        val asked = java.util.concurrent.CountDownLatch(1)
        val go = java.util.concurrent.CountDownLatch(1)
        val left = XboxLeftSessions(store, log, clock) { XboxApi(service, tokens, XboxIdentity.WINDOWS, log, it) }
        tokens.streaming(XboxOffering.CLOUD)
        left.unanswered(XboxOffering.CLOUD, Secrets.TITLE)
        answer("active sessions" to { asked.countDown(); go.await(); FakeService.ok(json("results" to emptyList<String>())) })
        val cleaning = kotlin.concurrent.thread { left.endUnanswered() }
        asked.await()
        var failure: XboxFailure? = null
        val next = kotlin.concurrent.thread { failure = runCatching { session().play() }.exceptionOrNull().let { (it as? XboxException)?.failure } }
        next.interrupt()
        next.join(5_000)
        assertFalse("it still waits", next.isAlive)
        assertEquals(XboxFailure.CANCELLED, failure)
        go.countDown()
        cleaning.join()
        left.starting()
    }

    /** B while the console's start is under way: its session is ended all the same, though nobody waits for the answer. */
    @Test fun aConsoleStartThatWasLeftIsEndedWhenItIsAnswered() {
        val asked = java.util.concurrent.CountDownLatch(1)
        val go = java.util.concurrent.CountDownLatch(1)
        val over = java.util.concurrent.CountDownLatch(1)
        val api = XboxApi(service, tokens, XboxIdentity.WINDOWS, log).apply { consoles() }
        answer("session start" to { asked.countDown(); go.await(); HttpsAnswer(202, json("sessionPath" to "v5/sessions/home/${Secrets.SESSION}").toString()) },
            "session end" to { over.countDown(); HttpsAnswer(202, "") })
        var failure: XboxFailure? = null
        val player = kotlin.concurrent.thread {
            val session = XboxSession(api, tokens, store, clock, log)
            failure = runCatching { session.start(XboxTarget.console(Secrets.CONSOLE_ID), "cs-CZ", 60) }.exceptionOrNull().let { (it as? XboxException)?.failure }
            session.close()
        }
        asked.await()
        player.interrupt()
        player.join(5_000)
        assertFalse("the player waits for nothing", player.isAlive)
        assertEquals(XboxFailure.CANCELLED, failure)
        assertEquals(0, service.count("session end"))
        go.countDown()
        assertTrue(over.await(5, java.util.concurrent.TimeUnit.SECONDS))
        val until = System.nanoTime() + 5_000_000_000
        while (store.pendingSession != null && System.nanoTime() < until) Thread.sleep(2)
        assertNull("and forgotten", store.pendingSession)
    }

    @Test fun aNamelessSessionGoesWithTheSignIn() {
        val now = System.currentTimeMillis()
        val hers = "xgpuweb https://first.xboxlive.com/v5/sessions/cloud/hers a $now"
        store.pendingSession = "xgpuweb https://first.xboxlive.com/v5/sessions/cloud/unknown - $now\n$hers"
        tokens.signOut()
        assertEquals(hers, store.pendingSession)
    }

    @Test fun anEndThatWasNotConfirmedIsTriedUntilItIs() {
        var down = 3
        states("Provisioned")
        service.override = { r, _ -> if (r.step == "session end" && down-- > 0) throw IOException("offline") else null }
        var told = 0
        XboxSession(XboxApi(service, tokens, XboxIdentity.WINDOWS, log, XboxOffering.CLOUD), tokens, store, clock, log, notEnded = { told++ }).use { it.play() }
        assertEquals(1, told)
        XboxLeftSessions(store, log, clock) { XboxApi(service, tokens, XboxIdentity.WINDOWS, log, it) }.endInTime()
        assertNull(store.pendingSession)
        assertEquals(4, service.count("session end"))
    }

    @Test fun oneLostAnswerGivesNoPlaceInTheQueueAway() {
        states(*Array(60) { "WaitingForResources" }, "ReadyToConnect", "Provisioned")
        // Now and then nothing, once a fault for twenty seconds, and the transfer token that did not get there
        service.override = { r, before -> when {
            r.step == "session state" && (before == 5 || before in 30..50) -> if (before % 2 == 0) HttpsAnswer(502, "") else throw IOException("handover")
            r.step == "session connect" && before == 0 -> throw IOException("handover")
            else -> null
        } }
        states("WaitingForResources", "WaitingForResources", "ReadyToConnect", "ReadyToConnect", "Provisioned")
        service.states.addAll(0, List(60) { FakeService.state("WaitingForResources") })
        session().use { it.play() }
        assertEquals(1 to 2, service.count("session start") to service.count("session connect"))
        // Nothing for good
        states("WaitingForResources")
        service.override = { r, before -> if (r.step == "session state" && before > 0) throw IOException("offline") else null }
        val from = clock.now()
        assertEquals(XboxFailure.NO_NETWORK, failed {}.failure)
        assertTrue(clock.now() - from in 30_000L..40_000L)
    }

    @Test fun aConsoleStartedMeanwhileDoesNotMakeTheCloudsSessionForgotten() {
        assertTrue(tokens.signedIn)
        val crashed = "xgpuweb https://first.xboxlive.com/v5/sessions/cloud/c - ${System.currentTimeMillis()}"
        store.pendingSession = crashed
        service.override = { r, _ -> if (r.step == "session end" && "/cloud/" in r.url) throw IOException("offline") else null }
        states("Provisioned")
        val api = XboxApi(service, tokens, XboxIdentity.WINDOWS, log).apply { consoles() }
        XboxSession(api, tokens, store, clock, log).use { it.start(XboxTarget.console(Secrets.CONSOLE_ID), "cs-CZ", 60) }
        assertEquals(crashed, store.pendingSession)
    }

    @Test fun aLeftSessionStaysWrittenDownUntilTheServiceConfirms() {
        assertTrue(tokens.signedIn)
        val crashed = "xgpuweb https://first.xboxlive.com/v5/sessions/cloud/c2 - ${System.currentTimeMillis()}"
        store.pendingSession = "xhome https://first.xboxlive.com/v5/sessions/home/h2\n$crashed\nxgpuwebf2p https://evil.example/x"
        service.override = { r, _ -> if (r.step == "session end" && "/cloud/" in r.url) throw IOException("offline") else null }
        cloud.endLeft()
        assertEquals("the console's is over, and a foreign address gets no token", crashed, store.pendingSession)
        assertFalse(service.requests.any { "evil" in it.url })
        service.override = { _, _ -> null }
        cloud.endLeft()
        assertNull(store.pendingSession)
        val request = service.requests.last()
        assertEquals("Bearer ${Secrets.GS_TOKEN}xgpuweb", request.headers["Authorization"])
    }

    @Test fun aSessionThatPlaysIsNoLeftOne() {
        states("Provisioned")
        session().use {
            it.play()
            cloud.endLeft()
            assertEquals(0, service.count("session end"))
        }
        assertEquals(1, service.count("session end"))
    }

    @Test fun theServiceMayWantItsPulseMoreOften() {
        states("Provisioned")
        answer("session configuration" to { FakeService.ok(json("keepAlivePulseInSeconds" to 10, "title" to Secrets.TITLE)) })
        session().use {
            it.play()
            it.configuration()
            clock.sleep(60_500)
        }
        assertEquals(6, service.count("keepalive"))
        assertSilent()
    }

    // ---- The way to the cloud ----

    private fun run(vararg candidates: String, configuration: com.google.gson.JsonObject = json()): Pair<FakeTransport, XboxReport> {
        states("Provisioned")
        val list = (candidates.map { json("candidate" to it) } + json("candidate" to "a=end-of-candidates"))
        answer("candidates" to { r -> if (r.method == "POST") HttpsAnswer(202, "") else FakeService.ok(json("exchangeResponse" to json("l" to list).get("l").toString())) },
            "session configuration" to { FakeService.ok(configuration) })
        val settings = XboxStreamSettings(seconds = 5)
        val report = XboxReport("cloud", settings)
        lateinit var transport: FakeTransport
        session().use { session ->
            session.play()
            XboxRun(session, settings, { request, media, events -> FakeTransport(clock, request, media, events).also { transport = it } }, null, store, clock, log, { "id" }, report, object : XboxRun.Listener {
                override fun stage(stage: XboxStage) {}
                override fun second(second: XboxSecond) {}
            }).run()
        }
        return transport to report
    }

    @Test fun everyAddressOfTheCloudIsTriedAtOnce() {
        // As the service answered on 2026-12-28: a placeholder and an IPv6 address, which a device without IPv6 cannot reach
        val (transport, report) = run("a=candidate:1 1 UDP 100 13.105.1.2 1000 typ host", "a=candidate:2 1 UDP 2130706431 2603:1::45 9002 typ host")
        val tried = transport.candidates.map { it.address }
        assertTrue(tried.toString(), tried.containsAll(listOf("13.105.1.2", "2603:1::45")))
        assertTrue(report.remoteCandidates.toString(), report.remoteCandidates.any { it.endsWith("(placeholder)") })
    }

    @Test fun theServersOwnAddressIsTriedToo() {
        val (transport, _) = run("a=candidate:1 1 UDP 100 13.105.1.2 1000 typ host", configuration = json("serverDetails" to json("ipV4Address" to "192.0.2.77", "ipV4Port" to 1061)))
        assertTrue(transport.candidates.any { it.address == "192.0.2.77" && it.port == 1061 })
    }

    @Test fun aConsolesTargetCarriesTheGameItIsToOpen() {
        val target = XboxTarget.console(Secrets.CONSOLE_ID).copy(open = "9NGAME1")
        assertEquals(target, XboxTarget.read(target.text))
        assertEquals("the console alone", Secrets.CONSOLE_ID, target.copy(open = null).text)
        assertFalse(Secrets.CONSOLE_ID in target.toString() || "9NGAME1" in target.toString())
    }

    @Test fun aTargetSurvivesTheIntentAndAConsoleIsItsIdAlone() {
        for (target in listOf(XboxTarget.console("F4001122334455AA"), XboxTarget(XboxOffering.CLOUD_FREE, "A TITLE")))
            assertEquals(target.offering to target.id, XboxTarget.read(target.text).run { offering to id })
        assertEquals("F4001122334455AA", XboxTarget.console("F4001122334455AA").text)
    }
}
