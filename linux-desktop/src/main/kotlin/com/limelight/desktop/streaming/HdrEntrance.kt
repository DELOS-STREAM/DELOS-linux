// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * How a stream enters the screen (DELOS-STREAM/DELOS-linux#7), one explicit state machine: an HDR stream's game appears once, in its
 * HDR window, with one arrival. With HDR on, the shell's own launch stays in front while the stream decides whether its HDR window
 * opens ([Phase.DECIDING]); an opened window runs the stream's whole launch, and the shell's stays in front of the DELOS window until
 * that window shows its content ([Phase.OPENING]); the DELOS window never shows the stream then. The loader opens onto the stream
 * (its arrival over the first pictures) only once the connection runs and the stream is on screen where it is shown
 * ([Phase.CONNECTING] → [Phase.ARRIVING]), and the stream is [Phase.LIVE] once the loader is gone. An SDR stream shows in the DELOS
 * window as soon as that is decided.
 *
 * Every waiting phase has a limit ([overdue], checked off the UI thread by [HdrWatchdog]): a window that does not show its content
 * is taken as shown, and a decision or an arrival that never comes ends the stream with a result instead of a tunnel for ever.
 * Transitions on the UI thread; [phase] and [since] are readable from any thread.
 */
internal class HdrEntrance(private val now: () -> Long = System::currentTimeMillis) {
    enum class Phase { IDLE, DECIDING, OPENING, CONNECTING, ARRIVING, LIVE, FAILED }

    /** What [overdue] asks for. */
    enum class Overdue { NONE, TAKE_AS_SHOWN, FAIL }

    @Volatile var phase = Phase.IDLE
        private set

    /** When [phase] began (the [now] clock). */
    @Volatile var since = 0L
        private set

    /** The stream has its HDR window. */
    var window by mutableStateOf(false)
        private set

    /** The HDR window shows its content. */
    var onScreen by mutableStateOf(false)
        private set

    // Compose reads these: the phases that decide what the DELOS window shows
    private var deciding by mutableStateOf(false)
    private var connected = false

    /** The shell's launch is in front of the DELOS window (the stream shows nothing there yet). */
    val holdsShell: Boolean get() = deciding || (window && !onScreen)

    /** The DELOS window shows the stream (its launch, its video and its interface): an SDR stream's, once it is decided. */
    val inDelosWindow: Boolean get() = !deciding && !window

    /** The stream starts; [hdr]: HDR is on, so it may open its HDR window. */
    fun start(hdr: Boolean) {
        deciding = hdr
        enter(if (hdr) Phase.DECIDING else Phase.CONNECTING)
    }

    /** The stream decided: with its HDR window ([opened]) or without (SDR). */
    fun decided(opened: Boolean) {
        window = opened
        deciding = false
        if (phase == Phase.DECIDING) enter(if (opened) Phase.OPENING else Phase.CONNECTING)
    }

    /** The start failed: whatever shows the result shows now, in the DELOS window when there is no HDR window. */
    fun failed() {
        deciding = false
        enter(Phase.FAILED)
    }

    /** The connection runs. Returns whether the loader opens onto the stream now. */
    fun connectionStarted(): Boolean {
        connected = true
        return open()
    }

    /** The HDR window shows its content (or is taken as showing it after a wait). Returns whether the loader opens onto the stream now. */
    fun shown(): Boolean {
        if (window) onScreen = true
        if (phase == Phase.OPENING) enter(Phase.CONNECTING)
        return open()
    }

    /** The loader is gone: the stream is live. */
    fun arrived() {
        if (phase == Phase.ARRIVING || phase == Phase.CONNECTING) enter(Phase.LIVE)
    }

    /**
     * Any thread: whether the current phase has waited too long at [nowMs]. A window that does not show its content within
     * [ON_SCREEN_WAIT_MS] is taken as shown (the stream goes on in it); a decision that takes longer than [DECIDE_LIMIT_MS] or an
     * arrival longer than [ARRIVAL_LIMIT_MS] ends the stream. The connection itself has the connection's own limits.
     */
    fun overdue(nowMs: Long = now()): Overdue {
        val waited = nowMs - since
        return when (phase) {
            Phase.DECIDING -> if (waited > DECIDE_LIMIT_MS) Overdue.FAIL else Overdue.NONE
            Phase.OPENING -> if (waited > ON_SCREEN_WAIT_MS) Overdue.TAKE_AS_SHOWN else Overdue.NONE
            Phase.ARRIVING -> if (waited > ARRIVAL_LIMIT_MS) Overdue.FAIL else Overdue.NONE
            else -> Overdue.NONE
        }
    }

    /** The loader opens once: the connection runs and the stream is on screen where it is shown. */
    private fun open(): Boolean {
        if (phase != Phase.CONNECTING || !connected) return false
        enter(Phase.ARRIVING)
        return true
    }

    private fun enter(next: Phase) {
        if (phase == Phase.FAILED) return
        since = now()
        phase = next
    }

    companion object {
        /** The longest the HDR window may take to show its content before the stream goes on in it all the same. */
        const val ON_SCREEN_WAIT_MS = 2_000L

        /** The longest the probe and the window's opening may take. */
        const val DECIDE_LIMIT_MS = 10_000L

        /**
         * The longest from the loader's opening to the stream: the loader's own bounded waits (a first frame, the arrival's start
         * and end) and its animations, with room to spare.
         */
        const val ARRIVAL_LIMIT_MS = 20_000L
    }
}
