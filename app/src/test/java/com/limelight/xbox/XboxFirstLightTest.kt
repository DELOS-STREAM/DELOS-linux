package com.limelight.xbox

import com.limelight.online.HttpsAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** A whole run against the scripted service and transport: order, limits, errors, the session's end on every way out, and the log. */
class XboxFirstLightTest {
    private val clock = FakeClock()
    private val service = FakeService(clock)
    private val lines = ArrayList<String>()
    private val log = XboxLog { lines += it }
    private val store = FakeStore()
    private var transport: FakeTransport? = null
    private var prepare: (FakeTransport) -> Unit = {}
    private val stages = ArrayList<XboxStage>()
    private val factory = XboxTransportFactory { request, media, events -> FakeTransport(clock, request, media, events).also { transport = it; prepare(it) } }
    private var onStage: (XboxStage) -> Unit = {}
    private val progress = object : XboxRun.Listener {
        override fun stage(stage: XboxStage) { stages += stage; onStage(stage) }
        override fun second(second: XboxSecond) {}
    }

    private fun light(factory: XboxTransportFactory = this.factory): Pair<XboxFirstLight, XboxTokens> {
        val signIn = XboxSignIn(service, clock, log)
        val tokens = XboxTokens(service, clock, store, log)
        tokens.signIn(signIn.await(signIn.start()))
        return XboxFirstLight(service, tokens, store, factory, clock, log) { "00000000-0000-4000-8000-000000000000" } to tokens
    }

    private fun run(test: XboxTest = XboxTest.STANDARD, factory: XboxTransportFactory = this.factory): XboxReport {
        val (light, _) = light(factory)
        return light.run(light.consoles().single(), test, "cs-CZ", 60, progress)
    }

    private fun assertEnded() {
        assertEquals("the session is ended", "DELETE session end", service.steps().last())
        assertNull(store.pendingSession)
        transport?.let { assertTrue(it.closed) }
    }

    @Test fun aGoodRunCountsAMinuteAndSaysWhatItSaw() {
        val report = run()
        assertNull(report.failure?.message, report.failure)
        assertEquals(listOf("play", "Provisioning", "ReadyToConnect", "Provisioned"), report.states)
        assertEquals(XboxStage.entries, stages)
        assertEquals(60, report.seconds.size)
        assertEquals("It works: 1920 × 1080, 60.0 pictures and 20.0 Mbit per second.", report.verdict())
        assertEquals("host IPv4 local network → host IPv4 internet", report.path)
        assertEquals(listOf("host IPv6 Teredo", "host TCP IPv4 internet"), report.remoteCandidates)
        assertEquals("our device has no IPv6: the address inside, on both ports", listOf(40000, 9002), transport!!.candidates.map { it.port })
        assertTrue(report.channelsReady)
        assertEquals(1, service.count("session connect"))
        // 20 s apart, while connecting and through the minute
        assertTrue("${service.count("keepalive")}", service.count("keepalive") in 3..4)
        assertEnded()
    }

    @Test fun theChannelsStartInTheirOrderWhateverOrderTheyOpenIn() {
        run()
        val t = transport!!
        assertEquals("message", t.texts[0].first)
        assertEquals("Handshake", parseObject(t.texts[0].second)!!.text("type"))
        assertEquals("control", t.texts[1].first)
        assertEquals("authorizationRequest", parseObject(t.texts[1].second)!!.text("message"))
        assertEquals("a run without input announces nothing", listOf("start"), t.input)
        assertEquals(XboxChannels.configuration(store.installId).map { it.first }, t.texts.drop(2).take(6).map { parseObject(it.second)!!.text("target") })
        assertEquals("the fake asked for one keyframe", 1, t.texts.count { "videoKeyframeRequested" in it.second })
    }

    @Test fun aRunWithInputAnnouncesTheControllerAndOutlivesTheMinute() {
        lateinit var light: XboxFirstLight
        val pressed = XboxPad(buttons = XboxButton.A, leftY = 32767)
        prepare = { clock.after(10_000) { light.controller(pressed) } }
        light = light().first
        val report = light.run(light.consoles().single(), XboxTest.WITH_INPUT, "cs-CZ", 60, progress)
        assertNull(report.failure?.message, report.failure)
        val t = transport!!
        assertEquals(listOf("+0", "start"), t.input)
        assertEquals(listOf(0 to pressed), t.pads)
        // 7.1: the handshake, the authorization, the controller, only then the input channel
        assertEquals(3, t.textsBeforeInput)
        assertEquals("""{"message":"gamepadChanged","gamepadIndex":0,"wasAdded":true}""", t.texts[2].second)
        assertEquals(180, report.seconds.size)
        assertTrue(report.lines().any { it == "Outlived 60 s: YES, it ran 180 s of 180 s" })
        assertTrue(report.lines().any { it == "Input sent: 1 client metadata, 540 changes, 720 heartbeats; 0 failed, 0 restarts" })
        assertTrue(report.lines().any { it == "Controller: 1 changes of your controller seen" })
        light.controller(XboxPad())
        assertEquals("after the run nothing is sent", 1, t.pads.size)
    }

