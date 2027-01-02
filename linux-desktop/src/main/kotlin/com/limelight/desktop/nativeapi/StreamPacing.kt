// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.binding.video.LinuxPhaseLock
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The stream's frame pacing (the Frame pacing setting, [WindowPacingMode]), one implementation for whichever window presents the
 * stream: the DELOS window ([FfmpegVideoRenderer], drawn through [WindowFramePacer]) and the HDR stream window ([HdrFramePacer]). An
 * HDR stream therefore paces exactly as an SDR stream does. It keeps the newest decoded picture and, in a paced mode, the queue of
 * decoded pictures with the refresh each one targets ([PacedFrameQueue], [RefreshFramePacing], [NanoFramePacing], [LinuxPhaseLock]);
 * at each draw the window asks it which picture to show ([beginDraw]). Lowest latency draws each picture as it comes, one a refresh: the
 * compositor shows only the last of two pictures drawn for one refresh, so the second is held for the next one, as Android's Phase lock
 * holds a picture that comes after its refresh's (MediaCodecDecoderRenderer.java, holdPhaseLockOutput): one at most, a newer one replaces it.
 *
 * [T] is the window's picture and [idOf] its presentation number, rising by one per decoded picture. Thread-safe: the decoder
 * publishes from its thread, the window draws on its own.
 */
internal class StreamPacing<T : Any>(private val idOf: (T) -> Long) {
    private val lock = ReentrantLock()
    private val arrived = lock.newCondition()
    /** The rate a console's pictures really arrive at ([com.limelight.binding.video.ConsoleRate]), null: the configured one. */
    @Volatile var arrivalFps: (() -> Int?)? = null
    private var pacedFps = 0
    private var displayHz = 0
    private var lowestLatency = false
    private var refreshPacing: RefreshFramePacing? = null
    private var nanoPacing: NanoFramePacing? = null
    @Volatile private var phaseLock: LinuxPhaseLock? = null
    private var phaseDrawId = 0L
    private var phaseDrawStart = 0L
    private var phaseFollowUp = false
    @Volatile private var queue: PacedFrameQueue<T>? = null
    private var lastGridDraw = 0L
    private var lastGridPeriod = 0L
    @Volatile private var newest: T? = null
    @Volatile private var lastDrawn = -1L

    /** The mode the stream runs with, before its first picture; [slots] pictures can be held at once (two are being drawn or shown). */
    fun configure(mode: WindowPacingMode, refreshHz: Int, fps: Int, slots: Int) = lock.withLock {
        lowestLatency = mode == WindowPacingMode.LATENCY
        pacedFps = fps
        displayHz = refreshHz
        val now = System.nanoTime()
        val period = 1_000_000_000L / refreshHz
        when (mode) {
            WindowPacingMode.PHASE_LOCK -> phaseLock = LinuxPhaseLock()
            WindowPacingMode.FAST -> nanoPacing = NanoFramePacing(fps, refreshHz)
            WindowPacingMode.LATENCY -> Unit
            else -> refreshPacing = RefreshFramePacing(mode == WindowPacingMode.BALANCED, 1_000_000_000L / fps).apply {
                publish(now + period, now + period - SLACK_NANOS, period)
            }
        }
        queue = PacedFrameQueue(slots - 2)
    }

    /** Balanced's cadence and Fast V-Sync's clock follow the arriving rate (MediaCodecDecoderRenderer.java: streamRate). */
    private fun followArrival() {
        val fps = arrivalFps?.invoke() ?: return
        if (fps == pacedFps || fps <= 0) return
        pacedFps = fps
        refreshPacing?.frameIntervalNs = 1_000_000_000L / fps
        if (nanoPacing != null) nanoPacing = NanoFramePacing(fps, displayHz)
    }

    /** The stream's mode is set: pictures wait in a queue for their refresh, and the decoder writes only into slots none of them holds. */
    val paced: Boolean get() = queue != null

    /** Lowest latency: a display whose refreshes cannot be read gets every picture at once ([beginDraw] with no period). */
    val drawsAtOnce: Boolean get() = lowestLatency

    val usesPhaseLock: Boolean get() = phaseLock != null

    /** Phase lock: until when a draw may wait for a picture predicted for this refresh; 0 for no wait. */
    fun phaseWaitDeadlineNs(): Long = lock.withLock { phaseLock?.waitUntilNs ?: 0L }

    /** A paced mode's free slot among [count] from [first], starting at [preferred]; -1 when all are held; [preferred] when not paced. */
    fun writableSlot(first: Int, count: Int, preferred: Int): Int = lock.withLock {
        queue?.writableSlot(first, count, preferred) ?: preferred
    }

