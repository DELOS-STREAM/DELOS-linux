package com.limelight.binding.video;

/**
 * The complete times of the decoded frames released to the DELOS output stage, by the timestamp their SurfaceTexture frame
 * carries there: the render timestamp they were released with, or their presentation time in nanoseconds when released without
 * one. A frame's presentation time is its decode unit's complete time on System.nanoTime's clock (submitDecodeUnit), so that is
 * its complete time. The stage looks a drawn frame up to start its client time (#191). The renderer thread writes, the stage's
 * GL thread reads; nothing is allocated.
 */
final class ReleasedFrames {
    // Each release records two keys; the stage draws a frame within a few releases
    private static final int TRACKED = 32;
    private final long[] timestamps = new long[TRACKED];
    private final long[] completes = new long[TRACKED];
    private int next;

    /** The frame of presentation time {@code ptsUs} was released with render timestamp {@code timestampNs} (0: none). */
    synchronized void released(long ptsUs, long timestampNs) {
        final long completeNs = ptsUs * 1000L;
        if (completeNs <= 0) return;
        if (timestampNs > 0 && timestampNs != completeNs) put(timestampNs, completeNs);
        put(completeNs, completeNs);
    }

    private void put(long timestampNs, long completeNs) {
        timestamps[next] = timestampNs;
        completes[next] = completeNs;
        next = (next + 1) % TRACKED;
    }

    /** The complete time of the frame the stage drew with SurfaceTexture timestamp {@code timestampNs}, 0 when not known. */
    synchronized long completeNs(long timestampNs) {
        if (timestampNs <= 0) return 0;
        // Newest first: a render timestamp reused by a later release (two frames aimed at one refresh) is the later frame's
        for (int i = 1; i <= TRACKED; i++) {
            final int slot = (next - i + TRACKED) % TRACKED;
            if (timestamps[slot] == timestampNs) return completes[slot];
        }
        return 0;
    }
}
