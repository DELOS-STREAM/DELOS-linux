package com.limelight.shell

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The stops of ended streams that still run on their own thread: the connection's stop and Quit game's retries, which keep asking
 * the PC for up to about 20 s after the stream left the screen (a PC that does not answer: about a minute). A new stream connects
 * only once they are over, so a late Quit game of the old stream cannot quit the game just launched and the old connection has let
 * go of the native core. The rule (admission stays held until the old stream is fully stopped) comes from Lee's (@waspsoton)
 * DELOS for Linux backend.
 */
object StreamStops {
    /** How often a waiting stream asks whether it should still wait (the player can cancel its loader meanwhile). */
    private const val POLL_MS = 100L

    private val lock = ReentrantLock()
    private val idle = lock.newCondition()
    private var running = 0

    /** Whether a stop still runs. */
    val busy: Boolean get() = lock.withLock { running > 0 }

    /** A stop starts; the thread that runs it ends it with [Stop.end], whatever happens. */
    fun begin(): Stop {
        lock.withLock { running++ }
        return Stop()
    }

    /**
     * Blocks until no stop runs: true then, false once [keepWaiting] says the new stream is no longer wanted. A stream's own
     * connecting thread calls it before it contacts the PC, never the UI thread.
     */
    fun awaitIdle(keepWaiting: () -> Boolean): Boolean = lock.withLock {
        while (running > 0) {
            if (!keepWaiting()) return false
            idle.await(POLL_MS, TimeUnit.MILLISECONDS)
        }
        true
    }

    /** One running stop; ending it again does nothing. */
    class Stop internal constructor() {
        private var ended = false

        fun end() = lock.withLock {
            if (ended) return@withLock
            ended = true
            running--
            idle.signalAll()
        }
    }
}

/** Stopping the connection takes a few hundred ms; longer than this is logged (Lee's (@waspsoton) 2 s stop deadline). */
const val STOP_WARN_MS = 2_000L

/**
 * Runs [stop] and tells [warn] when it is slow: once when it has run [limitMs] and still runs (a stop that hangs is seen while it
 * hangs), and its whole time when it ends after that. Nothing can be forced in-process, so this is a diagnostic only. The same
 * rule as DELOS for Linux (NativeStream.kt, `slowStopWarning`).
 */
fun slowStopWarning(limitMs: Long, warn: (String) -> Unit, stop: () -> Unit) {
    val started = System.nanoTime()
    val watch = java.util.Timer("DELOS stream stop watch", true) // l10n-ignore
    watch.schedule(object : java.util.TimerTask() {
        override fun run() = warn("Stopping the connection takes longer than $limitMs ms") // l10n-ignore
    }, limitMs)
    try {
        stop()
    } finally {
        watch.cancel()
        val ms = (System.nanoTime() - started) / 1_000_000
        if (ms >= limitMs) warn("Stopping the connection took $ms ms") // l10n-ignore
    }
}
