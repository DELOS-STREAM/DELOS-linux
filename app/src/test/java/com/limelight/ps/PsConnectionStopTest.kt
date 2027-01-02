package com.limelight.ps

import androidx.test.core.app.ApplicationProvider
import com.limelight.nvstream.NvConnectionListener
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.av.video.VideoDecoderRenderer
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A PlayStation stream that is left while it is being set up, and what the interface may ask of a running one. No console is needed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.limelight.shadows.ShadowMoonBridge::class])
class PsConnectionStopTest {
    private val connection = PsConnection(ApplicationProvider.getApplicationContext(), "no-console", PreferenceConfiguration())
    private val calls = CopyOnWriteArrayList<String>()
    private val settingUp = CountDownLatch(1)
    private val goOn = CountDownLatch(1)
    private val pictures = LinkedBlockingQueue<Int>()
    private val written = LinkedBlockingQueue<Pair<Thread, ByteArray>>()
    private val nonce = ByteArray(16) { (it * 3).toByte() }
    private val console = PsRegisteredConsole(PsTarget.PS5_1, "0a0b0c0d".toByteArray(), ByteArray(16) { it.toByte() }, ByteArray(6), "PS5", 2)
    private val ctrl = PsCtrl(object : PsCtrlTransport {
        override val hostHeader = "console"
        override fun sessionInit(request: ByteArray) = PsHttpResponse(200, mapOf("rp-nonce" to Base64.getEncoder().encodeToString(nonce)), ByteArray(0))
        override fun openCtrl(request: ByteArray) = PsHttpResponse(200, emptyMap(), ByteArray(0))
        override fun write(message: ByteArray) { written += Thread.currentThread() to message }
        override fun read(): ByteArray? = null
        override fun close() {}
    }, console, PsCodec.HEVC)

    private val decoder = object : VideoDecoderRenderer() {
        override fun setup(format: Int, width: Int, height: Int, redrawRate: Int): Int {
            settingUp.countDown()
            goOn.await(WAIT_S, TimeUnit.SECONDS)
            calls += "setup"
            return 0
        }
        override fun start() { calls += "start" }
        override fun stop() { calls += "stop" }
        override fun cleanup() { calls += "cleanup" }
        override fun submitDecodeUnit(data: ByteArray?, length: Int, type: Int, frame: Int, frameType: Int, latency: Char, receivedUs: Long, completeUs: Long): Int {
            pictures += frame
            return MoonBridge.DR_OK
        }
        override fun getCapabilities() = 0
        override fun setHdrMode(enabled: Boolean, hdrMetadata: ByteArray?) {}
    }

    private val rumbles = CopyOnWriteArrayList<List<Any?>>()

