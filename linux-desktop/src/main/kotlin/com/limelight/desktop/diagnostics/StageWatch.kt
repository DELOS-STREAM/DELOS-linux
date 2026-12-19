// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.diagnostics

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Observes progress without calling SDL, JNI, network or UI locks. No recovery or scheduling changes. */
internal class StageWatch(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) : AutoCloseable {
    private var stage = "idle"
    private var since = clock()
    private var reported = false
    private var lastReport = Long.MIN_VALUE
    private var closed = false
    private var task: java.util.concurrent.ScheduledFuture<*>? = null

    @Synchronized fun enter(next: String) {
        if (closed) return
        stage = next
        since = clock()
    }

    /** Null during normal operation. At most one warning/recovery per ten seconds, even across stage changes. */
    @Synchronized fun sample(): String? {
        if (closed) return null
        val now = clock()
        val stalled = stage != "idle" && now - since >= 2000
        if ((!stalled && !reported) || (lastReport != Long.MIN_VALUE && now - lastReport < 10_000)) return null
        lastReport = now
        val line = if (stalled) "no progress stage=$stage ageMs=${now - since}" else "progress resumed stage=$stage"
        reported = stalled
        return line
    }

    fun start(heartbeat: (() -> String)? = null, log: (String) -> Unit): StageWatch {
        var heartbeatAt = clock()
        task = scheduler.scheduleAtFixedRate({
            val warning = sample()
            if (warning != null) { log(warning); heartbeatAt = clock() }
            else if (heartbeat != null && clock() - heartbeatAt >= 10_000) {
                heartbeatAt = clock()
                log(heartbeat())
            }
        }, 1, 1, TimeUnit.SECONDS)
        return this
    }

    @Synchronized override fun close() { closed = true; task?.cancel(false) }

    companion object {
        private val scheduler = Executors.newSingleThreadScheduledExecutor { work -> Thread(work, "DELOS stage diagnostics").apply { isDaemon = true } }
    }
}
