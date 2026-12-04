// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.diag.DiagLog
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/**
 * The engine's A/B numbers (DELOS-STREAM/DELOS-linux#3): the engine writes its metrics to the diagnostic log, a sample every 5 s
 * while a stream runs and one summary at its end, as `[A/B native] …` lines, which package/linux/delos-ab-report.sh lays side by
 * side for two runs. A metric the engine cannot measure is left out of its lines; the official Moonlight is the external reference.
 */
internal object AbMetrics {
    /** The metric names, in the report's order. The fps metrics are better higher, all others lower. */
    val NAMES = listOf(
        "receivedFps", "decodedFps", "drawnFps", "onePercentLowFps", "decodeMs", "handOffMs", "frameWaitMs", "frameWaitP95Ms", "renderMs",
        "lossPct", "jitterDropPct", "rttMs", "rttVarMs", "hostMs", "cpuPct",
    )

    fun higherIsBetter(name: String): Boolean = name.endsWith("Fps")

    /** `name=value` pairs in [NAMES]' order, one decimal (two for small values). */
    fun format(values: Map<String, Double>): String = NAMES.filter { it in values }.joinToString(" ") { "$it=${number(values.getValue(it))}" }

    fun number(value: Double): String = String.format(Locale.US, if (kotlin.math.abs(value) < 10) "%.2f" else "%.1f", value)

    fun log(engine: String, line: String) = DiagLog.i("Stream", "[A/B $engine] $line") // l10n-ignore
}

/**
 * A session's samples and its summary line: the average of each metric over the samples and its worst sample (the lowest of an fps
 * metric, the highest of the others), the session's duration, and the drops and stalls the engine counted.
 */
internal class AbSummary {
    private val samples = ArrayList<Map<String, Double>>()
    val count: Int get() = samples.size

    fun add(sample: Map<String, Double>) {
        if (sample.isNotEmpty()) samples += sample
    }

    fun average(name: String): Double? = samples.mapNotNull { it[name] }.takeIf { it.isNotEmpty() }?.average()

    fun worst(name: String): Double? = samples.mapNotNull { it[name] }.takeIf { it.isNotEmpty() }
        ?.let { if (AbMetrics.higherIsBetter(name)) it.min() else it.max() }

    /** `duration=…s samples=N drops=… stalls=… name.avg=… name.worst=…`; [drops] and [stalls] are left out when unknown. */
    fun line(durationSeconds: Double, drops: Long?, stalls: Long?): String = buildString {
        append("summary duration=").append(AbMetrics.number(durationSeconds)).append("s samples=").append(count)
        if (drops != null) append(" drops=").append(drops)
        if (stalls != null) append(" stalls=").append(stalls)
        for (name in AbMetrics.NAMES) {
            val average = average(name) ?: continue
            append(' ').append(name).append(".avg=").append(AbMetrics.number(average))
            append(' ').append(name).append(".worst=").append(AbMetrics.number(worst(name)!!))
        }
    }
}

/**
 * The engine's per-second statistics windows ([NativeStream.updateStats]) gathered into a 5 s sample: each metric is the average of
 * the windows that had it. A window whose drawn rate fell below half the stream's frame rate is a stall.
 */
internal class AbWindows(private val streamFps: Double, private val windowsPerSample: Int = 5) {
    private val pending = ArrayList<Map<String, Double>>()
    var stalls = 0L
        private set

    /** Adds a 1 s window; returns the 5 s sample when one is complete, else null. */
    fun add(window: Map<String, Double>): Map<String, Double>? {
        val drawn = window["drawnFps"]
        if (drawn != null && drawn < streamFps / 2) stalls++
        pending += window
        if (pending.size < windowsPerSample) return null
        val sample = AbMetrics.NAMES.mapNotNull { name ->
            pending.mapNotNull { it[name] }.takeIf { it.isNotEmpty() }?.let { name to it.average() }
        }.toMap()
        pending.clear()
        return sample
    }
}

/** A process's CPU use from /proc/PID/stat, in percent of one core (200 = two cores busy). */
internal class ProcessCpu(private val pid: Long, private val ticksPerSecond: Long = 100) {
    private var lastTicks = -1L
    private var lastNanos = 0L

    /** The use since the last call; null on the first call or when the process is gone. */
    fun sample(nowNanos: Long = System.nanoTime()): Double? {
        val ticks = ticks(pid) ?: return null
        val previous = lastTicks
        val previousNanos = lastNanos
        lastTicks = ticks
        lastNanos = nowNanos
        return if (previous < 0) null else percent(previous, ticks, previousNanos, nowNanos, ticksPerSecond)
    }

    companion object {
        /** User and system time of [pid] in clock ticks (fields 14 and 15 of /proc/PID/stat, counted after the command's ')'). */
        fun ticks(pid: Long): Long? = runCatching { parseTicks(Files.readString(Path.of("/proc/$pid/stat"))) }.getOrNull()

        fun parseTicks(stat: String): Long? {
            val fields = stat.substringAfterLast(')').trim().split(' ')
            // After the command: state is field 3, so utime (14) and stime (15) are the 12th and 13th here
            return if (fields.size < 13) null else fields[11].toLongOrNull()?.plus(fields[12].toLongOrNull() ?: return null)
        }

        fun percent(fromTicks: Long, toTicks: Long, fromNanos: Long, toNanos: Long, ticksPerSecond: Long): Double? {
            val seconds = (toNanos - fromNanos) / 1e9
            if (seconds <= 0) return null
            return (toTicks - fromTicks).toDouble() / ticksPerSecond / seconds * 100
        }
    }
}