    /**
     * [picture], decoded at [now] with the stream's [ptsUs], in [slot] (null: a picture without a slot, never queued), is the newest; a
     * paced mode queues it for its refresh. False when the queue is full: the picture is dropped. A waiting [awaitFrame] wakes.
     */
    fun publish(picture: T, slot: Int?, now: Long, ptsUs: Long): Boolean = lock.withLock {
        val queue = queue
        if (queue != null && slot != null) {
            val phase = phaseLock
            phase?.onDecoded(now)
            followArrival()
            val target = when {
                phase != null || lowestLatency -> 0L
                refreshPacing != null -> checkNotNull(refreshPacing).target(now)
                else -> checkNotNull(nanoPacing).target(now, ptsUs)
            }
            if (!queue.enqueue(target, slot, picture, replacePending = nanoPacing != null || phase != null || lowestLatency)) {
                refreshPacing?.reject(checkNotNull(queue.lastTarget))
                return@withLock false
            }
        }
        newest = picture
        arrived.signalAll()
        true
    }

    /**
     * A draw begins at [now] for the refresh that shows at [present] (one [period] long): the picture it shows, null before the first.
     * The queued one whose refresh has come, else the last one again; in Lowest latency the newest, unless the refresh has its picture
     * already ([period] 0: the refreshes are not known, always the newest). [endDraw] follows.
     */
    fun beginDraw(now: Long, present: Long, period: Long): T? = lock.withLock {
        val queue = queue ?: return@withLock newest
        val phase = phaseLock
        if (phase != null) {
            val draw = phase.select(present, present - SLACK_NANOS, period, queue.nextTarget != null)
            val picture = queue.beginDraw(if (draw) Long.MAX_VALUE else Long.MIN_VALUE)
            phaseFollowUp = draw
            if (draw && !phase.forced && picture != null) {
                phaseDrawId = idOf(picture)
                phaseDrawStart = System.nanoTime()
            }
            return@withLock picture
        }
        if (lowestLatency && period <= 0L) return@withLock queue.beginDraw(Long.MAX_VALUE)
        refreshPacing?.publish(present, present - SLACK_NANOS, period)
        lastGridPeriod = period
        val fast = nanoPacing != null
        // A target within half a period of a refresh is that refresh (RefreshRelease.java:97: the measured grid jitters slightly)
        val limit = if (fast) now else if (present > lastGridDraw + period / 2) present + period / 2 else Long.MIN_VALUE
        val next = queue.nextTarget
        val picture = queue.beginDraw(limit)
        if (next != null && next <= limit) {
            if (fast) nanoPacing?.presented(next)
            else lastGridDraw = present
        }
        picture
    }

    /** The draw [beginDraw] began has ended (the picture it showed is marked with [drawn] first). */
    fun endDraw() = lock.withLock {
        queue?.endDraw()
        if (phaseDrawId != 0L) {
            if (lastDrawn == phaseDrawId) phaseLock?.onDrawn(System.nanoTime() - phaseDrawStart)
            phaseDrawId = 0L
        }
    }

    /** When the window must draw again for a picture still queued (System.nanoTime), null when none waits. */
    fun nextDraw(): Long? = lock.withLock {
        val pending = queue?.nextTarget
        phaseLock?.let { return@withLock if (pending != null || phaseFollowUp) it.nextRefreshNs + 1 else null }
        pending?.let { if (nanoPacing != null) it else drawFor(maxOf(it, lastGridDraw + lastGridPeriod), lastGridPeriod) }
    }

    /**
     * [picture] was drawn: the presentation number drawn before it, or null when it is not newer than that one (its draw does not
     * count again).
     */
    fun drawn(picture: T): Long? = lock.withLock {
        val previous = lastDrawn
        val id = idOf(picture)
        if (id <= previous) null else previous.also { lastDrawn = id }
    }

    /** A picture was drawn (a launch may open onto the stream). */
    val hasDrawn: Boolean get() = lastDrawn > 0

    /** A picture newer than the last drawn one is there. */
    val hasUndrawn: Boolean get() = newest.let { it != null && idOf(it) > lastDrawn }

    /** Waits until [hasUndrawn] or until [deadlineNanos] (System.nanoTime); returns [hasUndrawn]. */
    fun awaitFrame(deadlineNanos: Long): Boolean = lock.withLock {
        while (!hasUndrawn) {
            val left = deadlineNanos - System.nanoTime()
            if (left <= 0L) return@withLock false
            arrived.awaitNanos(left)
        }
        true
    }

    /**
     * The pictures are gone (new slots, a new ring of GPU slots, the video's end): the queue empties and the mode's timeline starts
     * again; [forgetNewest] also forgets the newest picture, so a draw shows none until the next one.
     */
    fun clear(forgetNewest: Boolean) = lock.withLock {
        queue?.clear()
        refreshPacing?.reset()
        phaseLock?.reset()
        if (forgetNewest) newest = null
    }

    companion object {
        /** Moonlight Qt's TIMER_SLACK_MS: how long before the vblank a pacer's wait for a frame ends. */
        const val SLACK_NANOS = 3_000_000L

        /** How late the window's timer may wake: Swing's rounds up to a millisecond, and its thread needs a moment. */
        private const val TIMER_NANOS = 1_500_000L

        /**
         * When the window draws a queued picture for the refresh at [target]: halfway between the refresh before it and its deadline
         * ([SLACK_NANOS] before it), on a fast display at least [TIMER_NANOS] before the deadline, so a timer that wakes a little late
         * still draws for that refresh. Android gives such a frame a time half a refresh before its target (RefreshRelease.java:125).
         * Drawn at the deadline itself, a late wake counted for the refresh after it and pushed the pictures behind it back.
         */
        internal fun drawFor(target: Long, period: Long): Long = target - maxOf(SLACK_NANOS + TIMER_NANOS, (period + SLACK_NANOS) / 2)
    }
}

