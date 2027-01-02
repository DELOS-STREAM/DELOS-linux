package com.limelight.xbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.console.ConsoleAudioDecoder
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** From the first packet to the renderer: the length of a frame comes from the packet, and the end gives the output back whatever it was doing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.limelight.shadows.ShadowMoonBridge::class])
class XboxSoundTest {
    private val prefs = XboxPrefs.prefs(ApplicationProvider.getApplicationContext<Context>())
    private val lines = Collections.synchronizedList(ArrayList<String>())
    private val played = CountDownLatch(1)
    private val gone = CountDownLatch(1)

    private inner class Renderer(private val result: Int = 0) : AudioRenderer {
        val calls: MutableList<String> = Collections.synchronizedList(ArrayList())
        override fun setup(configuration: MoonBridge.AudioConfiguration?, rate: Int, samples: Int): Int { calls += "setup $rate $samples"; return result }
        override fun start() { calls += "start" }
        override fun stop() { calls += "stop" }
        override fun playDecodedAudio(audio: ShortArray) { played.countDown() }
        override fun cleanup() { calls += "cleanup"; gone.countDown() }
    }

    private fun sound(renderer: Renderer, opened: () -> Unit = {}) = XboxSound(renderer, prefs, XboxLog { lines += it }) {
        opened()
        object : ConsoleAudioDecoder {
            override fun decode(packet: ByteArray?, pcm: ShortArray, frameSize: Int) = frameSize
            override fun close() {}
        }
    }

    // CELT, 20 ms
    private val packet = byteArrayOf((31 shl 3).toByte(), 0)

    @Test fun theSoundPlaysInTheFramesThePacketsHave() {
        val renderer = Renderer()
        val sound = sound(renderer)
        val until = System.nanoTime() + 20_000_000_000
        var n = 0
        while (played.count > 0 && System.nanoTime() < until) { sound.offer(packet, n++); Thread.sleep(5) }
        assertEquals("sound was played", 0, played.count)
        sound.close()
        sound.offer(packet, n)
        assertEquals(listOf("setup 48000 960", "start", "stop", "cleanup"), renderer.calls.toList())
        assertTrue("sound: frames of 20 ms" in lines)
    }

    @Test fun anEndDuringTheSetUpGivesTheOutputBack() {
        val renderer = Renderer()
        lateinit var sound: XboxSound
        sound = sound(renderer) { sound.close() }
        sound.offer(packet, 1)
        assertTrue(gone.await(20, TimeUnit.SECONDS))
        assertEquals(listOf("setup 48000 960", "start", "stop", "cleanup"), renderer.calls.toList())
    }

    @Test fun anOutputThatWasNotThereIsTriedAgainAfterAWhile() {
        var time = 0L
        val busy = Renderer(result = -1)
        val open = java.util.concurrent.atomic.AtomicInteger()
        val sound = XboxSound(busy, prefs, XboxLog { lines += it }, now = { time }) {
            open.incrementAndGet()
            object : ConsoleAudioDecoder {
                override fun decode(packet: ByteArray?, pcm: ShortArray, frameSize: Int) = frameSize
                override fun close() { open.decrementAndGet() }
            }
        }
        fun offered(tries: Int) {
            repeat(5) { sound.offer(packet, it) }
            val until = System.nanoTime() + 20_000_000_000
            while (lines.size < tries && System.nanoTime() < until) Thread.sleep(5)
            Thread.sleep(20)
        }
        offered(1)
        offered(1)
        assertEquals("not at every packet", 1, lines.size)
        for (tries in 2..10) { time += 3_000; offered(tries) }
        assertEquals(10, lines.size)
        time += 3_000
        offered(10)
        assertEquals("then not so often", 10, lines.size)
        time += 30_000
        offered(11)
        assertEquals("but as long as the stream plays", 11, lines.size)
        assertEquals("no decoder stays open", 0, open.get())
    }

    @Test fun anUnreadableFirstPacketDoesNotKeepTheSoundOff() {
        val sound = sound(Renderer())
        repeat(3) { sound.offer(ByteArray(0), it) }
        assertEquals("named once", listOf("sound: unreadable packet"), lines.toList())
        val until = System.nanoTime() + 20_000_000_000
        var n = 3
        while (played.count > 0 && System.nanoTime() < until) { sound.offer(packet, n++); Thread.sleep(5) }
        sound.close()
        assertEquals("sound was played", 0, played.count)
    }

    @Test fun aDeviceWithoutAnOutputOrAnUnreadablePacketOnlyLeavesTheSoundOut() {
        val sound = sound(Renderer(result = -1))
        sound.offer(packet, 1)
        val until = System.nanoTime() + 20_000_000_000
        while (lines.isEmpty() && System.nanoTime() < until) Thread.sleep(5)
        assertEquals("sound: no output (IllegalStateException)", lines.single())
        sound.close()
        lines.clear()
        sound(Renderer()).offer(ByteArray(0), 1)
        assertEquals("sound: unreadable packet", lines.single())
    }
}
