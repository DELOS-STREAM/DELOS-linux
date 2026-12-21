package com.limelight.binding.video;

/**
 * Render-time release for Balanced, Smoothest video and Balanced with FPS limit (DELOS-android #173), ported from the
 * Linux presentation (DELOS-linux #6: the newest decoded frame wins at each refresh, no frame waits behind another).
 * The renderer thread releases every decoded frame as soon as it leaves the codec, and nothing in the app waits for a
 * refresh. A frame that can still make the next refresh is due at once (timestamp now): SurfaceFlinger latches the
 * newest due buffer at its next latch and drops the older one (Moonlight's late latch, done by the compositor). Only a
 * frame that Balanced's cadence rule keeps for a later refresh gets a timestamp in the future; SurfaceFlinger shows a
 * buffer at the first refresh whose expected present time is not before its timestamp.
 *
 * <p>The Choreographer thread publishes the refresh grid ({@link #publish}); {@link #decide} picks the refresh of a
 * frame on the renderer thread. Methods are synchronized: the lock is held for a few assignments.
 */
final class RefreshRelease {
    /** How a frame is placed when an earlier one is still waiting for its refresh. */
    enum Policy {
        /**
         * Balanced: the frames keep the stream's cadence with one frame of slack (DELOS-android #324). Each frame is aimed
         * at the refresh nearest to one stream frame after the one before (60 FPS on 120 Hz: every second refresh; on
         * 144 Hz: two and three refreshes in turn), never before the first refresh it can make. A frame that comes a little
         * early waits in the display for its refresh, not in the app, so arrival jitter of up to a frame neither drops a
         * frame nor shows one twice; a late frame is shown at the first refresh it can make and the cadence goes on from
         * there. Only a frame more than one stream frame ahead of the first refresh it could make (frames came in a burst,
         * or the host's clock ran ahead of the display's) takes the refresh of the frame still waiting, which the display
         * then drops, so the delay never grows past one frame. 1.7.0's newest-wins release dropped a frame at every
         * jitter that put two frames before one latch (about 4 % of the frames at 60 FPS on 60 Hz with +-2 ms), which
         * showed as jitter in smooth camera pans.
         */
        NEWEST,
        /**
         * Smoothest video and Balanced with FPS limit: every frame is released with timestamp 0, which the display
         * never drops and shows in order, one per refresh. A backlog of frames that persisted for
         * {@link #BACKLOG_TRIM_NS} is cut by one frame: the newest is released with a real timestamp, so the display
         * drops the frame queued right before it (Moonlight Qt's pacer drops a queue that never fell back the same way).
         */
        IN_ORDER
    }

    /** How long every frame must have waited behind another before {@link Policy#IN_ORDER} drops one. */
    static final long BACKLOG_TRIM_NS = 500_000_000L;
    /** Timing noise between two refreshes of the published grid that the 80 % rule ignores. */
    static final long GRID_JITTER_NS = 250_000L;

    /** A decision, filled by {@link #decide}; owned by the caller so the hot path allocates nothing. */
    static final class Decision {
        /** The expected presentation of the refresh the frame is aimed at, 0 while the refresh grid is unknown. */
        long targetNs;
        /** The render timestamp for {@code releaseOutputBuffer}. */
        long timestampNs;
        /** The frame takes the refresh of a released frame that has not been shown yet (the display drops that one). */
        boolean replaces;
        /** {@link Policy#IN_ORDER}: frames queued in the display before this one when it was released. */
        int backlog;
    }

    // The refresh grid: one refresh's expected presentation and its latch deadline, and the period
    private long gridPresentNs, gridDeadlineNs, periodNs;
    // The refresh the last released frame was aimed at, 0 after a reset
    private long lastTargetNs;
    // Since when every released frame waited behind another (IN_ORDER), 0 when the last one did not
    private long backlogSinceNs;
    // NEWEST's cadence: the exact time one stream frame after the last frame's (not on the grid), 0 after a reset
    private long cadenceNs;

