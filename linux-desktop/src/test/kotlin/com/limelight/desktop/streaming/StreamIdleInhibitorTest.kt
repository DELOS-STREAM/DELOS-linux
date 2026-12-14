// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class StreamIdleInhibitorTest {
    @Test fun holdsOneLeaseUntilTheStreamEnds() {
        val acquired = CountDownLatch(1)
        val released = CountDownLatch(1)
        val requests = AtomicInteger()
        val closes = AtomicInteger()
        val inhibitor = StreamIdleInhibitor({
            requests.incrementAndGet()
            acquired.countDown()
            AutoCloseable { closes.incrementAndGet(); released.countDown() }
        })
        try {
            inhibitor.start()
            await(acquired)
            // Repeated connection notifications leave the original lease in place.
            inhibitor.start()
            assertEquals(1L, released.count)
        } finally {
            inhibitor.close()
        }
        inhibitor.close()
        inhibitor.start()
        await(released)
        assertEquals(1, requests.get())
        assertEquals(1, closes.get())
    }

    @Test fun closesAnAcquisitionThatCompletesAfterDisconnect() {
        val acquiring = CountDownLatch(1)
        val reply = CountDownLatch(1)
        val released = CountDownLatch(1)
        val inhibitor = StreamIdleInhibitor({
            acquiring.countDown()
            await(reply)
            AutoCloseable { released.countDown() }
        })
        inhibitor.start()
        try {
            await(acquiring)
            inhibitor.close()
        } finally {
            reply.countDown()
            inhibitor.close()
        }
        await(released)
    }

    @Test fun closingBeforeTheConnectionCallbackSkipsAcquisition() {
        val requested = CountDownLatch(1)
        val inhibitor = StreamIdleInhibitor({ requested.countDown(); AutoCloseable {} })
        inhibitor.close()
        inhibitor.start()
        assertEquals(1L, requested.count)
    }

    @Test fun reportsFailureWithoutPreventingCleanupOrTheNextStream() {
        val reported = CountDownLatch(1)
        val failed = StreamIdleInhibitor({ error("No idle backend") }, { warning ->
            if ("No idle backend" in warning) reported.countDown()
        })
        failed.start()
        try {
            await(reported)
        } finally {
            failed.close()
        }
        val acquired = CountDownLatch(1)
        val released = CountDownLatch(1)
        val next = StreamIdleInhibitor({
            acquired.countDown()
            AutoCloseable { released.countDown() }
        })
        next.start()
        try {
            await(acquired)
        } finally {
            next.close()
        }
        await(released)
    }

    @Test fun releaseFailureIsReportedWithoutRetryingTheLease() {
        val acquired = CountDownLatch(1)
        val reported = CountDownLatch(1)
        val releases = AtomicInteger()
        val inhibitor = StreamIdleInhibitor({
            acquired.countDown()
            AutoCloseable { releases.incrementAndGet(); error("Release failed") }
        }, { warning -> if ("Release failed" in warning) reported.countDown() })
        inhibitor.start()
        try {
            await(acquired)
        } finally {
            inhibitor.close()
        }
        await(reported)
        inhibitor.close()
        assertEquals(1, releases.get())
    }

    private fun await(latch: CountDownLatch) = assertTrue("Idle-inhibitor worker did not respond", latch.await(5, TimeUnit.SECONDS))
}
