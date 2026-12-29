// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import java.io.File
import java.util.Locale

/**
 * The A/B numbers of an Android stream (DELOS-android #173), ported from the Linux engine's (DELOS-linux #3, #6,
 * linux-desktop AbStats.kt): while a measured stream runs, a sample every 5 s and one summary at its end, as `[A/B android] …`
 * lines in the diagnostic log and in logcat (tag [TAG]); tools/perf/android-ab-report.sh lays two runs side by side. A metric
 * the stream cannot measure is left out of its lines (unavailable, never 0).
 */
object AbMetrics {
    const val ENGINE = "android"
    const val TAG = "DelosAB"

    /**
     * The metric names, in the report's order (the Linux names, plus the display's presentation, which Android reports per
     * frame with direct output). The fps metrics are better higher, all others lower.
     */
    val NAMES = listOf(
        "receivedFps", "decodedFps", "drawnFps", "onePercentLowFps", "decodeMs", "handOffMs", "frameWaitMs", "frameWaitP95Ms",
        "presentMs", "toPresentMs", "toPresentP95Ms", "renderMs", "lossPct", "jitterDropPct", "rttMs", "rttVarMs", "hostMs", "cpuPct",
    )

    fun higherIsBetter(name: String): Boolean = name.endsWith("Fps")

    /** `name=value` pairs in [NAMES]' order, one decimal (two for small values). */
    fun format(values: Map<String, Double>): String = NAMES.filter { it in values }.joinToString(" ") { "$it=${number(values.getValue(it))}" }

    fun number(value: Double): String = String.format(Locale.US, if (kotlin.math.abs(value) < 10) "%.2f" else "%.1f", value)

    /** The line as the log shows it. */
    fun line(text: String): String = "[A/B $ENGINE] $text" // l10n-ignore
}

/**
 * A session's samples and its summary line: the average of each metric over the samples and its worst sample (the lowest of an fps
 * metric, the highest of the others), the session's duration, and the drops and stalls the stream counted.
 */
class AbSummary {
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
 * The stream's per-second statistics windows gathered into a 5 s sample: each metric is the average of the windows that had it.
 * A window whose drawn rate fell below half the stream's frame rate is a stall.
 */
class AbWindows(var streamFps: Double, private val windowsPerSample: Int = 5) {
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
class ProcessCpu(private val statFile: File, private val ticksPerSecond: Long = 100) {
    private var lastTicks = -1L
    private var lastNanos = 0L

    /** The use since the last call; null on the first call or when the process is gone. */
    fun sample(nowNanos: Long = System.nanoTime()): Double? {
        val ticks = runCatching { parseTicks(statFile.readText()) }.getOrNull() ?: return null
        val previous = lastTicks
        val previousNanos = lastNanos
        lastTicks = ticks
        lastNanos = nowNanos
        return if (previous < 0) null else percent(previous, ticks, previousNanos, nowNanos, ticksPerSecond)
    }

    companion object {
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

/**
 * One measured stream's A/B log: [window] once per statistics window (about a second, from the decoder's input thread), [summary]
 * when the stream stops. [log] receives each complete line.
 */
class AbRecorder(streamFps: Double, private val cpu: ProcessCpu?, private val log: (String) -> Unit) {
    private val windows = AbWindows(streamFps)
    private val summary = AbSummary()
    private var startedNanos = 0L
    private var finished = false

    /** The stream's frame rate from the next window on, when it follows the one that arrives. On the windows' thread. */
    fun streamRate(fps: Double) { windows.streamFps = fps }

    /** The network figures of a window; a value that is not known is null. */
    class Network(val receivedFps: Double?, val lossPct: Double?, val rttMs: Int, val rttVarMs: Int, val hostMs: Double?)

    @Synchronized
    fun window(frames: AbFrames.Window, network: Network, onePercentLowFps: Float, nowNanos: Long = System.nanoTime()) {
        if (finished) return
        if (startedNanos == 0L) {
            startedNanos = nowNanos - frames.durationNs
            cpu?.sample(nowNanos)
        }
        val sample = windows.add(values(frames, network, onePercentLowFps)) ?: return
        val usage = cpu?.sample(nowNanos)
        val full = if (usage != null) sample + ("cpuPct" to usage) else sample
        summary.add(full)
        log(AbMetrics.line("sample " + AbMetrics.format(full)))
    }

    /** The summary line, once: [drops] are the stream's lost, skipped and unshown frames. Nothing when no window was recorded. */
    @Synchronized
    fun summary(drops: Long, nowNanos: Long = System.nanoTime()) {
        if (finished || startedNanos == 0L) return
        finished = true
        log(AbMetrics.line(summary.line((nowNanos - startedNanos) / 1e9, drops, windows.stalls)))
    }

    companion object {
        /** A window's metrics: only what was measured in it. */
        fun values(frames: AbFrames.Window, network: Network, onePercentLowFps: Float): Map<String, Double> {
            val values = LinkedHashMap<String, Double>()
            val seconds = frames.durationNs / 1e9
            network.receivedFps?.let { values["receivedFps"] = it }
            if (seconds > 0) {
                values["decodedFps"] = frames.decoded / seconds
                values["drawnFps"] = frames.released / seconds
            }
            if (onePercentLowFps >= 0f) values["onePercentLowFps"] = onePercentLowFps.toDouble()
            frames.decode?.let { values["decodeMs"] = it.avgMs.toDouble() }
            frames.handOff?.let { values["handOffMs"] = it.avgMs.toDouble() }
            frames.frameWait?.let {
                values["frameWaitMs"] = it.avgMs.toDouble()
                values["frameWaitP95Ms"] = it.p95Ms.toDouble()
            }
            frames.present?.let { values["presentMs"] = it.avgMs.toDouble() }
            frames.toPresent?.let {
                values["toPresentMs"] = it.avgMs.toDouble()
                values["toPresentP95Ms"] = it.p95Ms.toDouble()
            }
            network.lossPct?.let { values["lossPct"] = it }
            if (network.rttMs > 0) {
                values["rttMs"] = network.rttMs.toDouble()
                values["rttVarMs"] = network.rttVarMs.toDouble()
            }
            network.hostMs?.let { values["hostMs"] = it }
            return values
        }
    }
}
