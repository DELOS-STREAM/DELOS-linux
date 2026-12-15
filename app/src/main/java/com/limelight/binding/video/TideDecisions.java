package com.limelight.binding.video;

import java.nio.ByteBuffer;

/** CPU decisions shared by the renderer and deterministic JVM tests; no GL context or native library. */
final class TideDecisions {
    static final int CELLS_X = 64, CELLS_Y = 36;
    static final int MOVING_PAIR_CELLS = 60;
    private static final int CHANGED_LEVEL = 24, MAX_CHANGED_CELLS = CELLS_X * CELLS_Y / 200, REFINE_PERCENT = 35;
    private static final int MAX_GAP_INTERVALS = 3;

    static final class Difference {
        /** The cells that changed, the summed mean difference, and the largest cell's largest sample difference x 8 x 255. */
        int changed, error, largest;

        void read(ByteBuffer pixels) {
            changed = error = largest = 0;
            for (int i = 0; i < CELLS_X * CELLS_Y; i++) {
                int most = pixels.get(i * 4) & 0xFF;
                if (most > CHANGED_LEVEL) changed++;
                largest = Math.max(largest, most);
                error += pixels.get(i * 4 + 1) & 0xFF;
            }
        }

        /** Whether no sample moved by {@code limit} (0..1/8 of a code value range) or more. */
        boolean below(float limit) { return largest < limit * 8f * 255f; }
    }

    static boolean refinement(int changed, boolean lastWasRepeat, int lastPictureCells) {
        return !lastWasRepeat && changed > MAX_CHANGED_CELLS && lastPictureCells >= MOVING_PAIR_CELLS
                && changed * 100 < lastPictureCells * REFINE_PERCENT;
    }

    static boolean repeated(int changed, boolean refinement) {
        return changed <= MAX_CHANGED_CELLS || refinement;
    }

    /**
     * Shortens a pair's steps when its picture difference fell to under half of the previous pair's: motion that is stopping
     * (#172, S4). The difference follows texture as much as speed, so camera motion with a varying speed (stick, mouse) kept
     * crossing the earlier 70 % mark and its steps fell short, a snap at the game's rate. From the full way at half the previous
     * difference down to 60 % of the way when the picture stops changing.
     */
    static float damping(int error, int previousError) {
        return previousError > 0 && error * 2 < previousError ? .6f + .8f * error / previousError : 1f;
    }

    static boolean validPair(int frames, long interval, long period, long previousInterval) {
        return frames > 0 && interval > 0 && period > 0 && (previousInterval == 0 || interval <= previousInterval * MAX_GAP_INTERVALS);
    }

    /**
     * The game interval that plans the steps (#171): the smoothed one updated with the newest pair's [interval]. A 30 fps game
     * misses its frame now and then (a picture one stream frame late, 50 ms instead of 33 in a 60 fps stream, about once a second
     * in a PS5 capture), and arrival jitter is large against a 60 fps interval. An interval more than a quarter off the smoothed
     * one is such a late or early picture and is left out, so it does not plan the next game frames for 5 refreshes instead of 4
     * (uneven steps and gaps). Two such intervals in a row on the same side that agree with each other ([previousInterval], the
     * pair before) are the game's new rate (30 to 60, after a menu, the first pairs): the plan follows them at once.
     */
    static long smoothInterval(long smoothed, long interval, long previousInterval) {
        if (smoothed == 0) return interval;
        final int side = side(interval, smoothed);
        if (side == 0) return (smoothed * 3 + interval) / 4;
        return previousInterval > 0 && side(previousInterval, smoothed) == side && side(interval, previousInterval) == 0 ? interval : smoothed;
    }

    /** -1, 0 or 1: [interval] more than a quarter shorter than [reference], within a quarter of it, more than a quarter longer. */
    private static int side(long interval, long reference) {
        return interval * 4 > reference * 5 ? 1 : interval * 4 < reference * 3 ? -1 : 0;
    }

    /**
     * Refreshes a game frame spans: the interval over the refresh period, rounded down unless it is within a quarter of the next
     * whole count. A 60 fps game on a 90 Hz panel spans 1.5 refreshes: rounded to 2, every pair planned a step the next picture
     * always cut (Steam Deck, 2026-12-13: 503 late steps in 600 refreshes), so it is 1 and shows no generated frames. 60 fps on
     * 120 Hz, 30 fps on 90 or 120 Hz and 24 fps on 120 Hz keep their whole counts; 60 fps on 144 Hz (2.4) and 48 fps on 120 Hz
     * (2.5) are 2.
     */
    static int refreshes(long interval, long period) {
        return Math.max(1, (int) Math.floor(interval / (double) period + 0.25));
    }

