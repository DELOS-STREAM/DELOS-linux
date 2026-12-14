package com.limelight.binding.video;

/**
 * The client time of the total latency (#191) at the DELOS output stage, per frame over one statistics window: from the moment
 * the frame was complete (its last packet in: delos-common-c's enqueue time, or a PlayStation frame's completion) until DELOS
 * handed its finished picture to the display, the stage's present or swap call returning. Moonlight's way: no display or
 * compositor wait is added. Recording allocates nothing; any thread.
 */
final class ClientTime {
    // A longer way is a clock mix-up or a frame matched to the wrong completion, not a client time
    static final long MAX_NS = 1_000_000_000L;
    private long sumNs;
    private int count;

    /** A frame complete at {@code completeNs} was handed to the display at {@code handedNs} (System.nanoTime); 0: complete time unknown. */
    synchronized void record(long completeNs, long handedNs) {
        if (completeNs <= 0) return;
        final long ns = handedNs - completeNs;
        if (ns < 0 || ns >= MAX_NS) return;
        sumNs += ns;
        count++;
    }

    /** The window's average in milliseconds, -1 when no frame was measured; a new window starts. */
    synchronized float takeAverageMs() {
        final float average = count > 0 ? sumNs / (float) count / 1e6f : -1f;
        sumNs = 0;
        count = 0;
        return average;
    }
}
