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
         * Balanced: a newer frame takes the refresh of the one still waiting (the display shows only the newer), and at
         * most one new frame is shown per 80 % of a stream frame (the old Choreographer rule, so a 60 FPS stream on a
         * 120 Hz display keeps an even cadence). A frame that would come too early waits in the display for the refresh
         * the rule allows, not in the app; every other frame is due at once for the next refresh it can make. The rule
         * never holds two frames in a row: after a held frame the next one is shown at the first refresh it can make,
         * so a hold cannot settle into a steady extra refresh of delay (each frame would otherwise be one refresh
         * after the held one before it, and be held in turn).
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
    // The last NEWEST frame was held for a later refresh than the first it could make (the cadence rule)
    private boolean lastHeld;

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
        lastHeld = false;
    }

    /**
     * Places a frame released at {@code nowNs}. {@code minIntervalNs} is {@link Policy#NEWEST}'s smallest step between
     * two shown frames (0: none). Without a refresh grid yet the frame is released as the old modes did: due at once
     * for Balanced, timestamp 0 for the in-order modes.
     */
    synchronized void decide(long nowNs, Policy policy, long minIntervalNs, Decision out) {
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
            long target = next;
            boolean held = false;
            if (lastStillWaiting) {
                target = lastTargetNs;
                out.replaces = true;
                held = lastHeld;
            } else if (!lastHeld && lastTargetNs != 0 && minIntervalNs > 0 && next - lastTargetNs < minIntervalNs - GRID_JITTER_NS) {
                target = next + ceilDiv(lastTargetNs + minIntervalNs - GRID_JITTER_NS - next, period) * period;
                held = true;
            }
            lastHeld = held;
            lastTargetNs = target;
            out.targetNs = target;
            // The next refresh it can make: due at once, so the compositor's next latch takes it (and the newest wins). A
            // later refresh (the cadence rule): half a refresh before it, so it is neither shown earlier nor later.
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
