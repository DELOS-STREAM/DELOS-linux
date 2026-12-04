package com.limelight.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class StreamStopsTest {
    @Test
    fun aNewStreamWaitsUntilTheOldStopIsOver() {
        val stop = StreamStops.begin()
        val admitted = CountDownLatch(1)
        val result = AtomicBoolean(false)
        Thread {
            result.set(StreamStops.awaitIdle { true })
            admitted.countDown()
        }.start()
        try {
            assertFalse("admitted while the old stream still stops", admitted.await(300, TimeUnit.MILLISECONDS))
        } finally {
            stop.end()
        }
        assertTrue(admitted.await(2, TimeUnit.SECONDS))
        assertTrue(result.get())
        assertFalse(StreamStops.busy)
    }

    @Test
    fun aCancelledStreamStopsWaiting() {
        val stop = StreamStops.begin()
        try {
            val wanted = AtomicBoolean(true)
            val done = CountDownLatch(1)
            val result = AtomicBoolean(true)
            Thread {
                result.set(StreamStops.awaitIdle { wanted.get() })
                done.countDown()
            }.start()
            wanted.set(false)
            assertTrue(done.await(2, TimeUnit.SECONDS))
            assertFalse(result.get())
        } finally {
            stop.end()
        }
    }

    @Test
    fun endingAStopTwiceDoesNotReleaseAnotherOne() {
        val first = StreamStops.begin()
        val second = StreamStops.begin()
        first.end()
        first.end()
        assertTrue("the second stop still runs", StreamStops.busy)
        second.end()
        assertFalse(StreamStops.busy)
        assertTrue(StreamStops.awaitIdle { false })
    }

    @Test
    fun anOldStreamsStopDoesNotEndANewStreamsQuit() {
        val old = Any()
        val new = Any()
        StreamExit.quitStarted(old)
        StreamExit.quitStarted(new)
        StreamExit.quitEnded(old)
        assertTrue("the new stream's Quit game still runs", StreamExit.quitting)
        StreamExit.quitEnded(new)
        assertFalse(StreamExit.quitting)
    }

    @Test
    fun aSlowStopIsReportedWhileItRunsAndWithItsTime() {
        val warnings = java.util.concurrent.CopyOnWriteArrayList<String>()
        slowStopWarning(100, { warnings += it }) { Thread.sleep(400) }
        assertEquals(warnings.toString(), 2, warnings.size)
        assertTrue(warnings[0].contains("takes longer than 100 ms"))
        assertTrue(warnings[1].startsWith("Stopping the connection took "))
        warnings.clear()
        slowStopWarning(1_000, { warnings += it }) {}
        Thread.sleep(50)
        assertTrue("a quick stop says nothing", warnings.isEmpty())
    }
}
