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
    /** When the newest picture was decoded (System.nanoTime). */
    @Volatile var newestAt = 0L
        private set
    @Volatile private var lastDrawn = -1L

    /** The presentation number of the last drawn picture, -1 before the first. */
    val lastDrawnId: Long get() = lastDrawn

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

    /** Fast V-Sync and Phase lock time each picture within its refresh, so a draw may come before the picture of its refresh is due. */
    val timesWithinRefresh: Boolean get() = nanoPacing != null || phaseLock != null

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
        newestAt = now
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
    val hasUndrawn: Boolean get() = newestId > lastDrawn

    /** The newest picture's presentation number, -1 before the first. */
    val newestId: Long get() = newest?.let(idOf) ?: -1L

    /** Waits until [hasUndrawn] or until [deadlineNanos] (System.nanoTime); returns [hasUndrawn]. */
    fun awaitFrame(deadlineNanos: Long): Boolean = awaitNewer(lastDrawn, deadlineNanos)

    /** Waits until a picture newer than number [id] is there or until [deadlineNanos] (System.nanoTime); returns whether it is. */
    fun awaitNewer(id: Long, deadlineNanos: Long): Boolean = lock.withLock {
        while (newestId <= id) {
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

        private const val LATCH_NANOS = 6_000_000L

        /**
         * How long before a refresh its draw must have begun, two thirds of a short [period]: gamescope took a swap that ended 4.5 ms before
         * the refresh, often none later (Steam Deck at 60 and 90 Hz), and a draw takes 1.5 ms.
         */
        internal fun latch(period: Long): Long = (period * 2 / 3).coerceIn(SLACK_NANOS, LATCH_NANOS)

        /** How late the window's timer may wake: Swing's rounds up to a millisecond, and its thread needs a moment. */
        private const val TIMER_NANOS = 1_500_000L

        /**
         * When the window draws a queued picture for the refresh at [target]: halfway between the refresh before it and its deadline
         * ([latch] before it), on a fast display at least [TIMER_NANOS] before the deadline, so a timer that wakes a little late
         * still draws for that refresh. Android gives such a frame a time half a refresh before its target (RefreshRelease.java:125).
         * Drawn at the deadline itself, a late wake counted for the refresh after it and pushed the pictures behind it back.
         */
        internal fun drawFor(target: Long, period: Long): Long = target - maxOf(latch(period) + TIMER_NANOS, (period + latch(period)) / 2)
    }
}

/**
 * The draws of the window that presents the stream, for both windows ([WindowFramePacer] drives the DELOS window's draws with it,
 * [HdrFramePacer] the HDR stream window's). It knows the display's refreshes (the kernel's vblank times, [DisplayVBlank]; a clock of one
 * refresh where they cannot be read) and asks [pacing] at each draw which picture to show.
 *
 * A refresh gets one draw, whoever asks for more (a picture that came early, the mouse, the statistics, an animation): the compositor
 * shows only the last of them, and the window's swap waits once its buffers are used up, which then delays the next picture. A draw
 * without a new picture waits for one like Moonlight's pacer at a vsync, until shortly before the next refresh ([latch]), so an
 * animation draws with the video's pictures while they come and once a refresh without them. Owned by the window's drawing thread;
 * [now] and [await] (until a picture newer than a number is there, or a time) are the real clock outside tests.
 */
