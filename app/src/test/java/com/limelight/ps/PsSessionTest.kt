package com.limelight.ps

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.limelight.nvstream.NvConnectionListener
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.av.video.VideoDecoderRenderer
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shadows.ShadowPsDiscovery
import com.limelight.shadows.ShadowPsSenkusha
import com.limelight.shell.platform.Context
import com.limelight.shell.ps.PsConsole
import com.limelight.shell.ps.PsConsoleStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.lang.reflect.Proxy
import java.net.DatagramSocket
import java.net.InetAddress
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A whole PlayStation session from the start to the end against a console on this computer: the loader's steps, the picture, the pad and a lost link. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, shadows = [ShadowMoonBridge::class, ShadowPsDiscovery::class, ShadowPsSenkusha::class])
class PsSessionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val registered = PsRegisteredConsole(PsTarget.PS5_1, "0a0b0c0d".toByteArray(), ByteArray(16) { it.toByte() }, byteArrayOf(1, 2, 3, 4, 5, 6), "PS5", 2)
    private val told = LinkedBlockingQueue<String>()
    private val pictures = LinkedBlockingQueue<Triple<Int, Int, ByteArray>>()
    /** What the decoder says to the next pictures. */
    @Volatile private var needsKeyframe = false
    private val prefs = PreferenceConfiguration().apply { videoFormat = PreferenceConfiguration.FormatOption.FORCE_H264; height = 720; fps = 60f; bitrate = 12000 }
    private val sessions = mutableListOf<Pair<FakeCtrl, FakePs5>>()
    private var refuses: Int? = null
    private lateinit var connection: PsConnection

    private inner class Route : PsRoute {
        val ctrl = FakeCtrl(registered, refuses)
        val console = FakePs5(ctrl.crypt).also { sessions += ctrl to it }
        override val address: InetAddress = InetAddress.getLoopbackAddress()
        override val target get() = registered.target
        override val ctrlTries = 1
        override val lateSessionId = false
        override fun open() = Unit
        override fun ctrl(codec: PsCodec) = PsCtrl(ctrl, registered, codec)
        override fun ctrlFailed() = Unit
        override fun onCtrlMessage(type: Int, payload: ByteArray) = Unit
        override fun openData(): DatagramSocket = console.socket()
        override fun beforeStream() = Unit
        override fun failedStage(e: Exception): String? = null
        override fun close() = ctrl.close()
    }

    private val decoder = object : VideoDecoderRenderer() {
        override fun setup(format: Int, width: Int, height: Int, redrawRate: Int): Int { told += "decoder $format ${width}x$height $redrawRate"; return 0 }
        override fun start() { told += "decoder on" }
        override fun stop() { told += "decoder off" }
        override fun cleanup() { told += "decoder gone" }
        override fun submitDecodeUnit(data: ByteArray, length: Int, type: Int, frame: Int, frameType: Int, latency: Char, receivedUs: Long, completeUs: Long): Int {
            pictures += Triple(type, frame, data.copyOf(length))
            return if (needsKeyframe) { needsKeyframe = false; MoonBridge.DR_NEED_IDR } else MoonBridge.DR_OK
        }
        override fun getCapabilities() = 0
        override fun setHdrMode(enabled: Boolean, hdrMetadata: ByteArray?) {}
    }

    private val listener = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(NvConnectionListener::class.java)) { _, method, args ->
        told += (listOf(method.name) + args.orEmpty().map { if (it is ByteArray) it.toList() else it }).joinToString(" ")
        when (method.returnType) { Boolean::class.javaPrimitiveType -> false; else -> null }
    } as NvConnectionListener

    @Before fun pair() {
        PsConsoleStore.get(context).add("Living room", "192.0.2.5", registered)
        PsRoutes.internet = object : PsInternetPlay {
            override fun on(context: Context): StateFlow<Boolean> = MutableStateFlow(true)
            override fun signedIn(context: Context): StateFlow<Boolean> = MutableStateFlow(true)
            override fun available(context: Context, c: PsConsole) = true
            override fun route(context: Context, c: PsConsole, stage: (String) -> Unit): PsRoute = Route()
            override fun turnOn(context: Context) = true
            override fun turnOff(context: Context) = Unit
            override fun signOut(context: Context) = Unit
            override fun consoleRemoved(context: Context, consoleId: String, remaining: List<PsConsole>) = Unit
        }
        connection = PsConnection(context, "010203040506", prefs)
    }

    @After fun unpair() {
        connection.stop()
        PsRoutes.internet = null
        PsRoutes.metered = null
        PsConsoleStore.get(context).remove("010203040506")
        sessions.forEach { it.second.close() }
    }

    /** What the player's side hears until [last]. */
    private fun until(last: String): List<String> {
        val heard = mutableListOf<String>()
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (heard.lastOrNull()?.startsWith(last) != true) heard += told.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS) ?: throw AssertionError("no $last in $heard")
        return heard
    }

    private fun start(): Pair<FakeCtrl, FakePs5> {
        connection.start(mock(AudioRenderer::class.java), decoder, listener)
        val steps = until("connectionStarted")
        assertEquals("$steps", listOf("stageStarting PlayStation wake", "stageComplete PlayStation wake", "stageStarting Remote Play session", "stageComplete Remote Play session"), steps.filter { it.startsWith("stage") })
        assertTrue("$steps", steps.containsAll(listOf("decoder ${MoonBridge.VIDEO_FORMAT_H264} 1280x720 60", "decoder on")))
        (PsConnection::class.java.getDeclaredField("connectThread").apply { isAccessible = true }.get(connection) as Thread).join(10_000)
        return sessions.last()
    }

    private val keyframe = FakePs5.START + byteArrayOf(0x65, 0x88.toByte()) + ByteArray(40) { 7 }
    private fun change(n: Int) = FakePs5.START + byteArrayOf(0x41, 0xC0.toByte()) + ByteArray(40) { n.toByte() }
    private fun picture() = checkNotNull(pictures.poll(10, TimeUnit.SECONDS)) { "no picture" }

    private fun expect(frame: Int, data: ByteArray) {
        val got = picture()
        assertEquals(MoonBridge.BUFFER_TYPE_PICDATA to frame, got.first to got.second)
        assertArrayEquals(data, got.third)
    }

    private fun expectKeyframe(frame: Int, header: ByteArray) {
        val sets = picture() to picture()
        assertEquals(listOf(MoonBridge.BUFFER_TYPE_SPS, MoonBridge.BUFFER_TYPE_PPS), listOf(sets.first.first, sets.second.first))
        assertArrayEquals(header, sets.first.third + sets.second.third)
        expect(frame, keyframe)
    }

    @Test fun aSessionPlaysFromTheStartToTheEnd() {
        val (ctrl, console) = start()
        assertTrue(console.launch, console.launch.contains("\"width\":1280,\"height\":720},\"maxFps\":60"))
        console.picture(1, keyframe, pieces = 3)
        console.picture(2, change(2))
        expectKeyframe(1, console.header(1280))
        expect(2, change(2))
        // What the game does to the pad
        console.data(7, byteArrayOf(0, 255.toByte(), 1))
        assertEquals("rumble 0 -1 257", until("rumble").last())
        console.data(9, ByteArray(17).also { it[1] = 10; it[2] = 20; it[3] = 30 })
        assertEquals("setControllerLED 0 10 20 30", until("setControllerLED").last())
        console.data(11, ByteArray(25).also { it[1] = 2; it[2] = 3; it[5] = 9; it[15] = 8 })
        assertEquals("setAdaptiveTriggers 0 12 2 3 ${listOf(9) + List(9) { 0 }} ${listOf(8) + List(9) { 0 }}", until("setAdaptiveTriggers").last())
        console.message(PsProtoWriter().uint(1, PsMsg.CONNECTIONQUALITY.toLong()).message(17, PsProtoWriter().uint(1, 12_000_000L)))
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (connection.consoleStats().targetKbps != 12_000 && System.nanoTime() < end) Thread.sleep(5)
        assertEquals(12_000, connection.consoleStats().targetKbps)
        // Leaving tells the console, closes the channel and gives the decoder back
        connection.stop()
        console.heard(PsMsg.DISCONNECT)
        assertTrue(ctrl.closed)
        assertEquals(listOf("decoder off", "decoder gone"), until("decoder gone").filter { it.startsWith("decoder") })
    }

    @Test fun thePadsButtonsSticksAndVoiceReachTheConsole() {
        val (_, console) = start()
        fun pad(buttons: Int, lx: Int = 0) = connection.sendControllerInput(0, 1, buttons, 0, 0, lx.toShort(), 0, 0, 0)
        connection.sendControllerArrivalEvent(0, 1, MoonBridge.LI_CTYPE_PS, 0, 0)
        pad(ControllerPacket.A_FLAG)
        pad(0, lx = 20000)
        val events = mutableListOf<List<Byte>>()
        while (events.size < 2) console.buttons.poll(10, TimeUnit.SECONDS)!!.toList().let { if (it !in events) events += it }
        val cross = listOf(PsButton.CROSS.event(true), PsButton.CROSS.event(false)).map { it.toList() }
        assertEquals("pressed, then let go with the press behind it", listOf(cross[0], cross[1] + cross[0]), events.take(2))
        // 25 bytes, then the left stick: X first, big end first; the newest state says where it stays
        var x = 0
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (x != 20000 && System.nanoTime() < end) console.sticks.poll(1, TimeUnit.SECONDS)?.let { x = java.nio.ByteBuffer.wrap(it).getShort(17).toInt() }
        assertEquals(20000, x)
        // The microphone: the newest frame first, then the two before it, so one lost packet loses no word
        val stream = PsConnection::class.java.getDeclaredField("stream").apply { isAccessible = true }.get(connection) as PsStream
        for (n in 1..3) stream.sendMicrophone(ByteArray(40) { n.toByte() })
        val voice = List(3) { console.microphone.poll(10, TimeUnit.SECONDS)!!.let { d -> listOf(d[0], d[40], d[80]).map(Byte::toInt) } }
        assertEquals(listOf(listOf(1, 1, 1), listOf(2, 1, 1), listOf(3, 1, 2)), voice)
    }

    @Test fun aLostPictureIsReportedAndOnlyAKeyframeGoesOn() {
        val (_, console) = start()
        console.picture(1, keyframe)
        expectKeyframe(1, console.header(1280))
        // Two pieces of three: nobody can put the second picture together, and the third one builds on it
        console.picture(2, change(2), pieces = 3, missing = setOf(1))
        console.picture(3, change(3))
        val lost = console.heard(PsMsg.CORRUPTFRAME).message(6)!!
        assertEquals(2L to 2L, lost.uint(1) to lost.uint(2))
        console.heard(PsMsg.IDRREQUEST)
        console.picture(4, change(4))
        console.picture(5, keyframe)
        expectKeyframe(5, console.header(1280))
        assertEquals(1L, connection.consoleStats().lostFrames)
        assertEquals(1, connection.consoleStats().keyframeWaits)
    }

    @Test fun aDecoderThatLostItsWayGetsAKeyframe() {
        val (_, console) = start()
        console.picture(1, keyframe)
        expectKeyframe(1, console.header(1280))
        needsKeyframe = true
        console.picture(2, change(2))
        expect(2, change(2))
        console.heard(PsMsg.IDRREQUEST)
        console.picture(3, change(3))
        // The console goes smaller for a slow link: the new size's parameter sets come before its first picture
        console.picture(4, keyframe, profile = 1)
        expectKeyframe(4, console.header(960))
    }

    @Test fun theVoiceCoilsWaveIsRumbleForAPadWithMotors() {
        val (_, console) = start()
        val strong = ByteArray(120) { if (it % 4 == 1) 0x10 else 0 } // left 4096, right silent
        console.haptics(1, strong)
        assertEquals("rumble 0 ${(128 * 257).toShort()} 0", until("rumble").last())
        // The effect ends without a silent unit
        assertEquals("rumble 0 0 0", until("rumble").last())
    }

    @Test fun theConsoleEndsTheSessionItself() {
        val (_, console) = start()
        console.message(PsProtoWriter().uint(1, PsMsg.DISCONNECT.toLong()).message(10, PsProtoWriter().string(1, "Server shutting down")))
        assertEquals("connectionTerminated ${MoonBridge.ML_ERROR_GRACEFUL_TERMINATION}", until("connectionTerminated").last())
    }

    @Test fun onMobileDataAnHdrStreamKeepsToItsBitrate() {
        PsRoutes.metered = { true }
        prefs.videoFormat = PreferenceConfiguration.FormatOption.AUTO
        prefs.enableHdr = true
        prefs.height = 2160
        prefs.fps = 30f
        prefs.bitrate = 50000
        connection.start(mock(AudioRenderer::class.java), decoder, listener)
        val steps = until("connectionStarted")
        val console = sessions.last().second
        val limit = PsPrefs.meteredBitrateKbps(connection.settings)
        assertTrue("$steps", steps.any { it.startsWith("displayMessage") && "${limit / 1000}" in it })
        // A PS5 gives 1080p at most; what the decoder is set up for is what the console describes
        assertTrue(console.launch, console.launch.contains("\"width\":1920,\"height\":1080},\"maxFps\":30"))
        assertTrue(console.launch, console.launch.substringAfter("bwKbpsSent\":").substringBefore(',').toInt() <= limit)
        assertTrue("$steps", steps.containsAll(listOf("decoder ${MoonBridge.VIDEO_FORMAT_H265_MAIN10} 1280x720 30", "setHdrMode true null")))
    }

    @Test fun aRefusedSessionSaysWhy() {
        refuses = 0x80108b10.toInt().and(0x7fffffff)
        connection.start(mock(AudioRenderer::class.java), decoder, listener)
        val steps = until("stageFailed")
        assertEquals("stageFailed PlayStation wake 0 $refuses", steps.last())
        assertEquals("a refusal is not asked again", 1, sessions.size)
    }

    @Test fun aLinkThatGoesQuietIsOpenedAgainBehindTheLastPicture() {
        val (first, console) = start()
        console.picture(1, keyframe)
        expectKeyframe(1, console.header(1280))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(4))
        assertEquals("connectionStatusUpdate ${MoonBridge.CONN_STATUS_POOR}", until("connectionStatusUpdate").last())
        ShadowSystemClock.advanceBy(Duration.ofSeconds(8))
        assertEquals("connectionStatusUpdate ${MoonBridge.CONN_STATUS_OKAY}", until("connectionStatusUpdate").last())
        assertEquals(2, sessions.size)
        assertTrue(first.closed)
        val (second, again) = sessions.last()
        again.picture(9, change(9))
        again.picture(10, keyframe)
        assertEquals("the decoder goes on with the next keyframe", MoonBridge.BUFFER_TYPE_SPS, picture().first)
        assertFalse(second.closed)
        assertTrue("the same decoder, the same stream: $told", told.none { it.startsWith("decoder") || it.startsWith("connectionStarted") || it.startsWith("connectionTerminated") })
    }

    @Test fun restModeIsToldBeforeTheSessionEnds() {
        val (ctrl, _) = start()
        ctrl.told.clear()
        connection.rest { assertTrue(it) }
        connection.stop()
        assertEquals(PsCtrl.GOTO_BED, ctrl.told.poll(5, TimeUnit.SECONDS))
        assertTrue(ctrl.closed)
    }
}
