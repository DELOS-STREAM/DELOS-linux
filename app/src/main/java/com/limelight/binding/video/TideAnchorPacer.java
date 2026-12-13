package com.limelight.binding.video;

import java.util.Arrays;

/**
 * How many refreshes DELOS Tide's anchor waits (DELOS for Apple's TideAnchorPacer, FrameGeneration.swift, ported 1:1). The anchor
 * needs all of a new picture's GPU work (DELOS Pearl, Tide's luma, the pair's motion, the frame itself) before its refresh. A GPU
 * that slows its clock down (the iPad Pro M5 dropped to its floor after 13-20 s of every stream, Pearl 3.5 to 13.5 ms) then
 * shows every anchor a refresh late while the picture's own step is on time: 1-3-1-3 refreshes instead of 2-2. So the draw that
 * takes a picture only prepares the pair when that work would not end in time, and the anchor and every step follow as many
 * refreshes later ({@link Tide#delayAnchor}): the frames stay evenly spaced, the picture a little later, and only while the GPU
 * is that slow. A GPU that keeps up never waits, so nothing changes then.
 *
 * The work's time is measured per picture from its draw to the end of its anchor's GPU work, less the GPU's wait for the
 * anchor's own refresh when it waited; the 90th percentile of the last {@value #WINDOW} pictures plans the next one. A shorter
 * wait needs {@value #LOWERING_NS} ns more room than a longer one, so a time near the edge does not switch back and forth.
 * GL thread only; no allocation after construction.
 */
final class TideAnchorPacer {
    static final int WINDOW = 16;
    static final double FRACTION = 0.9;
    /** Room kept between the end of the work and the presentation, and the more a shorter wait needs. */
    static final long MARGIN_NS = 1_000_000L, LOWERING_NS = 2_000_000L;
    /** The longest wait asked for ({@link Tide#maximumAnchorDelay} may allow less). */
    static final int MAXIMUM_DELAY = 2;

    private final long[] ring = new long[WINDOW], sorted = new long[WINDOW];
    private int count, oldest;
    private int delay;
    // The picture prepared without its anchor: its number, when its draw took it and when its GPU work ended (-1: not yet)
    private long preparedPicture = -1, preparedTaken, preparedEnd = -1;
    // That picture's anchor, drawn on a later refresh, if its GPU work ended before the preparation's was reported
    private long anchorPicture = -1, anchorStart, anchorEnd;

    /** The work's time of the pictures so far (90th percentile, ns); -1 before the first one. */
    long neededNs() {
        if (count == 0) return -1;
        System.arraycopy(ring, 0, sorted, 0, count);
        Arrays.sort(sorted, 0, count);
        int rank = (int) Math.ceil(count * FRACTION) - 1;
        return sorted[Math.min(Math.max(rank, 0), count - 1)];
    }

    /** The current wait (refreshes). */
    int delay() { return delay; }

    /**
     * The refreshes the anchor of a picture taken now waits: the fewest after which the anchor's presentation, [leadNs] away at no
     * wait, leaves [MARGIN_NS] after the work's time. A negative lead (unknown) waits none.
     */
    int delay(long leadNs, long refreshNs) {
        final long time = neededNs();
        if (time < 0 || refreshNs <= 0 || leadNs < 0) return delay = 0;
        final int wanted = fewest(leadNs, refreshNs, time, MARGIN_NS);
        delay = wanted >= delay ? wanted : Math.max(wanted, Math.min(delay, fewest(leadNs, refreshNs, time, MARGIN_NS + LOWERING_NS)));
        return delay;
    }

    private static int fewest(long leadNs, long refreshNs, long time, long room) {
        int wait = 0;
        while (wait < MAXIMUM_DELAY && leadNs + wait * refreshNs < time + room) wait++;
        return wait;
    }

    /** A picture's draw drew its anchor itself: taken at [takenNs], its GPU work ended at [endNs]. */
    void anchorDrawn(long takenNs, long endNs) { add(endNs - takenNs); }

    /** A picture's draw at [takenNs] prepared it without its anchor ({@link Tide#delayAnchor}). */
    void preparing(long picture, long takenNs) {
        preparedPicture = picture;
        preparedTaken = takenNs;
        preparedEnd = -1;
        anchorPicture = -1;
    }

    /** The preparation's GPU work ended at [endNs]. */
    void prepared(long picture, long endNs) {
        if (preparedPicture != picture) return;
        preparedEnd = endNs;
        finish();
    }

    /** The waiting anchor's GPU work ran from [startNs] to [endNs]. */
    void anchorDrawn(long picture, long startNs, long endNs) {
        if (preparedPicture != picture) return;
        anchorPicture = picture;
        anchorStart = startNs;
        anchorEnd = endNs;
        finish();
    }

    private void finish() {
        if (preparedPicture < 0 || preparedEnd < 0 || anchorPicture != preparedPicture) return;
        // The GPU waited for the anchor's refresh after the preparation: that wait is not part of the work
        add(anchorEnd - Math.max(0L, anchorStart - preparedEnd) - preparedTaken);
        preparedPicture = anchorPicture = -1;
    }

    private void add(long ns) {
        if (count < WINDOW) ring[count++] = ns;
        else {
            ring[oldest] = ns;
            oldest = (oldest + 1) % WINDOW;
        }
    }
}
