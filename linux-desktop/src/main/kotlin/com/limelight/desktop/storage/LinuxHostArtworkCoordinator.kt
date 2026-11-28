// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.storage

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicLong

/** Limits background box-art traffic and lets session control preempt in-flight artwork reads. */
class LinuxHostArtworkCoordinator(maxConcurrentDownloads: Int = MAX_CONCURRENT_DOWNLOADS) {
    private val permits = Semaphore(maxConcurrentDownloads.also { require(it > 0) })
    private val hostLocks = mutableMapOf<String, Mutex>()
    private val lock = Any()
    private val pausedHosts = mutableSetOf<String>()
    private val activeRequests = mutableMapOf<String, MutableMap<Long, () -> Unit>>()
    private val requestIds = AtomicLong()

    /** Returns null if a launch/session has priority for this host. */
    suspend fun <T> withArtwork(hostKey: String, abortRequest: () -> Unit, block: suspend () -> T): T? =
        permits.withPermit {
            val hostLock = synchronized(lock) { hostLocks.getOrPut(hostKey) { Mutex() } }
            hostLock.withLock {
                val id = requestIds.incrementAndGet()
                val registered = synchronized(lock) {
                    if (hostKey in pausedHosts) false
                    else {
                        activeRequests.getOrPut(hostKey) { linkedMapOf() }[id] = abortRequest
                        true
                    }
                }
                if (!registered) return@withLock null
                try { block() }
                finally {
                    synchronized(lock) {
                        activeRequests[hostKey]?.let { requests ->
                            requests.remove(id)
                            if (requests.isEmpty()) activeRequests.remove(hostKey)
                        }
                    }
                }
            }
        }

    /** Blocks new art, aborts active host art transfers and waits until they release their requests. */
    suspend fun pauseForSession(hostKey: String) {
        val abort = synchronized(lock) {
            pausedHosts += hostKey
            activeRequests[hostKey]?.values?.toList().orEmpty()
        }
        abort.forEach { runCatching(it) }
        while (synchronized(lock) { activeRequests[hostKey]?.isNotEmpty() == true }) delay(10)
    }

    /** Resume only after the session returns to the game library or launch fails. */
    fun resumeLibrary(hostKey: String) {
        synchronized(lock) { pausedHosts.remove(hostKey) }
    }

    fun isPaused(hostKey: String): Boolean = synchronized(lock) { hostKey in pausedHosts }

    fun activeDownloads(hostKey: String): Int = synchronized(lock) { activeRequests[hostKey]?.size ?: 0 }

    companion object { const val MAX_CONCURRENT_DOWNLOADS = 2 }
}
