// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.SdlThread
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SdlThreadTest {
    @Test fun workFromOtherThreadsRunsOnTheOwnerAndInlineWithoutOne() {
        // No owner: the caller runs it
        assertSame(Thread.currentThread(), SdlThread.call { Thread.currentThread() })
        val claimed = CountDownLatch(1)
        val stop = CountDownLatch(1)
        val owner = Thread {
            SdlThread.claim()
            claimed.countDown()
            // As without a controller: work handed over does not wait for the rest to end
            while (stop.count > 0) SdlThread.rest(60_000)
            SdlThread.release()
        }.apply { isDaemon = true; start() }
        assertTrue(claimed.await(2, TimeUnit.SECONDS))
        try {
            assertSame(owner, SdlThread.call { Thread.currentThread() })
            val posted = CountDownLatch(1)
            var ranOn: Thread? = null
            SdlThread.post { ranOn = Thread.currentThread(); posted.countDown() }
            assertTrue(posted.await(2, TimeUnit.SECONDS))
            assertSame(owner, ranOn)
            assertEquals(42, SdlThread.call { 42 })
        } finally {
            stop.countDown()
            SdlThread.post {}
            owner.join(2_000)
        }
    }
}
