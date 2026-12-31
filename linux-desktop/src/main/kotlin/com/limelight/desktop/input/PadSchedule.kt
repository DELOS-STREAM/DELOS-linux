// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

/**
 * When the controllers' loop does what. A stream's pads are read every millisecond, as Moonlight Qt reads them: every fourth turn is the
 * whole one (SDL's records for the shell, the window's work), the three between only send what the pads did to the PC
 * ([SdlController.pump]), without allocating. Without a stream the loop does its whole turn every four milliseconds, and while there is no
 * controller either only as often as it takes to see one that comes. Pad thread.
 */
internal class PadSchedule {
    private var pumps = 0

    /** How long the loop waits after this turn. */
    var waitMs = WHOLE_MS
        private set

    /** Whether the turn that starts now is a whole one; [forwarding]: a stream takes the pads; [idle]: there is neither a stream nor a pad. */
    fun whole(forwarding: Boolean, idle: Boolean): Boolean {
        waitMs = if (forwarding) PUMP_MS else if (idle) IDLE_MS else WHOLE_MS
        if (forwarding && pumps < PUMPS) {
            pumps++
            return false
        }
        pumps = 0
        return true
    }

    companion object {
        const val IDLE_MS = 50L
        const val WHOLE_MS = 4L
        const val PUMP_MS = 1L
        private const val PUMPS = (WHOLE_MS / PUMP_MS).toInt() - 1
    }
}

/**
 * How long the controllers' changes take to leave DELOS, one line for every second with changes ([SdlController.inputTimings]).
 * SDL 2 stamps an event when it reads it, not when the player pressed: the time a change waited to be read lies between 0 and the time
 * since the read before, so that is logged as well.
 */
internal class InputTimingLog(private val log: (String) -> Unit) {
    fun add(timings: IntArray) {
        val changes = timings.size / 2
        if (changes == 0) return
        val waits = IntArray(changes) { timings[it * 2] }.apply { sort() }
        val sends = IntArray(changes) { timings[it * 2 + 1] }.apply { sort() }
        log("Controllers to the PC: $changes changes in the last second; since the read before ${line(waits)}; from SDL's stamp to the send ${line(sends)}") // l10n-ignore
    }

    private fun line(sorted: IntArray): String = "mean %.2f p95 %.2f max %.2f ms".format( // l10n-ignore
        java.util.Locale.ROOT, sorted.average() / 1000, sorted[(sorted.size * 95 + 99) / 100 - 1] / 1000.0, sorted.last() / 1000.0)
}
