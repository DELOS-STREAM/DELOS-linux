// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.diag.DiagLevel
import com.limelight.diag.DiagLog
import com.limelight.shell.platform.SystemClock
import java.awt.EventQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Whether something that should beat every few milliseconds stood still ([check] at [now] with its last beat, milliseconds): the first
 * check that finds the beat [limitMs] old reports [Change.Stalled], and the first that finds a newer beat [Change.Recovered] with how
 * long it stood still; each once. One checking thread.
 */
internal class StallWatch(private val limitMs: Long) {
    sealed interface Change {
        val ms: Long

        data class Stalled(override val ms: Long) : Change
        data class Recovered(override val ms: Long) : Change
    }

    /** The last beat before the reported stall; [NONE] while it beats. */
    private var stalledAt = NONE

    fun check(now: Long, lastBeat: Long): Change? {
        if (stalledAt == NONE) {
            if (now - lastBeat < limitMs) return null
            stalledAt = lastBeat
            return Change.Stalled(now - lastBeat)
        }
        if (lastBeat == stalledAt) return null
        return Change.Recovered(lastBeat - stalledAt).also { stalledAt = NONE }
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
    }
}

/**
 * What SDL's event queue still holds after the controllers' poll ([SdlController.queuedEvents]: the count, then the most frequent types
 * with how many of each; -1 when the queue is shut down), for the diagnostic log. It is told when it changes between clear, a backlog
 * ([BACKLOG] or more events the poll leaves behind: once SDL's 65535 places are full it drops every new event, the pads' too) and shut
 * down (no controller event arrives at all), never at every poll.
 */
internal class SdlQueueWatch(private val log: (DiagLevel, String) -> Unit) {
    private enum class State { CLEAR, BACKLOG, SHUT_DOWN }

    private var state = State.CLEAR

    fun note(records: IntArray?) {
        val count = records?.firstOrNull() ?: return
        val now = when {
            count < 0 -> State.SHUT_DOWN
            count >= BACKLOG -> State.BACKLOG
            else -> State.CLEAR
        }
        if (now == state) return
        state = now
        when (now) {
            State.SHUT_DOWN -> log(DiagLevel.WARN, "SDL's event queue is shut down: no controller event arrives") // l10n-ignore
            State.BACKLOG -> log(DiagLevel.WARN, "SDL's event queue keeps at least $count events after the controllers' poll " + // l10n-ignore
                "(${types(records)}): once it is full, SDL drops the controllers' events too") // l10n-ignore
            State.CLEAR -> log(DiagLevel.INFO, "SDL's event queue is clear again") // l10n-ignore
        }
    }

    /** The types after the count, "0x200 x512, 0x1100 x3". */
    private fun types(records: IntArray): String =
        (1 until records.size - 1 step 2).joinToString { "0x%x x%d".format(records[it], records[it + 1]) }

    companion object {
        /** Leftovers this many or more: the queue fills; a poll that drains it leaves next to none. */
        const val BACKLOG = 500
    }
}

/**
 * Tells the diagnostic log when the controllers' loop ([LinuxInput]'s pad thread, SDL's one thread) or the window's thread stands
 * still for [STALL_MS] and when it runs again, with the stuck thread's stack: a controller that stops working while DELOS still runs
 * shows there whether one of them hung, and where (DELOS-STREAM/DELOS-linux#49). It looks every [CHECK_MS] from a thread of its own
 * and logs nothing while both run.
 */
internal class InputWatchdog(private val padThread: () -> Thread?) : AutoCloseable {
    @Volatile private var padBeat = SystemClock.uptimeMillis()
    @Volatile private var uiBeat = padBeat
    @Volatile private var uiThread: Thread? = null
    /** A beat of the window's thread is queued: one at a time, so a stuck thread's queue does not grow with them. */
    private val uiBeatQueued = AtomicBoolean(false)
    @Volatile private var running = true
    private val thread = Thread(::run, "DELOS input watchdog").apply { isDaemon = true }

    fun start() = thread.start()

    /** The controllers' loop goes round again at [now] (uptime ms). Pad thread. */
    fun padBeat(now: Long) {
        padBeat = now
    }

    private fun run() {
        val pad = StallWatch(STALL_MS)
        val ui = StallWatch(STALL_MS)
        try {
            while (running) {
                if (uiBeatQueued.compareAndSet(false, true)) EventQueue.invokeLater {
                    uiThread = Thread.currentThread()
                    uiBeat = SystemClock.uptimeMillis()
                    uiBeatQueued.set(false)
                }
                val now = SystemClock.uptimeMillis()
                pad.check(now, padBeat)?.let { report("The controllers' loop", it, padThread()) } // l10n-ignore
                ui.check(now, uiBeat)?.let { report("The window's thread", it, uiThread) } // l10n-ignore
                Thread.sleep(CHECK_MS)
            }
        } catch (_: InterruptedException) {
        }
    }

    private fun report(name: String, change: StallWatch.Change, thread: Thread?) {
        when (change) {
            is StallWatch.Change.Stalled -> {
                val ended = thread != null && !thread.isAlive
                val stack = thread?.takeIf { it.isAlive }?.stackTrace.orEmpty().take(STACK_FRAMES).joinToString("") { "\n  at $it" }
                DiagLog.w("Input", "$name has stood still for ${change.ms} ms${if (ended) "; its thread has ended" else ""}$stack") // l10n-ignore
            }
            is StallWatch.Change.Recovered -> DiagLog.i("Input", "$name runs again after ${change.ms} ms") // l10n-ignore
        }
    }

    override fun close() {
        running = false
        thread.interrupt()
    }

    companion object {
        /** How long a loop that beats every few milliseconds may stand still before the log hears of it. */
        const val STALL_MS = 2_000L
        private const val CHECK_MS = 500L
        private const val STACK_FRAMES = 24
    }
}