    @Test fun aKickAfter58SecondsIsReportedAsSuch() {
        prepare = { t -> t.onCandidate = { it.connect(); clock.after(58_300) { t.receive(disconnect("KickForNoClientConnection")) } } }
        val report = run(XboxTest.WITH_INPUT)
        assertEquals("KickForNoClientConnection", report.endReason)
        assertTrue(report.lines().any { it.startsWith("Outlived 60 s: NO") })
    }

    @Test fun deadInputThatRunsAgainAnnouncesTheControllerAnew() {
        prepare = { t -> t.onCandidate = { it.connect(); clock.after(20_000) { t.revive() } } }
        run(XboxTest.WITH_INPUT)
        assertEquals(listOf(true, false, true), transport!!.texts.filter { "gamepadChanged" in it.second }.map { parseObject(it.second)!!.flag("wasAdded") })
    }

    @Test fun everyTransactionOfTheServerIsAnswered() {
        prepare = { t -> t.onCandidate = { it.connect(); clock.after(5_000) {
            t.receive(json("type" to "TransactionStart", "id" to "77", "target" to "/streaming/something/new", "content" to "{}").toString())
            t.receive(json("type" to "Message", "id" to "78", "target" to "/streaming/properties/titleinfo", "content" to "{}").toString())
            t.receive(disconnect("WarningForBeingIdle"))
        } } }
        assertNull("a warning ends nothing", run().failure)
        val answers = transport!!.texts.mapNotNull { parseObject(it.second) }.filter { it.text("type") == "TransactionComplete" }
        assertEquals(listOf("77", "7"), answers.map { it.text("id") })
    }

    private fun disconnect(reason: String) = json("type" to "TransactionStart", "id" to "7",
        "target" to "/streaming/sessionLifetimeManagement/serverInitiatedDisconnect", "content" to json("reason" to reason).toString()).toString()

    @Test fun everyWayOutEndsTheSession() {
        data class Row(val name: String, val failure: XboxFailure, val step: String, val setUp: () -> Unit)
        fun answer(step: String, reply: () -> HttpsAnswer) { service.override = { r, _ -> if (r.step == step) reply() else null } }
        for (row in listOf(
            Row("state error", XboxFailure.REFUSED, "session state") { service.states.clear(); service.states += FakeService.state("Failed", "SomeError") },
            Row("remote features off", XboxFailure.REMOTE_FEATURES_OFF, "session state") {
                service.states.clear(); service.states += FakeService.state("Failed", "WNSError", "WaitingForServerToRegister: disabled streaming") },
            Row("console offline", XboxFailure.CONSOLE_OFFLINE, "session state") {
                service.states.clear(); service.states += FakeService.state("Failed", "WNSError", "WaitingForServerToRegister") },
            Row("console service", XboxFailure.CONSOLE_SERVICE_FAILED, "session state") {
                service.states.clear(); service.states += FakeService.state("Failed", "X", "at xboxstreaminghelper.cpp:1") },
            Row("never ready", XboxFailure.TIMED_OUT, "session state") { service.states.clear(); service.states += FakeService.state("Provisioning") },
            Row("connect refused", XboxFailure.REFUSED, "session connect") {
                service.states.clear(); service.states += FakeService.state("ReadyToConnect")
                answer("session connect") { FakeService.error(400, "BadToken") } },
            Row("offer refused", XboxFailure.REFUSED, "offer") { answer("offer") { FakeService.error(400, "BadSdp") } },
            Row("no answer", XboxFailure.TIMED_OUT, "answer") { answer("answer") { HttpsAnswer(204, "") } },
            Row("session gone", XboxFailure.SESSION_GONE, "answer") { answer("answer") { HttpsAnswer(404, "") } },
            Row("network gone", XboxFailure.NO_NETWORK, "candidates") { answer("candidates") { throw IOException("offline") } },
            Row("no path", XboxFailure.NO_PATH, "network path") { prepare = { t -> t.onCandidate = {} } },
            Row("path but no security", XboxFailure.NOT_SECURED, "secured connection") { prepare = { t -> t.onCandidate = { it.link(XboxLink.PATH_FOUND) } } },
            Row("handshake failed", XboxFailure.NOT_SECURED, "connection") {
                prepare = { t -> t.onCandidate = { it.link(XboxLink.PATH_FOUND); it.link(XboxLink.FAILED) } } },
            Row("connection lost", XboxFailure.CONNECTION_LOST, "connection") {
                prepare = { t -> t.onCandidate = { it.connect(); clock.after(5_000) { t.link(XboxLink.DISCONNECTED) } } } },
            Row("kicked", XboxFailure.ENDED_BY_SERVICE, "stream") {
                prepare = { t -> t.onCandidate = { it.connect(); clock.after(5_000) { t.receive(disconnect("KickByNewSession")) } } } },
            Row("session gone while streaming", XboxFailure.ENDED_BY_SERVICE, "stream") { answer("keepalive") { HttpsAnswer(410, "") } },
        )) {
            service.requests.clear(); service.override = { _, _ -> null }; prepare = {}; transport = null; store.pendingSession = null
            service.states.clear(); service.states += listOf(FakeService.state("Provisioned"))
            row.setUp()
            val report = run()
            assertEquals(row.name, row.failure, report.failure?.failure)
            assertEquals(row.name, row.step, report.failure?.step)
            assertEnded()
        }
    }

