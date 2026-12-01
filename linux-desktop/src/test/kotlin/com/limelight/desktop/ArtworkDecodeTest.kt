// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

class ArtworkDecodeTest {
    @Test fun artworkDecodesOnABoundedBackgroundPriorityPool() = runBlocking {
        val caller = Thread.currentThread()
        withContext(ArtworkDecode.dispatcher) {
            assertNotSame(caller, Thread.currentThread())
            assertEquals(Thread.MIN_PRIORITY, Thread.currentThread().priority)
            assertTrue(Thread.currentThread().isDaemon)
        }
        assertTrue(ArtworkDecode.threads in 1..2)
    }
}