internal class PacedDraws<T : Any>(
    private val pacing: StreamPacing<T>,
    private val now: () -> Long = System::nanoTime,
    private val await: (newerThan: Long, until: Long) -> Unit = { id, until -> pacing.awaitNewer(id, until) },
) {
    private var vblank: DisplayRefreshes? = null
    private var periodNanos = 0L
    private var clockAnchor = 0L
    private var lastStart = 0L
    /** The refresh the draw in progress, or else the last one, is for; 0 while the refreshes are not measured. */
    private var refresh = 0L
    /** The last drawn picture's number when that draw began. */
    private var drawnBefore = -1L
    /** Since when every picture waited for its turn, 0 when the last one did not. */
    private var lateSince = 0L

    /** The window draws the stream on a display of [refreshHz]: the clock of its refreshes, until their vblanks are read ([readVBlanks]). */
    fun clock(refreshHz: Int) {
        periodNanos = 1_000_000_000L / refreshHz
        clockAnchor = now()
    }

    /** The display's refreshes come from its vblanks from now on; whether they can be read. */
    fun readVBlanks(source: DisplayRefreshes?): Boolean {
        vblank = source
        return source != null
    }

    fun stop() {
        vblank?.stop()
        vblank = null
    }

    /**
     * Before a draw: waits for its turn, unless [due] (a generated frame of DELOS Tide must make its refresh). Returns when the draw
     * starts.
     */
    fun beforeDraw(due: Boolean = false): Long {
        val measured = vblank?.takeIf { it.alive }
        val waitedFor = when {
            due || lastStart == 0L -> 0L
            measured != null && refresh > 0L -> awaitTurn(refresh, measured.periodNanos)
            else -> {
                if (!pacing.usesPhaseLock && !pacing.hasUndrawn) await(pacing.lastDrawnId, lastStart + periodNanos)
                0L
            }
        }
        val start = now()
        lastStart = start
        drawnBefore = pacing.lastDrawnId
        // A wait that ended at a refresh's deadline wakes a little after it and is still for that refresh
        refresh = if (waitedFor > 0L) waitedFor else measured?.let { it.nextAfter(start + latch(it.periodNanos) - 1) } ?: 0L
        return start
    }

    /**
     * Waits until the refresh at [taken], which has its draw, is over, and without a new picture on for one. Returns the refresh after it
     * when no picture came until its deadline, else 0: the draw is for the refresh it can still make.
     */
    private fun awaitTurn(taken: Long, period: Long): Long {
        // Phase lock's refresh ends at its latch ([LinuxPhaseLock.nextRefreshNs])
        val over = if (pacing.usesPhaseLock) taken - StreamPacing.SLACK_NANOS else taken
        if (pacing.timesWithinRefresh && pacing.lastDrawnId == drawnBefore) {
            // The refresh has no new picture yet: one that came since its draw is asked for at once, a waiting one when it is due
            if (!pacing.hasUndrawn || pacing.newestAt < lastStart) await(pacing.newestId, minOf(over, pacing.nextDraw() ?: over))
            if (pacing.hasUndrawn && now() < over) return 0L
        } else await(Long.MAX_VALUE, over)
        if (pacing.usesPhaseLock) return 0L
        val deadline = taken + period - latch(period)
        val newerThan = when {
            !pacing.hasUndrawn -> pacing.lastDrawnId
            // After a stall each picture waits for the one before it, one refresh late for good: after a while, its successor replaces it
            trimsBacklog(taken, period) -> pacing.newestId
            else -> return 0L
        }
        if (now() >= deadline) return 0L
        await(newerThan, deadline)
        return if (pacing.newestId > newerThan) 0L else taken + period
    }

    /** Phase lock has its own deadline ([LinuxPhaseLock]). */
    private fun latch(period: Long): Long = if (pacing.usesPhaseLock) StreamPacing.SLACK_NANOS else StreamPacing.latch(period)

    /** Lowest latency: whether the pictures have come early enough for the refresh before theirs ([taken]) for [BACKLOG_NANOS] now. */
    private fun trimsBacklog(taken: Long, period: Long): Boolean {
        if (!pacing.drawsAtOnce || taken - pacing.newestAt < latch(period) + StreamPacing.SLACK_NANOS) {
            lateSince = 0L
            return false
        }
        val time = now()
        if (lateSince == 0L) lateSince = time
        if (time - lateSince < BACKLOG_NANOS) return false
        lateSince = 0L
        return true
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
        val time = now()
        // A clock that only guesses the refreshes' phase would hold pictures that never met
        if (refresh == 0L && pacing.drawsAtOnce) return pacing.beginDraw(time, 0L, 0L)
        val period = vblank?.takeIf { it.alive }?.periodNanos ?: periodNanos
        val present = if (refresh > 0L) refresh else
            clockAnchor + (Math.floorDiv(time + StreamPacing.SLACK_NANOS - 1 - clockAnchor, period) + 1) * period
        val picture = pacing.beginDraw(time, present, period)
        if (!pacing.usesPhaseLock) return picture
        val waitUntil = pacing.phaseWaitDeadlineNs()
        if (waitUntil <= time) return picture
        // A predicted incoming frame can still make this refresh. Wait outside the pacing's lock so decoding can publish it
        pacing.awaitFrame(waitUntil)
        return pacing.beginDraw(now(), present, period)
    }

    /** The draw is over: when the window must draw again for a queued picture (System.nanoTime), null when none waits. */
    fun drawn(): Long? {
        if (!pacing.paced) return null
        pacing.endDraw()
        return pacing.nextDraw()
    }

    private companion object {
        /** As long as the ordered modes keep a backlog ([RefreshFramePacing]). */
        const val BACKLOG_NANOS = 500_000_000L
    }
}
