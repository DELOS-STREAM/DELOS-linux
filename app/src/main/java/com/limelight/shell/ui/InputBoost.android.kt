package com.limelight.shell.ui

import com.limelight.shell.platform.Activity
import android.os.Build
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Looper
import android.os.PerformanceHintManager
import android.os.Process
import com.limelight.shell.platform.Log
import android.view.FrameMetrics
import java.io.File

/**
 * Keeps the interface's threads fast when a controller or remote moves the focus (owner, 2026-11-30; docs/gui/PERFORMANCE.md). A
 * phone raises its CPU clocks on a touch by itself; a key from a pad or a TV remote does not, so after a still moment the first frames
 * of a move ran on idle clocks and came late. This is an ADPF hint session (Android 12+) for the main and render threads: every
 * frame reports its CPU time against the 60 Hz budget, and a key press reports a late frame at once, which asks the system for
 * higher clocks before the move's first frame is composed. Without the service (no session) nothing happens.
 */
class InputBoost private constructor(private val session: PerformanceHintManager.Session) {
    /** A key or a pad button went down: the frames it causes are about to come. */
    fun onInput() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { session.reportActualWorkDuration(TARGET_NANOS * 2) }
    }

    companion object {
        private const val TARGET_NANOS = 16_666_667L

        /** Starts the session for [activity]'s window, or null where the system has no hint service. */
        fun attach(activity: Activity): InputBoost? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
            val manager = activity.getSystemService(PerformanceHintManager::class.java) ?: return null
            val threads = (listOf(Process.myTid()) + renderThreads()).distinct().toIntArray()
            val session = runCatching { manager.createHintSession(threads, TARGET_NANOS) }.getOrNull()
            Log.i("InputBoost", "hint session ${if (session != null) "on" else "unavailable"} for ${threads.size} threads") // l10n-ignore
            session ?: return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) runCatching { session.setPreferPowerEfficiency(false) }
            // Each frame's CPU part (input to the GPU's turn): the session learns what a frame really costs here
            activity.window.addOnFrameMetricsAvailableListener({ _, metrics, _ ->
                val cpu = metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) + metrics.getMetric(FrameMetrics.ANIMATION_DURATION) +
                    metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) + metrics.getMetric(FrameMetrics.DRAW_DURATION) +
                    metrics.getMetric(FrameMetrics.SYNC_DURATION) + metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION)
                if (cpu > 0) runCatching { session.reportActualWorkDuration(cpu) }
            }, Handler(Looper.getMainLooper()))
            return InputBoost(session)
        }

        /** The ids of this process's render threads (HWUI's "RenderThread"), read from /proc. */
        private fun renderThreads(): List<Int> = runCatching {
            File("/proc/self/task").listFiles().orEmpty().mapNotNull { task ->
                val name = runCatching { File(task, "comm").readText().trim() }.getOrDefault("")
                if (name == "RenderThread") task.name.toIntOrNull() else null
            }
        }.getOrDefault(emptyList())
    }
}