    private val listener = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(NvConnectionListener::class.java)) { _, method, arguments ->
        calls += method.name
        if (method.name == "rumble") rumbles += arguments.toList()
        when (method.returnType) { Boolean::class.javaPrimitiveType -> false; else -> null }
    } as NvConnectionListener

    private fun field(name: String) = PsConnection::class.java.getDeclaredField(name).apply { isAccessible = true }

    /** Starts, and lets the search for a console end that is not there: the tests bring the stream themselves. */
    private fun start() {
        connection.start(mock(AudioRenderer::class.java), decoder, listener)
        (field("connectThread").get(connection) as Thread).join(WAIT_S * 1000)
    }

    private fun listenerFor(request: PsStreamRequest) =
        PsConnection::class.java.getDeclaredMethod("streamListener", PsStreamRequest::class.java, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(connection, request, false) as PsStreamListener

    /** Takes the session of [console] back, as a start of the same console does. */
    private fun resume(): Boolean {
        val taken = com.limelight.shell.ps.PsConsole("no-console", "PS5", "127.0.0.1", console)
        return try {
            PsConnection::class.java.getDeclaredMethod("resumeParked", com.limelight.shell.ps.PsConsole::class.java)
                .apply { isAccessible = true }.invoke(connection, taken) as Boolean
        } catch (e: InvocationTargetException) { throw e.targetException }
    }

    /** A session left in the background, on this computer alone. */
    private fun park(muted: Boolean = false): PsStream {
        val network = PsRoutes.localAddress()
        assumeTrue("a session is only taken back on a network", network != null)
        val loopback = InetAddress.getLoopbackAddress()
        val stream = PsStream(loopback, PsTarget.PS5_1, "session", RpCrypt.session(PsTarget.PS5_1, nonce, console.morning), PsStreamRequest(),
            object : PsStreamListener {}, connected = DatagramSocket(0, loopback).apply { connect(loopback, 9) })
        // The return waits for a packet not older than a second, by a limit on the clock that stands still here: on a busy machine the
        // stream was older than that by then, and the test never ended
        PsStream::class.java.getDeclaredField("lastReceiveNs").apply { isAccessible = true }.setLong(stream, System.nanoTime() + TimeUnit.MINUTES.toNanos(5))
        val info = PsStreamInfo(1280, 720, byteArrayOf(0, 0, 0, 1, 0x40, 1), null)
        PsSessionPark.park("no-console", stream, ctrl, PsStreamRequest(), info, false, network, muted)
        return stream
    }

    @After fun nothingStaysParked() = PsSessionPark.closeAny()

    /** Home again while the decoder is set up for the return: the session waits for the next return, as after any other Home. */
    @Test(timeout = 60_000) fun aReturnLeftAgainKeepsTheSession() {
        val stream = park()
        start()
        val returns = thread { resume() }
        assertTrue(settingUp.await(WAIT_S, TimeUnit.SECONDS))
        connection.parkOnStop = true
        val leaves: Thread
        // Holds the leaving back between its look at the media and its look at the session
        synchronized(field("hapticsLock").get(connection)!!) {
            leaves = thread { connection.stop() }
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_S)
            while (field("running").getBoolean(connection) && System.nanoTime() < until) Thread.sleep(1)
            goOn.countDown()
            returns.join(WAIT_S * 1000)
        }
        leaves.join(WAIT_S * 1000)
        assertTrue("the kept session was closed", stream.alive)
        assertEquals("no-console", PsSessionPark.waiting(Long.MAX_VALUE))
    }

    /** The parked session's console may still have the mute of before; the microphone of the return is on. */
    @Test(timeout = 60_000) fun aReturnTellsTheConsoleTheMicrophonesState() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(context).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        connection.settings.edit().putBoolean(PsPrefs.MICROPHONE, true).commit()
        ctrl.open()
        val counter = counter()
        park()
        goOn.countDown()
        start()
        assertTrue(resume())
        assertEquals(listOf(PsCtrl.MIC_CONNECT, PsCtrl.MIC_TOGGLE), List(2) { type(written.poll(1, TimeUnit.SECONDS)?.second) })
        assertEquals("unmuted", 0, micState(lastToggle, counter + 1))
        connection.stop()
    }

    /** Muted, Home and back: nobody hears the player before he turns the microphone on himself; leaving again keeps it so. */
    @Test(timeout = 60_000) fun aMutedMicrophoneStaysMutedAfterAReturn() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(context).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        connection.settings.edit().putBoolean(PsPrefs.MICROPHONE, true).commit()
        ctrl.open()
        val counter = counter()
        park(muted = true)
        goOn.countDown()
        start()
        assertTrue(resume())
        assertEquals(listOf(PsCtrl.MIC_CONNECT, PsCtrl.MIC_TOGGLE), List(2) { type(written.poll(1, TimeUnit.SECONDS)?.second) })
        assertEquals("muted", 1, micState(lastToggle, counter + 1))
        assertTrue(connection.microphoneMuted)
        connection.parkOnStop = true
        connection.stop()
        assertTrue("left again", PsSessionPark.muted("no-console"))
        assertFalse("another console's stream", PsSessionPark.muted("other"))
    }

    /** The microphone turned on again before Home is on after the return. */
    @Test(timeout = 60_000) fun leavingKeepsWhatThePlayerChoseLast() {
        park(muted = true)
        goOn.countDown()
        start()
        assertTrue(resume())
        field("microphone").set(connection, PsStreamMicrophone(inFront = false) { PsMicrophone(open = { _, _ -> null }) {} })
        connection.parkOnStop = true
        connection.stop()
        assertFalse(PsSessionPark.muted("no-console"))
    }

    private var lastToggle = ByteArray(0)
    private fun type(message: ByteArray?): Int? = message?.let { lastToggle = it; ByteBuffer.wrap(it, 4, 2).short.toInt() }
    private fun counter() = PsCtrl::class.java.getDeclaredField("localCounter").apply { isAccessible = true }.getLong(ctrl)
    private fun micState(message: ByteArray, counter: Long) =
        RpCrypt.session(PsTarget.PS5_1, nonce, console.morning).decrypt(counter, message.copyOfRange(8, message.size))[2].toInt()

    /** The new session's keyframe may be through before the reconnect ends: it is not waited for once more. */
    @Test(timeout = 60_000) fun aReconnectKeepsTheKeyframeThatCameAlready() {
        goOn.countDown()
        start()
        val stream = listenerFor(PsStreamRequest(codec = PsCodec.H264))
        stream.onStreamInfo(1280, 720, ByteArray(0), null)
        stream.onVideoFrame(byteArrayOf(0, 0, 0, 1, 0x65, 0x88.toByte(), 1), 1, 0)
        assertEquals(1, pictures.poll(WAIT_S, TimeUnit.SECONDS))
        PsConnection::class.java.getDeclaredMethod("reconnected").apply { isAccessible = true }.invoke(connection)
        stream.onVideoFrame(byteArrayOf(0, 0, 0, 1, 0x41, 0xC0.toByte(), 1), 2, 0)
        assertEquals("the picture after the keyframe", 2, pictures.poll(1, TimeUnit.SECONDS))
        connection.stop()
    }

    /** The new session's frames count from the start again: no gap of tens of thousands, and no picture before its own keyframe. */
    @Test(timeout = 60_000) fun aNewSessionsFramesFollowTheOldOnesAndWaitForItsKeyframe() {
        goOn.countDown()
        start()
        val keyframe = byteArrayOf(0, 0, 0, 1, 0x65, 0x88.toByte(), 1)
        val predicted = byteArrayOf(0, 0, 0, 1, 0x41, 0xC0.toByte(), 1)
        val old = listenerFor(PsStreamRequest(codec = PsCodec.H264))
        old.onStreamInfo(1280, 720, ByteArray(0), null)
        old.onVideoFrame(keyframe, 5000, 0)
        assertEquals(1, pictures.poll(WAIT_S, TimeUnit.SECONDS))
        val new = listenerFor(PsStreamRequest(codec = PsCodec.H264))
        new.onStreamInfo(1280, 720, ByteArray(0), null)
        new.onVideoFrame(predicted, 1, 0)
        assertEquals("nothing to predict from", null, pictures.poll(300, TimeUnit.MILLISECONDS))
        new.onVideoFrame(keyframe, 2, 0)
        assertEquals("the frame after the one that was dropped", 3, pictures.poll(WAIT_S, TimeUnit.SECONDS))
        connection.stop()
    }

    /** A PS4's motor command holds until the next one, which went to the session that was lost. */
    @Test(timeout = 60_000) fun aReconnectEndsTheRumbleOfTheLostSession() {
        val store = com.limelight.shell.ps.PsConsoleStore.get(ApplicationProvider.getApplicationContext())
        store.add("PS5", "127.0.0.1", console)
        val id = store.consoles.value.single { it.console.mac.contentEquals(console.mac) }.id
        try {
            val known = PsConnection(ApplicationProvider.getApplicationContext(), id, PreferenceConfiguration())
            PsConnection::class.java.getDeclaredField("listener").apply { isAccessible = true }.set(known, listener)
            val stream = PsConnection::class.java.getDeclaredMethod("streamListener", PsStreamRequest::class.java, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(known, PsStreamRequest(), false) as PsStreamListener
            stream.onRumble(200, 200)
            // Not started: the lost session is given up, and no console is searched for
            PsConnection::class.java.getDeclaredMethod("reconnect").apply { isAccessible = true }.invoke(known)
            assertEquals(listOf<Any?>(0.toShort(), 0.toShort(), 0.toShort()), rumbles.last())
            assertEquals(2, rumbles.size)
        } finally { store.remove(id) }
    }

    @Test(timeout = 60_000) fun aStreamLeftWhileItsDecoderIsSetUpLeavesNoDecoderBehind() {
        start()
        val streamListener = listenerFor(PsStreamRequest())
        val arrives = thread { streamListener.onStreamInfo(1280, 720, byteArrayOf(0, 0, 0, 1, 0x40, 1), null) }
        assertTrue(settingUp.await(WAIT_S, TimeUnit.SECONDS))
        val leaves = thread { connection.stop() }
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_S)
        while (field("running").getBoolean(connection) && System.nanoTime() < until) Thread.sleep(1)
        goOn.countDown()
        arrives.join(WAIT_S * 1000)
        leaves.join(WAIT_S * 1000)
        assertEquals("$calls", 1, calls.count { it == "cleanup" })
        assertEquals("nothing is started after the decoder was given back: $calls", "cleanup", calls.last { it in setOf("setup", "start", "stop", "cleanup") })
        assertFalse("nobody is told of a stream that was left: $calls", "connectionStarted" in calls)
        assertTrue("a feeder runs on", Thread.getAllStackTraces().keys.none { it.name == "ps-video-feeder" && it.isAlive })
    }

    /** Android ends a TCP write on the interface's thread with an exception, and the console never heard of the change. */
    @Test(timeout = 60_000) fun mutingTellsTheConsoleOffTheCallersThreadAndInOrder() {
        ctrl.open()
        val counter = counter()
        field("ctrl").set(connection, ctrl)
        field("microphone").set(connection, PsStreamMicrophone(inFront = false) { PsMicrophone(open = { _, _ -> null }) {} })

        repeat(CHANGES) { connection.setMicrophoneMuted(it % 2 == 0) }

        val states = List(CHANGES) { n ->
            val (thread, message) = written.poll(WAIT_S, TimeUnit.SECONDS) ?: error("change $n was not told")
            assertNotSame(Thread.currentThread(), thread)
            assertEquals(PsCtrl.MIC_TOGGLE, ByteBuffer.wrap(message, 4, 2).short.toInt())
            micState(message, counter + n)
        }
        assertEquals("the last change stands, and 0 is unmuted: $states", 0, states.last())
        assertFalse(connection.microphoneMuted)
    }

    private companion object {
        const val WAIT_S = 10L
        const val CHANGES = 20
    }
}
