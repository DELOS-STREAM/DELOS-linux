package com.limelight.xbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.nvstream.NvConnectionListener
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.online.HttpsAnswer
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.xbox.XboxProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The stream activity's view of an XBOX stream, against the scripted service and transport: what it hears, and that every end ends the session. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.limelight.shadows.ShadowMoonBridge::class])
class XboxConnectionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = FakeClock()
    private val service = FakeService(clock)
    private val lines = Collections.synchronizedList(ArrayList<String>())
    private val log = XboxLog { lines += it }
    private val store = FakeStore()
    private val renderer = XboxStreamPartsTest.Renderer()
    private var transport: FakeTransport? = null
    private var play: (FakeTransport) -> Unit = {}
    /** Whether a first picture comes. */
    private var picture = true
    private val heard = Collections.synchronizedList(ArrayList<String>())
    private val over = CountDownLatch(1)
    private var asked = 0
    /** The second from which on the decoder gives nothing back. */
    private var stuckFrom = Int.MAX_VALUE
    private lateinit var streamPrefs: PreferenceConfiguration
    /** The activity's answer to a refusing decoder: lowers the stream's mode, or returns false when nothing is left. */
    private var lower: ((PreferenceConfiguration) -> Boolean)? = null

    private val listener = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(NvConnectionListener::class.java)) { _, method, args ->
        heard += method.name + args.orEmpty().joinToString("") { " $it" }
        if (method.name == "connectionTerminated" || method.name == "stageFailed" && lower == null) over.countDown()
        if (method.name == "lowerVideoMode") lower?.invoke(streamPrefs)?.let { return@newProxyInstance it }
        when (method.returnType) { Boolean::class.javaPrimitiveType -> false; Int::class.javaPrimitiveType -> 0; else -> null }
    } as NvConnectionListener

    private fun connection(hasTransport: Boolean = true, target: XboxTarget = XboxTarget.console(Secrets.CONSOLE_ID)): XboxConnection {
        val signIn = XboxSignIn(service, clock, log)
        val tokens = XboxTokens(service, clock, store, log).apply { signIn(signIn.await(signIn.start())) }
        val prefs = PreferenceConfiguration.readPreferences(context, XboxPrefs.prefs(context)).also { streamPrefs = it }
        val factory = XboxTransportFactory { request, media, events ->
            FakeTransport(clock, request, media, events).also { t ->
                transport = t
                t.onCandidate = { it.connect(); if (picture) clock.after(1_000) { t.media!!.picture(XboxStreamPartsTest.key(1, 2560, 1440)) }; play(t) }
            }
        }
        return XboxConnection(target, prefs, XboxPrefs.prefs(context), service, { tokens }, store, clock, log, factory.takeIf { hasTransport }, queueNotice = { "wait $it" }, idleNotice = { "still there?" }, openNotice = { "start it there" }, microphoneNotice = { "no voice" }, openMicrophone = openMicrophone, beside = { it(); AutoCloseable {} }, decodedAndShown = { if (++asked < stuckFrom) intArrayOf(asked * 45, asked * 44) else intArrayOf(stuckFrom * 45, stuckFrom * 44) }) { 6 }
    }

    /** The device's microphone: what was sent into it goes to the stream. Null: DELOS may not record. */
    private var openMicrophone: (((ByteArray) -> Unit, () -> Unit) -> AutoCloseable)? = { send, _ -> voice = send; AutoCloseable { voice = null } }
    private var voice: ((ByteArray) -> Unit)? = null

    /** The setting is on and the service answers the second offer with [answers], in this order; null: not yet. */
    private fun microphone(vararg answers: String?) {
        XboxPrefs.prefs(context).edit().putBoolean(com.limelight.ps.PsPrefs.MICROPHONE, true).commit()
        service.override = { r, before ->
            when (r.step) {
                "microphone offer" -> HttpsAnswer(202, "")
                "microphone answer" -> answers.getOrElse(before) { answers.last() }?.let { FakeService.ok(json("exchangeResponse" to json("sdp" to it, "sdpType" to "answer").toString())) } ?: HttpsAnswer(204, "")
                else -> null
            }
        }
    }

    private val takes = FakeService.answerSdp().replaceFirst("a=sendonly", "a=sendrecv")

    @Test fun withoutTheSettingNothingAsksForAMicrophone() {
        val connection = untilItEnds()
        assertTrue(service.steps().none { "microphone" in it } && lines.none { "microphone" in it })
        assertNull(transport!!.microphone)
        assertFalse(connection.microphoneAvailable || connection.microphoneRefused)
        assertTrue(connection.microphoneMuted)
        assertEnded()
    }

    @Test fun theMicrophoneIsOfferedOnceThePictureRunsAndIsHeardUntilItIsMuted() {
        // The first answer may still be there
        microphone(null, FakeService.answerSdp(), takes)
        lateinit var connection: XboxConnection
        val seen = ArrayList<Any>()
        play = { t ->
            clock.after(3_000) { seen += service.count("microphone offer") }
            clock.after(20_000) {
                seen += connection.microphoneAvailable
                voice!!(ByteArray(80))
                connection.setMicrophoneMuted(true)
                seen += voice == null
                connection.setMicrophoneMuted(false)
                connection.setInFront(false)
                seen += voice == null
                connection.setInFront(true)
                voice!!(ByteArray(80))
            }
        }
        connection = connection()
        untilItEnds(connection)
        assertEquals(listOf<Any>(0, true, true, true), seen)
        assertEquals(1 to 3, service.count("microphone offer") to service.count("microphone answer"))
        assertEquals(listOf(960, 960), transport!!.voice)
        val offer = parseObject(service.requests.single { it.step == "microphone offer" }.body!!)!!
        assertTrue("a=ssrc:${transport!!.microphone!!.second} cname:delos" in offer.text("sdp")!!)
        assertEquals(takes, transport!!.microphone!!.first)
        assertNull("closed with the stream", voice)
        assertFalse(heard.any { it.startsWith("displayMessage") })
        assertTrue(lines.any { it.startsWith("microphone offer: audio: 111 opus/48000/2") && it.endsWith("sendrecv") })
        assertEnded()
    }

    /** Whether the microphone was refused, and whether it was there, a minute into the stream; returns after its end. */
    private fun refusedWhileStreaming(): Pair<Boolean, Boolean>? {
        lateinit var connection: XboxConnection
        var seen: Pair<Boolean, Boolean>? = null
        play = { clock.after(60_000) { seen = connection.microphoneRefused to connection.microphoneAvailable } }
        connection = connection()
        untilItEnds(connection)
        return seen
    }

    @Test fun aRefusedMicrophoneLeavesTheStreamAsItWasAndIsSaidOnce() {
        microphone(FakeService.answerSdp().replace("m=audio 9", "m=audio 0"))
        assertEquals("the menu's row says so", true to false, refusedWhileStreaming())
        assertEquals(1, heard.count { it == "displayMessage no voice" })
        assertNull("the transport never heard of it", transport!!.microphone)
        assertEquals("the stream went on to its own end", "connectionTerminated -1", heard.last())
        assertEquals(180, asked)
        assertEnded()
    }

    @Test fun aMicrophoneWithoutAnAnswerIsARefusalToo() {
        microphone(null)
        assertEquals(true to false, refusedWhileStreaming())
        assertEquals(1, heard.count { it == "displayMessage no voice" })
        assertEquals("connectionTerminated -1", heard.last())
        assertEnded()
    }

    @Test fun aMicrophoneThatDiesSaysSoInTheMenuAndTheStreamGoesOn() {
        microphone(takes)
        lateinit var died: () -> Unit
        openMicrophone = { _, failed -> died = failed; AutoCloseable {} }
        lateinit var connection: XboxConnection
        val seen = ArrayList<Pair<Boolean, Boolean>>()
        fun look() { seen += connection.microphoneAvailable to connection.microphoneRefused }
        play = { clock.after(30_000) { look(); died(); look() } }
        connection = connection()
        untilItEnds(connection)
        assertEquals(listOf(true to false, false to true), seen)
        assertEquals("the service took it: no word against it", 0, heard.count { it.startsWith("displayMessage") })
        assertEquals(180, asked)
    }

    @Test fun withoutThePermissionNothingIsAskedOfTheService() {
        microphone(takes)
        openMicrophone = null
        val connection = untilItEnds()
        assertEquals(0, service.count("microphone offer"))
        assertFalse(connection.microphoneAvailable || connection.microphoneRefused)
        assertTrue(lines.any { "not permitted" in it })
    }

    /** The stream's thread waits as it does in real time, until something interrupts it. */
    private fun untilInterrupted(): Nothing = SystemXboxClock.run { sleep(60_000); error("not interrupted") }

    /** Streams until the stream ends by itself, then leaves as the activity does. */
    private fun untilItEnds(connection: XboxConnection = connection()): XboxConnection {
        connection.start(mock(AudioRenderer::class.java), renderer, listener)
        assertTrue("the stream ends", over.await(20, TimeUnit.SECONDS))
        connection.stop()
        return connection
    }

    private fun assertEnded() {
        assertEquals("DELETE session end", service.steps().last())
        assertNull(store.pendingSession)
        transport?.let { assertTrue(it.closed) }
        assertTrue(lines.any { it.startsWith("result: ") })
        for (secret in Secrets.all) assertFalse(secret, lines.any { secret in it })
    }

    @Test fun aStreamStartsWithItsFirstPictureAndEndsWhenTheConsoleGoesSilent() {
        val connection = untilItEnds()
        assertEquals(listOf("stageStarting XBOX session", "stageComplete XBOX session", "stageStarting XBOX connection", "stageComplete XBOX connection", "connectionStarted",
            "connectionStatusUpdate ${MoonBridge.CONN_STATUS_POOR}", "connectionTerminated -1").filter { "Status" !in it }, heard.filter { "Status" !in it && "umble" !in it })
        assertEquals(listOf("nanoTime", "arrivalRate", "setup 2560×1440@60", "start"), renderer.calls.take(4))
        assertEquals(listOf("stop", "cleanup"), renderer.calls.takeLast(2))
        assertNull("the result overlay tells it, with its retry", connection.problem)
        assertTrue("the decoder's time goes to the console", transport!!.decodeTimes.all { it == 6 } && transport!!.decodeTimes.isNotEmpty())
        val stats = connection.consoleStats()
        assertEquals(20_000, stats.targetKbps)
        assertTrue("an unasked size stays the console's choice", transport!!.texts.none { "ResolutionUpdate" in it.second })
        assertEquals(5L shl 32, connection.estimatedRttInfo)
        assertEnded()
    }

    @Test fun leavingEndsTheSessionAtOnceAndTellsNoFailure() {
        val streaming = CountDownLatch(1)
        play = { clock.after(5_000) { streaming.countDown(); untilInterrupted() } }
        var decoder: String? = null
        service.override = { r, _ -> if (r.step == "session end") decoder = renderer.calls.last(); null }
        val connection = connection()
        connection.start(mock(AudioRenderer::class.java), renderer, listener)
        assertTrue(streaming.await(20, TimeUnit.SECONDS))
        connection.stop()
        assertEquals("the surface is going: the decoder does not wait for the service", "cleanup", decoder)
        assertEnded()
        assertFalse(heard.any { it.startsWith("connectionTerminated") || it.startsWith("stageFailed") })
        assertEquals("cleanup", renderer.calls.last())
        assertTrue("the decoder's threads are waited for", renderer.stopCouldWait)
    }

    @Test fun leavingWhileAnEarlierStreamStillStopsIsNoCrash() {
        val waiting = CountDownLatch(1)
        var crash: Throwable? = null
        val patient = object : NvConnectionListener by listener {
            override fun stageStarting(stage: String?) {
                Thread.currentThread().setUncaughtExceptionHandler { _, e -> crash = e }
                waiting.countDown()
                Thread.sleep(60_000)
            }
        }
        val connection = connection()
        val before = service.steps().size
        connection.start(mock(AudioRenderer::class.java), renderer, patient)
        assertTrue(waiting.await(20, TimeUnit.SECONDS))
        connection.stop()
        assertNull(crash)
        assertEquals("nothing was asked for and nothing is told", before to emptyList<String>(), service.steps().size to heard.toList())
    }

    @Test fun aDecoderThatHangsDoesNotHoldTheEnd() {
        val hung = CountDownLatch(1)
        play = { t -> clock.after(2_000) {
            renderer.hanging = CountDownLatch(1)
            // The transport waits for its picture thread when it closes
            t.pictures = kotlin.concurrent.thread { hung.countDown(); t.media!!.picture(XboxStreamPartsTest.key(2, 2560, 1440)) }
            assertTrue(hung.await(20, TimeUnit.SECONDS))
            untilInterrupted()
        } }
        val connection = connection()
        connection.start(mock(AudioRenderer::class.java), renderer, listener)
        assertTrue(hung.await(20, TimeUnit.SECONDS))
        val from = System.nanoTime()
        connection.stop()
        assertTrue("at once", System.nanoTime() - from < 5_000_000_000)
        assertEnded()
    }

    @Test fun theControllersAndTheirStatesReachTheConsoleAndItsRumbleTheListener() {
        lateinit var connection: XboxConnection
        play = { t ->
            clock.after(2_000) {
                connection.sendControllerInput(0, 1, ControllerPacket.A_FLAG, 0, 0, 0, 0, 0, 0)
                connection.sendControllerArrivalEvent(1, 1, 0, 0, 0)
                connection.sendControllerInput(1, 3, ControllerPacket.B_FLAG, 0, 0, 0, 0, 0, 0)
                t.rumble(XboxRumble(0, 100, 0, 20, 0, 100, 0, 0))
            }
            clock.after(4_000) { connection.sendControllerInput(0, 1, 0, 0, 0, 0, 0, 0, 0) }
        }
        connection = connection()
        untilItEnds(connection)
        val t = transport!!
        assertEquals(listOf(0 to XboxButton.A, 1 to XboxButton.B, 0 to 0), t.pads.map { it.first to it.second.buttons }.distinct())
        assertEquals(listOf(0 to true, 1 to true, 1 to false), t.texts.filter { "gamepadChanged" in it.second }
            .map { parseObject(it.second)!!.run { get("gamepadIndex").asInt to flag("wasAdded") } })
        assertEquals(listOf("rumble 0 -1 0", "rumbleTriggers 0 13107 0", "rumble 0 0 0", "rumbleTriggers 0 0 0"), heard.filter { it.startsWith("rumble") })
    }

    @Test fun aSizeThatIsNotSentIsSaidPlainly() {
        XboxPrefs.setSize(XboxPrefs.prefs(context), "1440")
        untilItEnds()
        assertEquals("once, ten seconds after the request", listOf("quality: asked for 1440, a smaller picture came: 1920 × 1080, 10 s after the request"), lines.filter { it.startsWith("quality:") })
        assertTrue(lines.toString(), lines.any { "Quality: asked for 1440, a smaller picture came: 1920 × 1080" in it })
        assertTrue(lines.toString(), lines.any { "20.0 in the highest second, 20.1 or less in 95 % of them, 30 asked for" in it })
    }

    private fun asksAt(size: String, cloud: Boolean, lines: (Int) -> Int): List<String> {
        XboxPrefs.setSize(XboxPrefs.prefs(context), size)
        play = { it.lines = lines }
        untilItEnds(if (cloud) connection(target = XboxTarget(XboxOffering.CLOUD, Secrets.TITLE)) else connection())
        return control()
    }

    @Test fun aCloudThatStaysLargerThan720IsAskedForThePlainTierOnceMore() {
        assertEquals(listOf("720", "720HQ", "720"), asksAt("720", cloud = true) { 1080 })
        assertEquals(listOf("quality: asked for 720HQ, a larger picture came: 1920 × 1080, 6 s after the request; now 720 alone",
            "quality: asked for 720, a larger picture came: 1920 × 1080, 10 s after the request"), lines.filter { it.startsWith("quality:") })
        assertTrue(lines.any { it.startsWith("channels: asked for 720, then 720HQ, 1280 × 720 at") })
        assertTrue(lines.any { "Quality: asked for 720, a larger picture came: 1920 × 1080 (before that 720HQ)" in it })
    }

    @Test fun aCloudThatTakes720IsNotAskedAgainWhateverComesLater() {
        assertEquals(listOf("720", "720HQ"), asksAt("720", cloud = true) { if (it in 4..30) 720 else 1080 })
        assertEquals(listOf("quality: asked for 720HQ, 1280 × 720 came, 10 s after the request"), lines.filter { it.startsWith("quality:") })
    }

    @Test fun aConsoleIsAskedFor720OnceAndForThePlainTierOnlyWhenItStaysLarger() {
        assertEquals(listOf("720HQ"), asksAt("720", cloud = false) { if (it < 4) 1080 else 720 })
    }

    @Test fun aConsoleThatStaysLargerThan720GetsThePlainTierToo() {
        assertEquals(listOf("720HQ", "720"), asksAt("720", cloud = false) { 1080 })
    }

    @Test fun theLargerSizesAreAskedForAloneAndOnceInTheCloud() {
        assertEquals(listOf("1080HQ"), asksAt("1080", cloud = true) { 1440 })
    }

    @Test fun theLargestSizeIsAskedForAloneAndOnceInTheCloud() {
        assertEquals(listOf("1440"), asksAt("1440", cloud = true) { 1080 })
    }

    @Test fun aLongQueueSaysSoAgain() {
        service.states.clear()
        service.states += List(40) { FakeService.state("WaitingForResources") } + FakeService.state("Provisioned")
        untilItEnds(connection(target = XboxTarget(XboxOffering.CLOUD, Secrets.TITLE)))
        assertEquals("at once and every 15 s of 40", 3, heard.count { it == "stageStarting XBOX cloud queue" })
        assertEquals(1, heard.count { it == "stageComplete XBOX cloud queue" })
        assertEquals("the minutes once", 1, heard.count { it.startsWith("displayMessage") })
    }

    @Test fun aGameQuitInTheMenuOfXboxEndsCalmly() {
        play = { t -> clock.after(5_000) { t.receive(json("type" to "TransactionStart", "id" to "7",
            "target" to "/streaming/sessionLifetimeManagement/serverInitiatedDisconnect", "content" to json("reason" to "KickForStopCommand").toString()).toString()) } }
        val connection = untilItEnds(connection(target = XboxTarget(XboxOffering.CLOUD, Secrets.TITLE)))
        assertEquals("connectionTerminated ${MoonBridge.ML_ERROR_GRACEFUL_TERMINATION}", heard.single { it.startsWith("connectionTerminated") })
        assertNull(connection.problem)
        val shown = XboxCloud.lastRun
        assertTrue(shown.toString(), shown.first().startsWith("It works") && shown.none { "Failed" in it } && "Ended: the game was quit in XBOX's own menu" in shown)
        assertEnded()
    }

    @Test fun inputThatStartsOverLeavesNoMotorRunning() {
        play = { t -> clock.after(2_000) { t.rumble(XboxRumble(0, 100, 0, 0, 0, 2550, 0, 235)); t.revive() } }
        untilItEnds()
        assertEquals(listOf("rumble 0 -1 0", "rumble 0 0 0"), heard.filter { it.startsWith("rumble ") })
    }

    @Test fun whatEndedTheStreamNamesItsPage() {
        play = { t -> clock.after(5_000) { t.receive(json("type" to "TransactionStart", "id" to "7",
            "target" to "/streaming/sessionLifetimeManagement/serverInitiatedDisconnect", "content" to json("reason" to "KickByNewSession").toString()).toString()) } }
        assertEquals(XboxProblem.OTHER_DEVICE.name, untilItEnds().problem)
        assertTrue("connectionTerminated -1" in heard)
        assertEnded()
    }

    @Test fun aStartThatFailsSaysWhichStageAndLeavesNoSession() {
        service.states.clear()
        service.states += FakeService.state("Failed", "WNSError", "WaitingForServerToRegister")
        val connection = untilItEnds()
        assertEquals(listOf("stageStarting XBOX session", "stageFailed XBOX session 0 -1"), heard.toList())
        assertEquals(XboxProblem.UNREACHABLE.name, connection.problem)
        assertEnded()
        assertTrue(renderer.calls.isEmpty())
    }

    @Test fun aDecoderThatCannotStartIsBlamedAndNotTheConsole() {
        val refusing = XboxStreamPartsTest.Renderer(setupResult = -1)
        val connection = connection()
        // The picture comes on the transport's own thread, not on the stream's
        play = { t -> clock.after(500) { Thread { t.media!!.picture(XboxStreamPartsTest.key(1, 1280, 720)) }.start(); untilInterrupted() } }
        connection.start(mock(AudioRenderer::class.java), refusing, listener)
        assertTrue(over.await(20, TimeUnit.SECONDS))
        connection.stop()
        assertEquals("told once, with no lower mode left", listOf("stageFailed video stream 0 -1", "lowerVideoMode null"), heard.dropWhile { !it.startsWith("stageFailed") })
        assertNull(connection.problem)
        assertEnded()
    }

    private fun control() = transport!!.texts.filter { it.first == "control" }.mapNotNull { parseObject(it.second)!!.text("resolutionAlias") }
    private fun setups() = renderer.calls.filter { it.startsWith("setup") }

    private fun detailsOf(connection: XboxConnection) = connection.describeEnd(context.resources, -1).details

    @Test fun aDecoderThatGivesUpEndsTheStream() {
        play = { t -> clock.after(5_000) { renderer.broken = IllegalStateException("codec"); Thread { t.media!!.picture(XboxStreamPartsTest.key(2, 2560, 1440)) }.start(); untilInterrupted() } }
        val connection = untilItEnds()
        assertEquals("connectionTerminated -1", heard.last())
        assertTrue(detailsOf(connection), "DECODER · IllegalStateException" in detailsOf(connection))
        assertEnded()
    }

    @Test fun aPictureThatStandsStillWhileTheStreamGoesOnEndsIt() {
        stuckFrom = 20
        renderer.hanging = CountDownLatch(1).also { it.countDown() }
        play = { t -> for (n in 2..60) clock.after(n * 1_000L - 500) { t.media!!.picture(XboxStreamPartsTest.key(n, 2560, 1440)) } }
        val connection = untilItEnds()
        assertTrue(detailsOf(connection), "DECODER · stands_still" in detailsOf(connection))
        assertEquals("ten seconds, not the whole stream", 30, asked)
        assertEnded()
    }

    /** Pictures come, but the transport keeps them until a keyframe is whole: the decoder is not to blame. */
    @Test fun aPictureThatWaitsForAKeyframeForLongIsTheConnections() {
        stuckFrom = 20
        renderer.hanging = CountDownLatch(1).also { it.countDown() }
        val connection = untilItEnds()
        assertTrue(detailsOf(connection), "CONNECTION_LOST · stands_still" in detailsOf(connection))
        assertEquals(35, asked)
        assertEnded()
    }

    @Test fun soundWithoutAPictureIsAFailedStart() {
        picture = false
        val connection = untilItEnds()
        assertEquals("stageFailed XBOX connection 0 -1", heard.last())
        assertTrue(detailsOf(connection), "first picture · TIMED_OUT" in detailsOf(connection))
        assertEquals(15, asked)
        assertEnded()
    }

    @Test fun theServicesReasonsHaveTheirPagesAndItsWarningIsShown() {
        fun told(reason: String) = json("type" to "TransactionStart", "id" to "7", "target" to "/streaming/sessionLifetimeManagement/serverInitiatedDisconnect", "content" to json("reason" to reason).toString()).toString()
        play = { t -> clock.after(5_000) { t.receive(told("WarningForBeingIdle")) }; clock.after(9_000) { t.receive(told("KickForBeingIdle")) } }
        assertEquals(XboxProblem.IDLE.name, untilItEnds(connection(target = XboxTarget(XboxOffering.CLOUD, Secrets.TITLE))).problem)
        assertEquals(1, heard.count { it == "displayMessage still there?" })
        val idle = XboxException(XboxFailure.ENDED_BY_SERVICE, "stream", code = "KickForOutOfStreamingTime")
        assertEquals(XboxProblem.PLAYTIME, XboxConnection.problemOf(idle, true))
    }

    @Test fun aStreamThatNothingPressedReachesIsEnded() {
        play = { t -> t.acknowledges = false }
        val connection = untilItEnds()
        assertTrue(detailsOf(connection), "channels · CONNECTION_LOST · not_ready" in detailsOf(connection))
        assertEnded()
    }

    @Test fun aChannelThatDidNotTakeTheAuthorizationIsAskedAgain() {
        play = { t -> t.refusals = 2 }
        untilItEnds()
        assertEquals(1, transport!!.texts.count { "authorizationRequest" in it.second })
        assertTrue(lines.any { "configuration sent" in it })
    }

    @Test fun aRefusingDecoderGetsASmallerPictureInTheSameSession() {
        renderer.lines = 1080
        lower = { it.width = 1920; it.height = 1080; true }
        play = { t ->
            clock.after(2_000) { assertFalse(t.media!!.picture(XboxStreamPartsTest.key(2, 2560, 1440))) }
            clock.after(3_000) { assertTrue(t.media!!.picture(XboxStreamPartsTest.key(3, 1920, 1080))) }
        }
        untilItEnds()
        assertEquals(listOf("stageFailed video stream 0 -1", "lowerVideoMode null", "stageComplete XBOX connection", "connectionStarted"),
            heard.dropWhile { !it.startsWith("stageFailed") }.filter { "Status" !in it }.take(4))
        assertEquals(listOf("setup 2560×1440@60", "setup 1920×1080@60"), setups())
        assertEquals("nothing was asked before", listOf("1080HQ"), control())
        assertTrue("the display's size follows", transport!!.texts.filter { "dimensionschanged" in it.second }.let { it.size == 2 && "1080" in it.last().second })
        assertEquals(1, service.count("session start"))
        assertEnded()
    }

    @Test fun aLowerRateIsAskedForAsWell() {
        renderer.lines = 720
        lower = { prefs -> renderer.lines = 1440; prefs.fps = 30f; true }
        play = { t -> clock.after(2_000) { t.media!!.picture(XboxStreamPartsTest.key(2, 2560, 1440)) } }
        untilItEnds()
        assertEquals(listOf("setup 2560×1440@60", "setup 2560×1440@30"), setups())
        assertEquals(listOf("Auto"), control())
        assertTrue(transport!!.texts.any { "\"maxFPS\":30" in it.second })
    }

    /** A console starts with its own size and only then takes the one asked for: a refusal of the first says nothing of the second. */
    @Test fun theConsolesFirstPictureIsNoRefusalOfTheSizeThatWasChosen() {
        XboxPrefs.setSize(XboxPrefs.prefs(context), "1080")
        renderer.lines = 1080
        play = { t -> clock.after(2_000) { t.media!!.picture(XboxStreamPartsTest.key(2, 1920, 1080)) } }
        untilItEnds()
        assertTrue("connectionStarted" in heard)
        assertTrue(heard.none { it.startsWith("stageFailed") || it.startsWith("lowerVideoMode") })
        assertEquals(listOf("1080HQ"), control())
    }

    @Test fun aSizeLoweredBeforeTheStartIsAskedForAndWaitedFor() {
        val connection = connection()
        // What DecoderFallback.atStart does with a decoder known to refuse 1440 lines
        streamPrefs.width = 1920
        streamPrefs.height = 1080
        play = { t -> clock.after(2_000) { t.media!!.picture(XboxStreamPartsTest.key(2, 1920, 1080)) } }
        untilItEnds(connection)
        assertEquals("the larger first picture never reaches the decoder", listOf("setup 1920×1080@60"), setups())
        assertEquals(listOf("1080HQ"), control())
        assertTrue("b=AS:20000" in transport!!.request.videoSection)
    }

    @Test fun aConsoleThatNeverSendsASmallerPictureEndsTheStart() {
        renderer.lines = 1080
        lower = { it.width = 1920; it.height = 1080; true }
        play = { t -> clock.after(2_000) { t.media!!.picture(XboxStreamPartsTest.key(2, 2560, 1440, 5_000_000)) }
            clock.after(13_000) { lower = null; Thread { t.media!!.picture(XboxStreamPartsTest.key(3, 2560, 1440, 23_000_000)) }.start(); untilInterrupted() } }
        val connection = untilItEnds()
        assertEquals("stageFailed video stream 0 -1", heard.last())
        assertTrue("no_smaller_picture" in connection.describeEnd(context.resources, -1).details)
        assertEnded()
    }

    @Test fun aTitleOfTheCloudIsAskedForInTheChosenSizeAndHasNoConsoleToPutToSleep() {
        XboxPrefs.setSize(XboxPrefs.prefs(context), "720")
        service.states.clear()
        service.states += listOf(FakeService.state("WaitingForResources"), FakeService.state("Provisioning"), FakeService.state("Provisioned"))
        val connection = connection(target = XboxTarget(XboxOffering.CLOUD, Secrets.TITLE))
        assertTrue(connection.leavingQuits)
        connection.rest { error("nothing to put to sleep") }
        untilItEnds(connection)
        assertEquals("the plain tier first, for the regions that ignore the other", listOf("720", "720HQ"), control().take(2))
        assertEquals(listOf("setup 2560×1440@60"), setups())
        assertEquals(0, service.count("console list"))
        assertEquals("displayMessage wait 7", heard.single { it.startsWith("displayMessage") })
        assertEquals("the loader's lines follow the start", listOf("sign-in", "queue", "machine", "connection").flatMap { listOf("stageStarting XBOX cloud $it", "stageComplete XBOX cloud $it") },
            heard.filter { it.startsWith("stage") })
        assertEquals(0, service.count("turn off"))
        val shown = XboxCloud.lastRun
        assertTrue(shown.toString(), shown.any { "cloud xgpuweb, identity windows" in it } && shown.any { it.startsWith("Start: ready after 2 s, 1 s of it") } &&
            shown.any { it.startsWith("Round trip: 5 to 5 ms") })
        for (secret in Secrets.all) assertFalse(secret, shown.any { secret in it })
        assertEnded()
    }

    @Test fun whatOnlyAPcHasReachesNoConsole() {
        val connection = connection()
        assertFalse(connection.supportsKeyboardAndMouse() || connection.supportsRuntimeBitrate() || connection.reportsMoonlightPortFailures())
        assertNull(connection.serverAppVersion)
        org.junit.Assert.assertThrows(java.io.FileNotFoundException::class.java) { connection.setRuntimeBitrate(5_000) }
        assertEquals("the finger on the screen stays the app's", MoonBridge.LI_ERR_UNSUPPORTED, connection.sendTouchEvent(0, 0, 0f, 0f, 0f, 0f, 0f, 0))
        assertEquals(MoonBridge.LI_ERR_UNSUPPORTED, connection.sendControllerTouchEvent(0, 0, 0, 0f, 0f, 0f))
        assertEquals("no round trip is known yet", -1L, connection.estimatedRttInfo)
        assertEquals(0, connection.consoleStats().targetKbps)
        assertEquals(MoonBridge.LI_ERR_UNSUPPORTED, connection.sendControllerMotionEvent(0, MoonBridge.LI_MOTION_TYPE_GYRO, 1f, 1f, 1f))
    }

    @Test fun aPoorConnectionIsToldAndTakenBack() {
        play = { t -> t.silent = 10..15 }
        untilItEnds()
        assertEquals(listOf(MoonBridge.CONN_STATUS_POOR, MoonBridge.CONN_STATUS_OKAY).map { "connectionStatusUpdate $it" }, heard.filter { "Status" in it }.take(2))
    }

    /** Asks for sleep five seconds into the stream, on whose thread the answer is waited for. */
    private fun rest(then: (FakeTransport, Boolean?) -> Unit = { _, _ -> }): Boolean? {
        lateinit var connection: XboxConnection
        var left: Boolean? = null
        play = { t -> clock.after(5_000) {
            val answered = CountDownLatch(1)
            connection.rest { left = it; answered.countDown() }
            assertTrue(answered.await(20, TimeUnit.SECONDS))
            then(t, left)
        } }
        connection = connection()
        untilItEnds(connection)
        assertEnded()
        return left
    }

    @Test fun aConsoleThatTakesTheCommandToSleepEndsTheStreamWithoutAnError() {
        service.override = { r, _ -> if (r.step == "turn off") HttpsAnswer(200, "{}") else null }
        assertEquals(true, rest { t, _ -> assertEquals("the session is still there", 0, service.count("session end")); t.link(XboxLink.DISCONNECTED) })
        assertEquals("connectionTerminated ${MoonBridge.ML_ERROR_GRACEFUL_TERMINATION}", heard.last())
    }

    @Test fun aConsoleThatRefusesToSleepKeepsPlaying() {
        service.override = { r, _ -> if (r.step == "turn off") FakeService.error(403, "RemoteManagementDisabled") else null }
        assertEquals(false, rest())
        assertEquals("a later end is an ordinary one", "connectionTerminated -1", heard.last())
        assertTrue(lines.any { "HTTP 403 RemoteManagementDisabled" in it })
    }

    @Test fun aBuildWithoutTheTransportStartsNothing() {
        val connection = untilItEnds(connection(hasTransport = false))
        assertEquals("stageFailed XBOX session 0 -1", heard.last())
        assertEquals(0, service.count("session start"))
        val text = connection.describeFailure(context.resources, "XBOX session", -1, "Living room", false)
        assertTrue(text.details, "transport" in text.details)
        assertEquals("Something went wrong while connecting to the console.", text.sentence)
        assertTrue("transport" in connection.describeEnd(context.resources, -1).details)
    }

    private val withGame = XboxTarget.console(Secrets.CONSOLE_ID).copy(open = "9NGAME1")

    /** Lets the stream go on until [happened]: the command has a thread of its own. */
    private fun holdUntil(happened: () -> Boolean) {
        play = { clock.after(3_000) { val until = System.nanoTime() + 5_000_000_000; while (!happened() && System.nanoTime() < until) Thread.sleep(2) } }
    }

    @Test fun theConsoleOpensTheGameOnceTheConnectionStands() {
        service.override = { r, _ -> if (r.step == XboxCommands.OPEN) { assertTrue("the start is over", transport!!.texts.isNotEmpty() || service.count("candidates") > 0); FakeService.ok(json("status" to json("errorCode" to "OK"))) } else null }
        val connection = connection(target = withGame)
        assertNull("not sent yet: Try again opens it again", connection.again)
        holdUntil { service.count(XboxCommands.OPEN) == 1 }
        untilItEnds(connection)
        assertEquals("once", 1, service.count(XboxCommands.OPEN))
        assertTrue("after the session, which woke the console", service.steps().run { indexOf("POST ${XboxCommands.OPEN}") > indexOf("POST session start") })
        assertEquals("Try again only connects", Secrets.CONSOLE_ID, connection.again)
        assertTrue(heard.none { it.startsWith("displayMessage") })
        assertTrue(lines.none { "9NGAME1" in it })
    }

    @Test fun aRefusedCommandIsSaidAndTheStreamGoesOn() {
        service.override = { r, _ -> if (r.step == XboxCommands.OPEN) FakeService.error(403, "NotAllowed") else null }
        holdUntil { "displayMessage start it there" in heard }
        untilItEnds(connection(target = withGame))
        assertTrue(heard.toString(), "displayMessage start it there" in heard && "connectionStarted" in heard)
    }

    @Test fun aStartThatFailedSentNoCommand() {
        service.states.clear()
        service.states += FakeService.state("Failed", "WNSError", "x")
        val connection = untilItEnds(connection(target = withGame))
        assertEquals(0, service.count(XboxCommands.OPEN))
        assertNull(connection.again)
    }

    @Test fun aGameOfTheCloudNeverSpeaksOfAConsole() {
        service.states.clear()
        service.states += FakeService.state("Failed", "AgentCommandError", "x")
        val cloud = untilItEnds(connection(target = XboxTarget(XboxOffering.CLOUD, Secrets.TITLE)))
        assertEquals(XboxProblem.CLOUD.name, cloud.problem)
        for (text in listOf(cloud.describeFailure(context.resources, "XBOX cloud queue", -1, "Forza", false), cloud.describeEnd(context.resources, -1)))
            assertFalse(text.sentence, "console" in text.sentence)
        assertEquals("Forza" to "", com.limelight.shell.StreamExit.names("XBOX", "Forza", game = true))
        assertEquals("Halo" to "PC", com.limelight.shell.StreamExit.names("Halo", "PC", game = false))
    }

    @Test fun problemsWithAPageOfTheirOwnAndTheRest() {
        fun of(failure: XboxFailure, code: String? = null, started: Boolean = false) = XboxConnection.problemOf(XboxException(failure, "step", code = code), started)
        assertEquals(XboxProblem.SIGN_IN, of(XboxFailure.SIGNED_OUT))
        assertEquals(XboxProblem.SERVICE, of(XboxFailure.NO_NETWORK))
        assertNull("a lost network during play is a lost connection", of(XboxFailure.NO_NETWORK, started = true))
        assertNull(of(XboxFailure.ENDED_BY_SERVICE, "KickForNoClientConnection"))
        assertNull(of(XboxFailure.DECODER))
        assertEquals("only a game from the cloud shows it", XboxProblem.CLOUD, of(XboxFailure.REFUSED))
        assertEquals(XboxProblem.RUNNING, of(XboxFailure.REFUSED, "other_session"))
        assertNull(of(XboxFailure.REFUSED, started = true))
    }

    @Test fun theChosenPictureIsAskedForAfterTheAuthorization() {
        XboxPrefs.setSize(XboxPrefs.prefs(context), "1440")
        untilItEnds()
        val control = transport!!.texts.filter { it.first == "control" }.map { it.second }
        assertEquals(listOf("authorizationRequest", "gamepadChanged", "VideoPreference", "userRequestedResolutionUpdate"), control.take(4).map { parseObject(it)!!.text("message") })
        assertEquals("""{"message":"userRequestedResolutionUpdate","resolutionAlias":"1440"}""", control[3])
        assertTrue(control[2], """"dimensions":{"width":2560,"height":1440},"maxFPS":60""" in control[2])
        val size = transport!!.texts.single { "dimensionschanged" in it.second }.second
        assertTrue(size, "2560" in size && "1920" !in size)
        assertTrue("b=AS:30000" in transport!!.request.videoSection)
    }

    @Test fun gyroAimingMovesTheRightStickOfTheFirstController() {
        XboxPrefs.prefs(context).edit().putString("ps_gyro_aim", "aim").commit()
        lateinit var connection: XboxConnection
        play = {
            clock.after(2_000) {
                val gyro = MoonBridge.LI_MOTION_TYPE_GYRO
                connection.sendControllerInput(0, 1, 0, 0, 0, 0, 0, 1000, 2000)
                connection.sendControllerMotionEvent(0, gyro, 0f, 0f, 20f)
                connection.sendControllerInput(0, 1, 0, 0xFF.toByte(), 0, 0, 0, 0, 0)
                connection.sendControllerMotionEvent(0, gyro, 20f, 0f, 0f)
                connection.setGyroAimMode("off")
            }
        }
        connection = connection()
        untilItEnds(connection)
        assertTrue("setMotionEventState 0 ${MoonBridge.LI_MOTION_TYPE_GYRO} 200" in heard)
        val sticks = transport!!.pads.map { it.second.rightX to it.second.rightY }.distinct()
        assertEquals("the pad's own stick first: LT is not held", 1000 to 2000, sticks[0])
        assertTrue("turning right moves it right: $sticks", sticks[1].first > 15_000 && sticks[1].second == 0)
        assertTrue("tilting up moves it up: $sticks", sticks[2].first == 0 && sticks[2].second > 15_000)
        assertEquals("off lets go of it", 0 to 0, sticks[3])
        assertEquals("off", XboxPrefs.prefs(context).getString("ps_gyro_aim", null))
    }

    @Test fun theLogTellsAConsoleThatSendsLessFromADeviceThatShowsLess() {
        untilItEnds()
        assertTrue(lines.toString(), "flow 20: a second 60.0 arrived, 45.0 decoded, 44.0 shown; at most 2 waiting, held 3 ms, 17 ms apart by the console's clock; " +
            "1 times behind, 0 refused; decoding 6 ms" in lines)
        assertTrue(lines.any { it.startsWith("second 10: ") && "rtt 5 ms by REPORT" in it })
        val kept = lines.filter { it.startsWith("result: from second ") }
        assertEquals(listOf("1", "61", "121"), kept.map { it.removePrefix("result: from second ").substringBefore(' ') })
        assertTrue(kept[0], "(arrived/decoded/shown): 60/45/44 60/45/44" in kept[0])
    }

    @Test fun aSleepingConsoleIsWokenByTheStartAndTheLoaderSaysSo() {
        service.power = "ConnectedStandby"
        // Not found twice while it wakes, then slower than a console that is on may be
        val notYet = FakeService.state("Failed", "WNSError", "WaitingForServerToRegister")
        service.states.clear()
        service.states += listOf(notYet, notYet) + List(80) { FakeService.state("Provisioning") } + FakeService.state("Provisioned")
        untilItEnds()
        assertEquals(listOf("stageStarting XBOX session", "stageComplete XBOX session", "stageStarting XBOX wake", "stageComplete XBOX wake", "stageStarting XBOX connection"),
            heard.filter { it.startsWith("stage") }.take(5))
        assertTrue("connectionStarted" in heard)
        assertEquals(3, service.count("session start"))
        assertEnded()
    }

    @Test fun aSleepingConsoleThatNeverWakesIsReportedInTime() {
        service.power = "ConnectedStandby"
        service.states.clear()
        service.states += FakeService.state("Failed", "WNSError", "WaitingForServerToRegister")
        val from = clock.now()
        assertEquals(XboxProblem.UNREACHABLE.name, untilItEnds().problem)
        assertTrue("${clock.now() - from}", clock.now() - from <= XboxStateMachine.WAKE_LIMIT_MS + 60_000)
        assertEquals("stageFailed XBOX wake 0 -1", heard.last())
        assertEnded()
    }
}
