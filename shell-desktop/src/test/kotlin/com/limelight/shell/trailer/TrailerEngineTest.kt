package com.limelight.shell.trailer

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class TrailerEngineTest {
    /**
     * A trailer of [seconds] with a picture every 40 ms (a key frame every 200 ms) and 1024 sample frames of 48 kHz stereo
     * sound per packet, decoded at once: every handle read is either sent or freed.
     */
    private class FakeSource(seconds: Double) : TrailerSource {
        private class Packet(val handle: Long, val video: Boolean, val ptsUs: Long)

        private val packets: List<Packet>
        private var next = 0
        private val videoOut = ArrayDeque<Long>()
        private val audioOut = ArrayDeque<Long>()
        private var videoDrained = false
        private var audioDrained = false
        private val byHandle = HashMap<Long, Packet>()
        val freed = HashSet<Long>()
        private val given = HashSet<Long>()
        val sent = HashSet<Long>()
        @Volatile var closed = false

        init {
            val end = (seconds * 1_000_000).toLong()
            val list = mutableListOf<Packet>()
            var handle = 1L
            var v = 0L
            var a = 0L
            while (v < end || a < end) {
                if (v <= a && v < end) {
                    list += Packet(handle++, true, v)
                    v += 40_000L
                } else {
                    list += Packet(handle++, false, a)
                    a += 1024L * 1_000_000L / 48_000L
                }
            }
            packets = list
            packets.forEach { byHandle[it.handle] = it }
        }

        override val info = TrailerInfo(64, 36, 1f, (seconds * 1_000_000).toLong(), 48_000, 2)

        @Synchronized
        override fun read(packet: TrailerPacket): Boolean {
            if (next >= packets.size) return false
            val p = packets[next++]
            packet.handle = p.handle
            given += p.handle
            packet.video = p.video
            packet.ptsUs = p.ptsUs
            return true
        }

        @Synchronized
        override fun seek(us: Long) {
            val key = us / 200_000L * 200_000L
            next = packets.indexOfFirst { it.ptsUs >= key }.let { if (it < 0) packets.size else it }
        }

        override fun abort() = Unit

        @Synchronized
        override fun sendVideo(handle: Long) {
            if (handle == 0L) videoDrained = true else { sent += handle; videoOut.addLast(byHandle.getValue(handle).ptsUs) }
        }

        @Synchronized
        override fun receiveVideo(): Long = videoOut.removeFirstOrNull() ?: if (videoDrained) TrailerSource.END else TrailerSource.NEED_INPUT

        override fun copyVideo(address: Long, rowBytes: Int) = Unit

        @Synchronized
        override fun flushVideo() {
            videoOut.clear()
            videoDrained = false
        }

        @Synchronized
        override fun sendAudio(handle: Long) {
            if (handle == 0L) audioDrained = true else { sent += handle; audioOut.addLast(byHandle.getValue(handle).ptsUs) }
        }

        @Synchronized
        override fun receiveAudio(): Long = audioOut.removeFirstOrNull() ?: if (audioDrained) TrailerSource.END else TrailerSource.NEED_INPUT

        override fun copyAudio(target: ByteArray): Int {
            target.fill(0x40, 0, 4096)
            return 4096
        }

        @Synchronized
        override fun flushAudio() {
            audioOut.clear()
            audioDrained = false
        }

        @Synchronized
        override fun free(handle: Long) {
            freed += handle
        }

        override fun close() {
            closed = true
        }

        @Synchronized
        fun unaccounted(): Int = given.count { it !in sent && it !in freed }
    }

    /** A sink whose speakers play everything at once. */
    private class InstantSink : TrailerAudioSink {
        @Volatile var bytes = 0L
        @Volatile var closed = false
        override fun write(data: ByteArray, offset: Int, length: Int): Int = length.also { bytes += it }
        override fun queuedFrames() = 0L
        override fun play() = Unit
        override fun pause() = Unit
        override fun flush() = Unit
        override fun close() {
            closed = true
        }
    }

    private class Events : TrailerEngine.Listener {
        val opened = CountDownLatch(1)
        val failed = CountDownLatch(1)
        override fun onInfo(info: TrailerInfo) = opened.countDown()
        override fun onError(cause: Throwable) = failed.countDown()
    }

    private val shown = mutableListOf<Long>()
    private var engine: TrailerEngine? = null

    @AfterTest
    fun releaseEngine() {
        engine?.release()
    }

    private fun engine(source: () -> TrailerSource, sink: TrailerAudioSink?, events: Events = Events()) =
        TrailerEngine({ listOf("https://example.invalid/movie.mp4") }, { source() }, events, { _, _ -> sink })
            .also { engine = it }

    /** Renders like the UI thread until [done], recording the time of every picture shown; fails after five seconds. */
    private fun TrailerEngine.renderUntil(done: TrailerEngine.() -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!done()) {
            render()?.close()?.also { shown += positionUs() }
            if (System.nanoTime() > deadline) fail("Timed out in ${state}")
            Thread.sleep(2)
        }
    }

    @Test
    fun `a trailer plays to its end with all its pictures and its sound`() {
        val source = FakeSource(0.6)
        val sink = InstantSink()
        val player = engine({ source }, sink)
        player.playWhenReady = true
        player.prepare()
        player.renderUntil { state == TrailerEngine.State.ENDED }
        assertTrue(shown.size >= 2, "pictures shown: ${shown.size}")
        assertEquals(29L * 4096, sink.bytes)
        assertEquals(600_000L, player.bufferedUs)
        player.release()
        assertEquals(0, source.unaccounted())
    }

    @Test
    fun `a paused trailer shows its first picture and stays where it is`() {
        val player = engine({ FakeSource(1.0) }, InstantSink())
        player.prepare()
        player.renderUntil { state == TrailerEngine.State.READY && shown.isNotEmpty() }
        Thread.sleep(100)
        player.render()?.close()
        assertEquals(0L, player.positionUs())
        assertEquals(1, shown.size)
    }

    @Test
    fun `a seek while paused shows the picture at the target and the sound starts there`() {
        val source = FakeSource(1.0)
        val sink = InstantSink()
        val player = engine({ source }, sink)
        player.prepare()
        player.renderUntil { state == TrailerEngine.State.READY && shown.isNotEmpty() }
        player.seekTo(700_000L)
        assertEquals(TrailerEngine.State.BUFFERING, player.state)
        player.renderUntil { state == TrailerEngine.State.READY && shown.size == 2 }
        assertEquals(700_000L, player.positionUs())
        player.playWhenReady = true
        player.renderUntil { state == TrailerEngine.State.ENDED }
        player.release()
        assertEquals(0, source.unaccounted())
    }

    @Test
    fun `a trailer reopened at a position for a step down shows its first picture there and plays on from it`() {
        val source = FakeSource(1.0)
        val player = engine({ source }, InstantSink())
        player.prepare()
        player.seekTo(700_000L)
        player.playWhenReady = true
        player.renderUntil { shown.isNotEmpty() }
        assertTrue(shown.first() >= 700_000L, "first picture at ${shown.first()}")
        player.renderUntil { state == TrailerEngine.State.ENDED }
        player.release()
        assertEquals(0, source.unaccounted())
    }

    @Test
    fun `a trailer that does not open reports why and holds nothing`() {
        val events = Events()
        val sink = InstantSink()
        val player = engine({ throw IOException("HTTP 404") }, sink, events)
        player.prepare()
        assertTrue(events.failed.await(5, TimeUnit.SECONDS))
        assertEquals(null, player.render())
    }

    @Test
    fun `a released trailer closes its source and its sound`() {
        val source = FakeSource(30.0)
        val sink = InstantSink()
        val events = Events()
        val player = engine({ source }, sink, events)
        player.prepare()
        assertTrue(events.opened.await(5, TimeUnit.SECONDS))
        player.release()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!(source.closed && sink.closed) && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue(source.closed && sink.closed)
        assertEquals(0, source.unaccounted())
    }
}