    /**
     * Frames per game frame: the multiplier, capped by the refreshes the game frame spans, and lowered to the largest count that
     * spreads evenly over them when there is one above 1 (#172, S2): 3x of a 30 fps game on a 120 Hz panel would show its
     * frames at refreshes 0, 1, 3, a hold and a double jump every game frame, so it shows 2x (0, 2) instead.
     */
    static int steps(int refreshes, int multiplier) {
        int most = Math.min(refreshes, multiplier);
        for (int even = most; even > 1; even--) if (refreshes % even == 0) return even;
        return most;
    }

    static int offset(int nextStep, int refreshes, int steps) {
        return Math.round(nextStep * refreshes / (float) steps);
    }

    /**
     * The most refreshes an anchor may wait ([TideAnchorPacer]): the picture's own step then falls on the refresh the next picture
     * is due at (a 30 fps game at 2× on 120 Hz: 2). None when every refresh shows a step (60 fps at 2× or 30 fps at 4× on
     * 120 Hz): the next picture's refresh would have to draw the last step too, so a picture a refresh early cut that step and
     * one a refresh late left a refresh with nothing new (DELOS for Apple's iPad at 60 fps, 2026-12-13: shown 57-82 of 120).
     */
    static int maximumAnchorDelay(int refreshes, int steps) {
        if (refreshes <= steps) return 0;
        return Math.max(0, refreshes - offset(steps - 1, refreshes, steps));
    }

    /** The first frame-callback vsync at or after [nowNs] on the grid of [callbackVsyncNs], one per [periodNs]. */
    static long nextVsyncNs(long nowNs, long callbackVsyncNs, long periodNs) {
        return callbackVsyncNs + Math.max(0L, (nowNs - callbackVsyncNs + periodNs - 1) / periodNs) * periodNs;
    }

    /**
     * HDR without phase lock: the display refresh a new interpolated picture is planned for. [earliestNs] is the first refresh it can
     * reach, [slotNs] its slot on the game's grid (the previous picture's planned refresh plus its plan's refreshes; 0: none). A
     * picture that can make its slot, or is early by up to one and a half refreshes (network jitter), is held to it; a much earlier
     * one starts a new grid (the game's rate changed); a late one takes the first refresh of the grid it reaches, half a refresh of
     * slack included, which moves the grid that far, so the following pictures arrive in time for it.
     */
    static long pictureRefreshNs(long earliestNs, long slotNs, long periodNs) {
        if (slotNs <= 0 || earliestNs < slotNs - periodNs * 3 / 2) return earliestNs;
        if (earliestNs <= slotNs + periodNs / 2) return slotNs;
        return slotNs + (earliestNs - slotNs - periodNs / 2 + periodNs - 1) / periodNs * periodNs;
    }

    /**
     * HDR without a planned display time: the slot a new picture is held for (0: present it now). [asapNs] is when it would show if
     * presented now, [slotNs] its slot on the game's grid. One that would show half a refresh to one and a half early waits for the
     * slot. With interpolation at a plan that shows a frame on every refresh ([refreshes] == [steps], 60 fps at 2x on 120 Hz) a
     * late one is held one refresh more to move the grid (#171); on a plan with free refreshes between the frames (30 fps at 2x)
     * that extra refresh only made a 3-refresh gap, so a late picture goes out at once there.
     */
    static long heldSlotNs(long asapNs, long slotNs, long periodNs, boolean interpolates, int refreshes, int steps) {
        if (asapNs < slotNs - periodNs / 2 && asapNs >= slotNs - periodNs * 3 / 2) return slotNs;
        if (interpolates && refreshes == steps && asapNs >= slotNs + periodNs / 2 && asapNs < slotNs + periodNs * 3 / 2) {
            return asapNs + periodNs;
        }
        return 0L;
    }

    /** The wait a picture's anchor gets for [delay] asked: none without interpolation, at most [maximumAnchorDelay]. */
    static int anchorDelay(int delay, boolean interpolates, int refreshes, int steps) {
        return interpolates ? Math.min(Math.max(delay, 0), maximumAnchorDelay(refreshes, steps)) : 0;
    }
}
