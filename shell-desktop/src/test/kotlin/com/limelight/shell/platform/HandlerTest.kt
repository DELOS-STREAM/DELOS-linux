package com.limelight.shell.platform

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class HandlerTest {
    @Test fun postsFromManyThreadsEachRunOnceOnTheUiThread() {
        val handler = Handler(Looper.getMainLooper())
        val runs = AtomicInteger()
        val offUi = AtomicInteger()
        val done = CountDownLatch(200)
        val threads = (1..8).map {
            Thread {
                repeat(25) {
                    handler.post {
                        if (!java.awt.EventQueue.isDispatchThread()) offUi.incrementAndGet()
                        runs.incrementAndGet()
                        done.countDown()
                    }
                }
            }.apply { start() }
        }
        threads.forEach(Thread::join)
        done.await(5, TimeUnit.SECONDS)
        assertEquals(200, runs.get())
        assertEquals(0, offUi.get())
    }

    @Test fun aRemovedPostDoesNotRun() {
        val handler = Handler(Looper.getMainLooper())
        val runs = AtomicInteger()
        val r = Runnable { runs.incrementAndGet() }
        handler.postDelayed(r, 150)
        handler.removeCallbacks(r)
        Thread.sleep(300)
        java.awt.EventQueue.invokeAndWait {}
        assertEquals(0, runs.get())
    }
}
