// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

/**
 * The frame budget's window in the DELOS window ([FrameBudget]; Android counts its statistics window in DelosOutput.onQueueWindow):
 * the frames due and missed over about a second. Every picture the decoder handed over is due; a picture the window never drew (a
 * newer one took its draw, the presentation ids between two drawn pictures) is missed. DELOS Tide's generated steps are due, and a
 * step whose refresh had passed is missed. A gap longer than [MAX_GAP_NANOS] between two drawn pictures (the stage was off, the
 * stream paused or froze) starts over instead of counting the pictures in it. Drawing thread only.
 */
internal class LinuxFrameBudgetMeter {
    data class Window(val seconds: Float, val expected: Int, val missed: Int)

    private var startNanos = 0L
    private var lastDrawNanos = 0L
    private var picture = -1L
    private var due = 0
    private var missed = 0

    /** The stage drew picture [picture] (its presentation id; a redraw repeats it) at [nowNanos]. */
    fun drew(picture: Long, nowNanos: Long) {
        if (startNanos == 0L) startNanos = nowNanos
        if (this.picture >= 0 && picture <= this.picture) return
        val gap = picture - this.picture
        if (this.picture < 0 || nowNanos - lastDrawNanos > MAX_GAP_NANOS) {
            due++
        } else {
            due += gap.toInt()
            missed += (gap - 1).toInt()
        }
        this.picture = picture
        lastDrawNanos = nowNanos
    }

    /** DELOS Tide made a step for its refresh, or skipped it because the refresh had passed ([late]). */
    fun tideStep(late: Boolean) {
        due++
        if (late) missed++
    }

    /** The window that ends at [nowNanos] once it lasted a second, else null. */
    fun close(nowNanos: Long): Window? {
        if (startNanos == 0L || nowNanos - startNanos < WINDOW_NANOS) return null
        val window = Window((nowNanos - startNanos) / 1e9f, due, missed)
        startNanos = nowNanos
        due = 0
        missed = 0
        return window
    }

    /** The stage stopped: the next picture starts a new window. */
    fun reset() {
        startNanos = 0L
        picture = -1L
        due = 0
        missed = 0
    }

    companion object {
        const val WINDOW_NANOS = 1_000_000_000L
        const val MAX_GAP_NANOS = 250_000_000L
    }
}
