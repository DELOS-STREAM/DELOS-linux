package com.limelight.shell.ui

import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import com.limelight.diag.DiagLog

/**
 * How smoothly the interface ran on a TV, one line in the diagnostic log each time the shell stops (issue #153: a TV box owner saw the
 * menus stutter and his log said nothing about them; a box may run its interface at 120 Hz, half the time per frame docs/gui/PERFORMANCE.md
 * is measured for). Frames are counted on a thread of their own, so the count costs the interface nothing.
 */
class ShellFrames private constructor(private val activity: Activity, private val thread: HandlerThread) {
    private val count = FrameCount()

    /** Writes the frames since the last call to the log and starts again. */
    fun log() {
        val hz = activity.windowManager.defaultDisplay.refreshRate
        count.take(hz)?.let { DiagLog.i("Shell", it) }
    }

    /** Ends the counting thread with its activity. */
    fun close() {
        thread.quitSafely()
    }

    companion object {
        fun attach(activity: Activity): ShellFrames {
            val thread = HandlerThread("ShellFrames").apply { start() }
            val frames = ShellFrames(activity, thread)
            activity.window.addOnFrameMetricsAvailableListener({ _, metrics, dropped ->
                // The first frame of a window is its layout, not motion
                if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 0L) frames.count.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION), dropped)
            }, Handler(thread.looper))
            return frames
        }
    }
}

/** The durations of the drawn frames in whole milliseconds, the last bucket for everything longer. */
internal class FrameCount {
    private val buckets = IntArray(LONGEST_MS + 1)
    private var unreported = 0

    @Synchronized fun add(nanos: Long, dropped: Int) {
        buckets[(nanos / 1_000_000).toInt().coerceIn(0, LONGEST_MS)]++
        unreported += dropped
    }

    /** The line for a display at [hz], or null when too few frames were drawn to say anything; the count starts again. */
    @Synchronized fun take(hz: Float): String? {
        val frames = buckets.sum()
        val line = if (frames < FEWEST) null else {
            val budget = 1000f / hz
            val late = (0..LONGEST_MS).sumOf { if (it >= budget) buckets[it] else 0 }
            "Interface frames: $frames at ${hz.toInt()} Hz, median ${percentile(frames, .5f)} ms, 95 % under ${percentile(frames, .95f) + 1} ms, " + // l10n-ignore
                "over ${budget.toInt()} ms: ${late * 100 / frames} %, unreported $unreported" // l10n-ignore
        }
        buckets.fill(0)
        unreported = 0
        return line
    }

    private fun percentile(frames: Int, share: Float): Int {
        var seen = 0
        for (ms in buckets.indices) {
            seen += buckets[ms]
            if (seen >= frames * share) return ms
        }
        return LONGEST_MS
    }

    private companion object {
        const val LONGEST_MS = 100
        const val FEWEST = 60
    }
}