    @Test fun aRefusedStartEndsNothingAndNamesTheCode() {
        service.override = { r, _ -> if (r.step == "session start") FakeService.error(400, "NotAllowed") else null }
        val report = run()
        assertEquals(XboxFailure.CANNOT_START, report.failure?.failure)
        assertEquals("NotAllowed", report.failure?.code)
        assertEquals(0, service.count("session end"))
        assertTrue(report.lines().any { "HTTP 400, code NotAllowed" in it })
    }

    @Test fun aWakingConsoleIsAskedSixTimesAndEveryTryIsEnded() {
        service.states.clear(); service.states += FakeService.state("Failed", "AgentCommandError")
        assertEquals(XboxFailure.CONSOLE_BUSY, run().failure?.failure)
        assertEquals(6, service.count("session start"))
        assertEquals(6, service.count("session end"))
        // It wakes at the third try
        service.requests.clear(); service.states.clear()
        service.states += listOf(FakeService.state("Failed", "AgentCommandError"), FakeService.state("Failed", "AgentCommandError"), FakeService.state("Provisioned"))
        assertNull(run().failure)
        assertEquals(3, service.count("session start"))
    }

    @Test fun aConsoleThatSleptHasItsWholeTimeToWake() {
        val (light, tokens) = light()
        val api = XboxApi(service, tokens, XboxIdentity.WINDOWS, log).apply { light.consoles(); consoles() }
        service.states.clear()
        service.states += List(16) { FakeService.state("Failed", "WNSError") } + FakeService.state("Provisioned")
        XboxSession(api, tokens, store, clock, log).use { it.start(XboxTarget.console(Secrets.CONSOLE_ID), "cs-CZ", 60, asleep = true) }
        assertEquals("80 s of refusals", 17, service.count("session start"))
        service.states.clear(); service.states += FakeService.state("Failed", "WNSError")
        val from = clock.now()
        org.junit.Assert.assertThrows(XboxException::class.java) { XboxSession(api, tokens, store, clock, log).use { it.start(XboxTarget.console(Secrets.CONSOLE_ID), "cs-CZ", 60, asleep = true) } }
        assertTrue(clock.now() - from in 115_000L..130_000L)
    }

    @Test fun anExpiredServiceTokenIsRenewedAndTheCallRepeatedOnce() {
        service.override = { r, before -> if (r.step == "offer" && before == 0) HttpsAnswer(401, "") else null }
        assertNull(run().failure)
        assertEquals(2, service.count("offer"))
        assertEquals(2, service.count("streaming login"))
    }

    @Test fun stoppingEndsTheSessionAndKeepsTheStop() {
        onStage = { if (it == XboxStage.STREAMING) throw XboxException(XboxFailure.CANCELLED, "wait").also { Thread.currentThread().interrupt() } }
        val report = run()
        assertTrue("the interrupt is still set for the caller", Thread.interrupted())
        assertEquals(XboxFailure.CANCELLED, report.failure?.failure)
        assertEnded()
    }

    @Test fun aSessionThatCouldNotBeEndedIsEndedAtTheNextStart() {
        service.override = { r, before -> if (r.step == "session end" && before == 0) throw IOException("offline") else null }
        run()
        assertNotNull(store.pendingSession)
        service.states.clear(); service.states += FakeService.state("Provisioned")
        run()
        assertEquals(3, service.count("session end"))
        assertNull(store.pendingSession)
        val ended = service.requests.filter { it.step == "session end" }
        assertTrue(ended.all { it.url == "https://first.xboxlive.com/v5/sessions/home/${Secrets.SESSION}" && it.limitMs == 5_000L })
    }

    @Test fun aDeviceWithoutTheNativeLibrarySaysSo() {
        assertEquals(XboxFailure.TRANSPORT, run(factory = { _, _, _ -> null }).failure?.failure)
        assertEnded()
    }

