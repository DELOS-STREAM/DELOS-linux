package com.limelight.console

import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.jni.MoonBridge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** The consoles' jitter buffer with a decoder that repeats the packet's bytes and an output that plays a frame only when it is let. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.limelight.shadows.ShadowMoonBridge::class])
class ConsoleAudioTest {
    private val played = LinkedBlockingQueue<ShortArray>()
    private val room = Semaphore(0)
    private var setupResult = 0
    private var started = false
    private var decoderClosed = false

    private val renderer = object : AudioRenderer {
        override fun setup(configuration: MoonBridge.AudioConfiguration?, rate: Int, samples: Int) = setupResult
        override fun start() { started = true }
        override fun stop() {}
        override fun playDecodedAudio(audio: ShortArray) { played += audio; room.tryAcquire(5, TimeUnit.SECONDS) }
        override fun cleanup() {}
    }

    /** The left channel is the packet's byte, the right its negative; a concealed frame is 99. */
    private fun decoder(channels: Int) = object : ConsoleAudioDecoder {
        override fun decode(packet: ByteArray?, pcm: ShortArray, frameSize: Int): Int {
            val value = packet?.get(0)?.toInt() ?: CONCEALED
            for (i in 0 until frameSize * channels) pcm[i] = (if (i % channels == 0) value else -value).toShort()
            return frameSize
        }

        override fun close() { decoderClosed = true }
    }

    private var audio: ConsoleAudio? = null

    private fun audio(buffer: Pair<Int, Int>, channels: Int = 2, swap: Boolean = false) =
        ConsoleAudio(renderer, channels, 48_000, 960, buffer, swap, {}, decoder(channels)).also { audio = it; it.start() }

    private fun ConsoleAudio.offer(vararg units: Int) = units.forEach { offer(byteArrayOf(it.toByte()), it) }

    private fun next(): Pair<Int, Int>? = played.poll(5, TimeUnit.SECONDS)?.let { it[0].toInt() to it[1].toInt() }

    /** Lets the frame that plays end, and gives the next one. */
    private fun after(): Int? { room.release(); return next()?.first }

    @After fun close() { room.release(100); audio?.close() }

    @Test fun playbackWaitsForTheStartDepthAndGoesInOrder() {
        val audio = audio(2 to 6)
        assertTrue(started)
        audio.offer(5)
        assertNull("one frame is not enough", played.poll(200, TimeUnit.MILLISECONDS))
        audio.offer(4)
        assertEquals(4 to -4, next())
        assertEquals(5, after())
        audio.offer(3)
        audio.offer(6)
        assertEquals("a unit behind the one that plays is too late", 6, after())
    }

    @Test fun channelsAreSwappedAndMonoPlaysOnBoth() {
        audio(1 to 4, swap = true).offer(7)
        assertEquals(-7 to 7, next())
        close()
        audio(1 to 4, channels = 1).offer(8)
        assertEquals(8 to 8, next())
    }

    @Test fun oneMissingFrameIsConcealedAndALongerGapSkipped() {
        val audio = audio(1 to 6)
        audio.offer(1)
        assertEquals(1, next()?.first)
        audio.offer(3, 7)
        assertEquals("one frame is made up", CONCEALED, after())
        assertEquals(3, after())
        assertEquals("three missing ones are not", 7, after())
    }

    @Test fun aFullBufferDropsItsOldestAndACopyFillsAHole() {
        val audio = audio(1 to 3)
        audio.offer(1)
        assertEquals(1, next()?.first)
        audio.offer(2, 3, 4, 5)
        assertEquals(3, after())
        audio.offer(7)
        audio.offerRepeat(byteArrayOf(6), 6)
        assertEquals("no room for a copy", 4, after())
        audio.offerRepeat(byteArrayOf(6), 6)
        audio.offerRepeat(byteArrayOf(1), 1)
        assertEquals(listOf(5, 6, 7), List(3) { after() })
    }

    @Test fun aBurstBeforePlaybackDropsItsOldestToo() {
        // Not started yet: a playing thread that has not woken when a stall's units come all at once
        val audio = ConsoleAudio(renderer, 2, 48_000, 960, 2 to 4, false, {}, decoder(2)).also { audio = it }
        audio.offer(60, 61, 62, 63, 64, 65, 66, 67)
        audio.start()
        assertEquals(64, next()?.first)
        assertEquals(listOf(65, 66, 67), List(3) { after() })
    }

    /** The network holds everything back for 100 ms again and again: what then comes at once is all played, though it is more than the buffer. */
    @Test fun repeatedPausesGetRoomForWhatTheyHoldBack() {
        val audio = audio(1 to 3)
        audio.offer(1)
        assertEquals(1, next()?.first)
        for (unit in 2..4) {
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(100))
            audio.offer(unit)
        }
        audio.offer(5, 6, 7, 8)
        assertEquals((2..8).toList(), List(7) { after() })
    }

    @Test fun afterARealGapTheBufferFillsAnew() {
        val audio = audio(2 to 6)
        audio.offer(1, 2)
        assertEquals(1, next()?.first)
        assertEquals(2, after())
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(500))
        assertTrue(SystemClock.uptimeMillis() >= 500)
        room.release()
        assertNull(played.poll(200, TimeUnit.MILLISECONDS))
        audio.offer(40)
        assertNull("its start depth again", played.poll(200, TimeUnit.MILLISECONDS))
        audio.offer(41)
        assertEquals(40, next()?.first)
    }

    /** A console that numbers its sound anew, behind what was played: the rejected units must not keep the buffer from starting over. */
    @Test fun soundNumberedAnewPlaysAfterAShortGap() {
        val audio = audio(2 to 6)
        audio.offer(byteArrayOf(1), 10_000)
        audio.offer(byteArrayOf(2), 10_001)
        assertEquals(1, next()?.first)
        assertEquals(2, after())
        audio.offer(10, 11)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(300))
        audio.offer(12)
        room.release()
        assertNull("still the old numbers' turn, then an empty buffer", played.poll(300, TimeUnit.MILLISECONDS))
        audio.offer(13, 14)
        assertEquals(13, next()?.first)
        assertEquals(14, after())
    }

    @Test fun anOutputThatCannotStartIsAnErrorAndClosingEndsTheThread() {
        setupResult = -1
        assertThrows(IllegalStateException::class.java) { audio(1 to 2) }
        setupResult = 0
        assertFalse(decoderClosed)
        audio(1 to 2).close()
        assertTrue(decoderClosed)
    }

    @Test fun gyroAimingKeepsNoiseOutAndStoresWhatTheMenuChanges() {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("gyro", Context.MODE_PRIVATE)
        val aim = GyroAim(prefs)
        assertFalse(aim.on)
        assertFalse("there is no such mode", aim.change("sometimes"))
        assertTrue(aim.change("always"))
        aim.pad(100, -200, 0)
        aim.turn(.5f, .5f, .5f)
        assertEquals(100 to -200, aim.x.toInt() to aim.y.toInt())
        aim.turn(0f, 0f, 90f)
        assertEquals("the end of the stick is the end", 32767, aim.x.toInt())
        aim.turn(0f, 0f, 10f)
        val normal = aim.x
        aim.setSensitivity(true, 200)
        aim.turn(0f, 0f, 10f)
        assertTrue(aim.x > normal)
        aim.setSensitivity(false, 5_000)
        assertEquals(listOf(200, 300), GyroAim(prefs).let { listOf(it.sensitivity(true), it.sensitivity(false)) })
        assertEquals("always", GyroAim(prefs).mode)
    }

    private companion object { const val CONCEALED = 99 }
}
