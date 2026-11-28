// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.storage.LinuxHostArtworkCoordinator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.util.concurrent.atomic.AtomicInteger

class LinuxHostArtworkCoordinatorTest {
    @Test
    fun sessionPauseAbortsActiveHostArtworkAndBlocksNewDownloadsUntilResume() = runBlocking {
        val coordinator = LinuxHostArtworkCoordinator(maxConcurrentDownloads = 2)
        val started = CompletableDeferred<Unit>()
        val abort = CompletableDeferred<Unit>()
        val requestAborted = AtomicInteger()
        val download = launch {
            coordinator.withArtwork("host-a", {
                requestAborted.incrementAndGet()
                abort.complete(Unit)
            }) {
                started.complete(Unit)
                abort.await()
                "finished"
            }
        }
        started.await()
        coordinator.pauseForSession("host-a")
        assertTrue(coordinator.isPaused("host-a"))
        assertEquals(1, requestAborted.get())
        assertNull(coordinator.withArtwork("host-a", {}) { "must not start" })
        download.join()
        coordinator.resumeLibrary("host-a")
        assertFalse(coordinator.isPaused("host-a"))
        assertEquals("resumed", coordinator.withArtwork("host-a", {}) { "resumed" })
    }

    @Test
    fun backgroundArtworkConcurrencyNeverExceedsConfiguredBound() = runBlocking {
        val coordinator = LinuxHostArtworkCoordinator(maxConcurrentDownloads = 2)
        val active = AtomicInteger()
        val maximum = AtomicInteger()
        (1..8).map { index ->
            async {
                coordinator.withArtwork("host-$index", {}) {
                    val now = active.incrementAndGet()
                    maximum.updateAndGet { old -> maxOf(old, now) }
                    delay(30)
                    active.decrementAndGet()
                    index
                }
            }
        }.awaitAll()
        assertEquals(2, maximum.get())
        assertTrue(maximum.get() <= LinuxHostArtworkCoordinator.MAX_CONCURRENT_DOWNLOADS)
    }
}
