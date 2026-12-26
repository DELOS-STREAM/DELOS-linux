package com.limelight.ps

import java.util.concurrent.atomic.AtomicInteger

/**
 * Sends the newest button packet again 20, 50 and 100 ms after it went out (protocol notes 8.3): the console does not
 * acknowledge it, and without a repeat a lost press waits for the 200 ms timer. Every repeat is the same packet with the same
 * sequence number, so the console applies its events once; a newer event ends the series, because its packet carries the earlier
 * events too.
 *
 * [later] runs a task after a delay in milliseconds, [send] sends the button history as it is.
 */
internal class PsHistoryRepeats(private val later: (Long, Runnable) -> Unit, private val send: () -> Unit) {
    private val newest = AtomicInteger()

    /** A packet with a new event has just gone out. */
    fun sent() = repeat(newest.incrementAndGet(), 0)

    private fun repeat(packet: Int, step: Int) {
        val before = if (step == 0) 0L else AFTER_MS[step - 1]
        later(AFTER_MS[step] - before) {
            if (packet == newest.get()) {
                send()
                if (step + 1 < AFTER_MS.size) repeat(packet, step + 1)
            }
        }
    }

    companion object {
        private val AFTER_MS = longArrayOf(20, 50, 100)
    }
}