    @Test fun theStateMachineFollowsEveryOrder() {
        fun walk(vararg states: String): String {
            val machine = XboxStateMachine(0)
            return states.mapIndexed { i, s -> when (val step = machine.next(XboxStateAnswer(s, null, null, null), i * 1000L)) {
                XboxStep.Wait -> "wait"; XboxStep.Connect -> "connect"; XboxStep.Negotiate -> "go"; is XboxStep.Fail -> step.failure.name
            } }.joinToString(" ")
        }
        assertEquals("wait connect wait go", walk("Provisioning", "ReadyToConnect", "ReadyToConnect", "Provisioned"))
        assertEquals("go", walk("Provisioned"))
        assertEquals("wait wait connect go", walk("WaitingForResources", "Provisioning", "ReadyToConnect", "Provisioned"))
        assertEquals("wait REFUSED", walk("Provisioning", "Error"))
        // Time in the queue does not count against the console's minute
        val machine = XboxStateMachine(0)
        fun at(state: String, ms: Long) = machine.next(XboxStateAnswer(state, null, null, null), ms)
        at("WaitingForResources", 0)
        assertEquals(XboxStep.Wait, at("WaitingForResources", 20 * 60_000L))
        assertEquals(XboxStep.Wait, at("Provisioning", 20 * 60_000L + 30_000))
        assertTrue(at("Provisioning", 21 * 60_000L + 31_000) is XboxStep.Fail)
        // Details whose fields are all null are no error
        assertNull(XboxStateAnswer.read(parseObject(FakeService.state("Provisioning").body)!!).code)
        assertEquals("the real service token goes nowhere else", listOf("WaitingForResources", "Provisioning"), machine.sequence)
    }

    @Test fun aTransferToAForeignHostIsNotFollowed() {
        service.states.clear()
        service.states += FakeService.ok(json("state" to "Provisioning", "transferUri" to "https://evil.example/x"))
        service.states += FakeService.ok(json("state" to "Provisioning", "transferUri" to "https://third.xboxlive.com/x"))
        service.states += FakeService.state("Provisioned")
        run()
        assertFalse(service.requests.any { "evil" in it.url })
        assertEquals("https://third.xboxlive.com/v5/sessions/home/${Secrets.SESSION}/sdp", service.requests.first { it.step == "offer" }.url)
    }

    @Test fun nothingSecretReachesTheLogOrTheReport() {
        val shown = ArrayList<String>()
        for (test in XboxTest.entries) {
            service.states.clear(); service.states += FakeService.state("Provisioned")
            shown += run(test).lines()
        }
        // Failures quote the service: its text names the player and the session
        service.states.clear()
        service.states += FakeService.state("Failed", "Oops", "${Secrets.GAMERTAG} on ${Secrets.CONSOLE_ID} in ${Secrets.SESSION} from ${Secrets.ITS_ADDRESS}")
        shown += run().lines()
        service.override = { r, _ -> if (r.step == "streaming token") FakeService.error(401, "code with spaces ${Secrets.XSTS}") else null }
        runCatching { light().first.consoles() }.exceptionOrNull()?.let { shown += it.message.orEmpty() }

        assertTrue("the log was written", lines.size > 50)
        assertTrue("the redacted answer is in it", lines.any { it.startsWith("answer: a=fmtp:127") })
        for (line in lines + shown) for (secret in Secrets.all) assertFalse("$secret in: $line", line.contains(secret, ignoreCase = true))
        // The headers' and bodies' values as they went out
        val sent = service.requests.flatMap { it.headers.values.filter { v -> v.startsWith("Bearer") || v.startsWith("XBL") } + it.toString() }
        assertTrue(sent.any { it.startsWith("Bearer") })
        for (line in lines) assertFalse(line, "Bearer" in line || XboxConstants.CONTROL_ACCESS_KEY in line)
    }

    @Test fun whatLooksSecretIsRemovedEvenWhenNobodySaidSo() {
        for ((text, clean) in listOf(
            "Authorization: Bearer abc.def" to "Authorization: (removed)",
            "at 192.168.1.20 now" to "at (removed) now",
            "at 2001:0:4136:e378:8000:63bf:3fff:fdd2 now" to "at (removed) now",
            "console F4001122334455AA" to "console (removed)",
            "id 0f0e0d0c-0b0a-4908-8706-050403020100." to "id (removed).",
            "t eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.x" to "t (removed)",
            "a=fmtp:102 level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42e01f" to
                "a=fmtp:102 level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42e01f",
            "second 10: 1920 × 1080, 60 pictures, 20.0 Mbit" to "second 10: 1920 × 1080, 60 pictures, 20.0 Mbit",
        )) assertEquals(clean, XboxLog { }.clean(text))
    }
}
