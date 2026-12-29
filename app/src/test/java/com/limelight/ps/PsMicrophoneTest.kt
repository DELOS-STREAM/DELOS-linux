package com.limelight.ps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The capture thread of a console's microphone: it ends when the device's microphone does, and closing it waits for nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PsMicrophoneTest {
    /** A device's microphone whose [read] is the test's; [stop] releases one that waits. */
    private open class Input(val starts: Boolean = true) : PsMicInput {
        val started = AtomicInteger()
        val reads = AtomicInteger()
        val stopped = CountDownLatch(1)
        val closed = CountDownLatch(1)
        override fun start(): Boolean { started.incrementAndGet(); return starts }
        override fun stop() = stopped.countDown()
        override fun read(pcm: ShortArray, offset: Int, count: Int): Int { reads.incrementAndGet(); return count }
        override fun close() = closed.countDown()
    }

    private val failures = AtomicInteger()
    private val packets = Collections.synchronizedList(ArrayList<Int>())
    private var sent = CountDownLatch(3)
    private val encoder = object : PsMicEncoder {
        override fun encode(pcm: ShortArray, frameSize: Int, out: ByteArray) = frameSize / 12
        override fun close() = Unit
    }

    private fun microphone(frame: Int = PsMicrophone.FRAME, encoder: () -> PsMicEncoder = { this.encoder }, open: () -> PsMicInput?) =
        PsMicrophone(frame, { _, _ -> open() }, encoder, { failures.incrementAndGet() }) { packets += it.size; sent.countDown() }

    /** The word comes after the recorder was given back. */
    private fun failsOnce() {
        val until = System.nanoTime() + 5_000_000_000
        while (failures.get() == 0 && System.nanoTime() < until) Thread.sleep(1)
        assertEquals(1, failures.get())
    }

    private fun soon(latch: CountDownLatch) = latch.await(5, TimeUnit.SECONDS)

    @Test fun itSendsPacketsOfOneSizeUntilItIsClosed() {
        for ((frame, size) in listOf(480 to 40, 960 to 80)) {
            packets.clear()
            sent = CountDownLatch(3)
            val input = object : Input() { override fun read(pcm: ShortArray, offset: Int, count: Int): Int { Thread.sleep(1); return minOf(count, 200) } }
            val microphone = microphone(frame) { input }
            microphone.start()
            assertTrue(soon(sent))
            microphone.close()
            assertTrue(soon(input.closed))
            assertEquals(setOf(size), packets.toSet())
        }
        assertEquals("closed is no failure", 0, failures.get())
    }

    @Test fun aRecorderThatGivesNothingEndsTheThreadAndIsNotAskedAgain() {
        for (answer in listOf(0, -3, -6)) {
            failures.set(0)
            val input = object : Input() { override fun read(pcm: ShortArray, offset: Int, count: Int): Int { reads.incrementAndGet(); return answer } }
            val microphone = microphone { input }
            microphone.start()
            val ended = input.closed.await(1, TimeUnit.SECONDS)
            if (!ended) microphone.close()
            assertTrue("read says $answer: asked ${input.reads.get()} times", ended && input.reads.get() == 1)
            failsOnce()
        }
    }

    @Test fun aRecorderThatDoesNotBeginIsAFailureAndNeverRead() {
        val input = Input(starts = false)
        microphone { input }.start()
        assertTrue(soon(input.closed))
        assertEquals(0, input.reads.get())
        failsOnce()
    }

    @Test fun noMicrophoneAndNoEncoderAreSaid() {
        val told = CountDownLatch(2)
        val input = Input()
        PsMicrophone(open = { _, _ -> null }, encoder = { encoder }, failed = told::countDown) {}.start()
        PsMicrophone(open = { _, _ -> input }, encoder = { error("no encoder") }, failed = told::countDown) {}.start()
        assertTrue(soon(told))
        assertTrue(soon(input.closed))
    }

    @Test fun closingStopsAReadThatWaitsAndWaitsForNothing() {
        val waits = CountDownLatch(1)
        val input = object : Input() {
            override fun read(pcm: ShortArray, offset: Int, count: Int): Int { waits.countDown(); stopped.await(20, TimeUnit.SECONDS); return 0 }
        }
        val microphone = microphone { input }
        microphone.start()
        assertTrue(soon(waits))
        microphone.close()
        assertEquals("the recorder is stopped", 0L, input.stopped.count)
        assertTrue("and given back", soon(input.closed))
        assertEquals(0, failures.get())
    }

    @Test fun oneThatIsClosedWhileItOpensNeverRecords() {
        val opening = CountDownLatch(1)
        val opened = CountDownLatch(1)
        val input = Input()
        val microphone = microphone { opening.countDown(); opened.await(20, TimeUnit.SECONDS); input }
        microphone.start()
        assertTrue(soon(opening))
        val from = System.nanoTime()
        microphone.close()
        assertTrue("the caller may be the interface", System.nanoTime() - from < 150_000_000)
        opened.countDown()
        assertTrue(soon(input.closed))
        assertEquals("not for a moment", 0 to 0, input.started.get() to input.reads.get())
        assertFalse(failures.get() > 0)
    }

    @Test fun aStreamsMicrophoneIsOpenOnlyInFrontAndKeepsTheMute() {
        val inputs = Collections.synchronizedList(ArrayList<Input>())
        val microphone = PsStreamMicrophone(inFront = false) { failed ->
            PsMicrophone(open = { _, _ -> object : Input() { override fun read(pcm: ShortArray, offset: Int, count: Int): Int { Thread.sleep(1); return count } }.also { inputs += it } },
                encoder = { encoder }, failed = failed) { packets += it.size; sent.countDown() }
        }
        assertTrue("it is there for the menu", microphone.available)
        assertEquals("but not open", 0, inputs.size)
        microphone.inFront = true
        assertTrue(soon(sent))
        microphone.muted = true
        microphone.inFront = false
        assertTrue("given back", soon(inputs.single().closed))
        packets.clear()
        microphone.inFront = true
        val until = System.nanoTime() + 5_000_000_000
        while ((inputs.size < 2 || inputs[1].started.get() == 0) && System.nanoTime() < until) Thread.sleep(1)
        Thread.sleep(50)
        assertEquals("still muted", 0, packets.size)
        microphone.close()
        assertTrue(soon(inputs[1].closed))
        microphone.inFront = false
        microphone.inFront = true
        assertEquals("closed for good", 2, inputs.size)
    }

    @Test fun aStreamsMicrophoneThatDiedIsNoneAnyMore() {
        val opened = AtomicInteger()
        val microphone = PsStreamMicrophone(inFront = true) { failed -> PsMicrophone(open = { _, _ -> opened.incrementAndGet(); null }, encoder = { encoder }, failed = failed) {} }
        val until = System.nanoTime() + 5_000_000_000
        while (microphone.available && System.nanoTime() < until) Thread.sleep(1)
        assertFalse(microphone.available)
        microphone.inFront = false
        microphone.inFront = true
        assertEquals("not tried again", 1, opened.get())
    }
}