/**
 * The draws of the window that presents the stream, paced as Moonlight Qt's Pacer paces them, for both windows ([WindowFramePacer]
 * drives the DELOS window's draws with it, [HdrFramePacer] the HDR stream window's). It knows the display's refreshes (the kernel's
 * vblank times, [DisplayVBlank]; a clock of one refresh where they cannot be read) and asks [pacing] at each draw which picture to show.
 * A draw without a new picture (the interface's animation) waits like Moonlight's pacer does at a vsync: for a decoded frame, or until
 * [StreamPacing.SLACK_NANOS] before the end of the refresh after the one the last draw began in, so an animation draws with the
 * video's frames while they come and once a refresh without them. Owned by the window's drawing thread.
 */
internal class PacedDraws<T : Any>(private val pacing: StreamPacing<T>) {
    private var vblank: DisplayVBlank? = null
    private var periodNanos = 0L
    private var clockAnchor = 0L
    private var lastStart = 0L

    /** The window draws the stream on a display of [refreshHz]: the clock of its refreshes, until their vblanks are read ([readVBlanks]). */
    fun clock(refreshHz: Int) {
        periodNanos = 1_000_000_000L / refreshHz
        clockAnchor = System.nanoTime()
    }

    /** The display's refreshes come from its vblanks from now on; whether they can be read. */
    fun readVBlanks(refreshHz: Int): Boolean {
        vblank = DisplayVBlank.start(refreshHz)
        return vblank != null
    }

    fun stop() {
        vblank?.stop()
        vblank = null
    }

    /**
     * Before a draw: one without a new picture waits for one, at most until the refresh's deadline, unless [due] (a generated frame
     * of DELOS Tide must make its refresh). Returns when the draw starts.
     */
    fun beforeDraw(due: Boolean = false): Long {
        val now = System.nanoTime()
        if (!due && !pacing.usesPhaseLock && !pacing.hasUndrawn && lastStart > 0L && periodNanos > 0L) {
            val clock = vblank
            val deadline = deadline(lastStart, periodNanos, StreamPacing.SLACK_NANOS) { if (clock != null && clock.alive) clock.nextAfter(it) else 0L }
            if (deadline > now) pacing.awaitFrame(deadline)
        }
        return System.nanoTime().also { lastStart = it }
    }

    /** The refresh the compositor shows a frame swapped at [swapped] in: the next vblank, else the next tick of the refresh clock. */
    fun presentAfter(swapped: Long): Long {
        val clock = vblank?.takeIf { it.alive }
        val period = clock?.periodNanos ?: periodNanos
        return clock?.nextAfter(swapped)?.takeIf { it > 0L }
            ?: (clockAnchor + (Math.floorDiv(swapped - clockAnchor, period) + 1) * period)
    }

    /** The picture this draw shows, null before the first; [drawn] follows once the draw is over. */
    fun picture(): T? {
        if (!pacing.paced) return pacing.beginDraw(0L, 0L, 0L)
        val now = System.nanoTime()
        val measured = vblank?.takeIf { it.alive }
        val period = measured?.periodNanos ?: periodNanos
        val cutoff = now + StreamPacing.SLACK_NANOS - 1
        val vblankPresent = measured?.nextAfter(cutoff)?.takeIf { it > 0 }
        // A clock that only guesses the refreshes' phase would hold pictures that never met
        if (vblankPresent == null && pacing.drawsAtOnce) return pacing.beginDraw(now, 0L, 0L)
        val present = vblankPresent
            ?: (clockAnchor + (Math.floorDiv(cutoff - clockAnchor, period) + 1) * period)
        val picture = pacing.beginDraw(now, present, period)
        if (!pacing.usesPhaseLock) return picture
        val waitUntil = pacing.phaseWaitDeadlineNs()
        if (waitUntil <= now) return picture
        // A predicted incoming frame can still make this refresh. Wait outside the pacing's lock so decoding can publish it
        pacing.awaitFrame(waitUntil)
        return pacing.beginDraw(System.nanoTime(), present, period)
    }

    /** The draw is over: when the window must draw again for a queued picture (System.nanoTime), null when none waits. */
    fun drawn(): Long? {
        if (!pacing.paced) return null
        pacing.endDraw()
        return pacing.nextDraw()
    }

    companion object {
        /**
         * When a draw without a new picture may start at the latest, after a draw started at [lastStart]: [slack] before the end of
         * the refresh after the one [lastStart] is in ([nextVBlankAfter], 0 when unknown), so a refresh with a draw gets no second
         * one; else one [period] after [lastStart].
         */
        fun deadline(lastStart: Long, period: Long, slack: Long, nextVBlankAfter: (Long) -> Long): Long {
            val vblank = nextVBlankAfter(lastStart)
            return if (vblank > 0L) vblank + period - slack else lastStart + period
        }
    }
}