    /** Choreographer thread: a refresh expected at {@code presentNs}, buffers for it due by {@code deadlineNs}. */
    synchronized void publish(long presentNs, long deadlineNs, long refreshPeriodNs) {
        if (refreshPeriodNs <= 0) return;
        gridPresentNs = presentNs;
        gridDeadlineNs = Math.min(deadlineNs, presentNs);
        periodNs = refreshPeriodNs;
    }

    /** Flush, codec recovery or a new output surface: no released frame is waiting any more. */
    synchronized void reset() {
        lastTargetNs = 0;
        backlogSinceNs = 0;
        cadenceNs = 0;
    }

    /**
     * Places a frame released at {@code nowNs}. {@code frameIntervalNs} is one stream frame, {@link Policy#NEWEST}'s
     * cadence (0: unknown, the newest frame takes the next refresh). Without a refresh grid yet the frame is released as
     * the old modes did: due at once for Balanced, timestamp 0 for the in-order modes.
     */
    synchronized void decide(long nowNs, Policy policy, long frameIntervalNs, Decision out) {
        out.replaces = false;
        out.backlog = 0;
        final long period = periodNs;
        if (period <= 0) {
            out.targetNs = 0;
            out.timestampNs = policy == Policy.IN_ORDER ? 0 : nowNs;
            return;
        }
        // The first refresh whose latch deadline is still ahead
        final long next = gridPresentNs + ceilDiv(nowNs - gridDeadlineNs, period) * period;
        // A target within half a period of a refresh is that refresh (the published grid jitters slightly)
        final boolean lastStillWaiting = lastTargetNs != 0 && lastTargetNs > next - period / 2;
        if (policy == Policy.NEWEST) {
            long target;
            if (lastTargetNs == 0 || frameIntervalNs <= 0) {
                target = lastStillWaiting ? lastTargetNs : next;
            } else {
                // The refresh nearest one stream frame after the last frame
                final long cadence = cadenceNs + frameIntervalNs;
                final long slot = gridPresentNs + Math.floorDiv(cadence - gridPresentNs + period / 2, period) * period;
                if (slot < next) {
                    // Late: the first refresh it can make
                    target = next;
                } else if (slot - next > frameIntervalNs + period / 2) {
                    // More than a frame ahead of the first refresh it could make: it takes the waiting frame's refresh
                    target = lastStillWaiting ? lastTargetNs : next;
                } else {
                    target = slot;
                }
            }
            // The cadence goes on from the refresh the frame got, or from its exact time when it got the refresh nearest it
            cadenceNs = lastTargetNs != 0 && frameIntervalNs > 0 && Math.abs(target - (cadenceNs + frameIntervalNs)) <= period / 2
                    ? cadenceNs + frameIntervalNs : target;
            out.replaces = lastStillWaiting && target == lastTargetNs;
            lastTargetNs = target;
            out.targetNs = target;
            // The next refresh it can make: due at once, so the compositor's next latch takes it (and the newest wins). A
            // later refresh (its cadence): half a refresh before it, so it is neither shown earlier nor later.
            out.timestampNs = target > next + period / 2 ? PhaseLockDriver.releaseTimestampNs(target, period) : nowNs;
            return;
        }
        long target = lastStillWaiting ? lastTargetNs + period : next;
        int backlog = (int) ((target - next + period / 2) / period);
        if (backlog <= 0) {
            backlogSinceNs = 0;
        } else if (backlogSinceNs == 0) {
            backlogSinceNs = nowNs;
        }
        out.backlog = backlog;
        if (backlog > 0 && nowNs - backlogSinceNs >= BACKLOG_TRIM_NS) {
            // Due at once: the display drops the frame queued right before this one, which takes its refresh
            target = lastTargetNs;
            out.replaces = true;
            out.timestampNs = nowNs;
            backlogSinceNs = 0;
        } else {
            out.timestampNs = 0;
        }
        lastTargetNs = target;
        out.targetNs = target;
    }

    private static long ceilDiv(long value, long divisor) {
        return -Math.floorDiv(-value, divisor);
    }
}
