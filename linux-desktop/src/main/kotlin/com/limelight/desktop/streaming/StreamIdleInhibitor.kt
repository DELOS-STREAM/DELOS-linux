// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.diag.DiagLog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/** A single lease per stream. Desktop IPC stays off both the input and UI threads. */
internal class StreamIdleInhibitor(
    private val acquire: () -> AutoCloseable = LinuxIdleInhibition::acquire,
    private val warn: (String) -> Unit = { DiagLog.w("Stream", it) },
) : AutoCloseable {
    private val started = AtomicBoolean()
    private val ended = CountDownLatch(1)

    fun start() {
        if (ended.count == 0L || !started.compareAndSet(false, true)) return
        Thread(::hold, "DELOS idle inhibition").apply { isDaemon = true }.start()
    }

    private fun hold() {
        if (ended.count == 0L) return
        try {
            acquire().use { ended.await() }
        } catch (e: Exception) {
            warn("Stream idle inhibition unavailable: ${e.message}")
        } catch (e: LinkageError) {
            warn("Stream idle inhibition unavailable: ${e.message}")
        }
    }

    override fun close() = ended.countDown()
}
