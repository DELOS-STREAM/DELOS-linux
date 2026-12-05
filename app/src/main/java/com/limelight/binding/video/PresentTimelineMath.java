package com.limelight.binding.video;

/** The vsync deadlines and expected presentations PresentTimeline keeps, oldest first; separate so it can be tested. */
final class PresentTimelineMath {
    private static final int RING = 64;
    private final long[] deadlines = new long[RING], presents = new long[RING];
    private int head, count;

    synchronized void record(long deadlineNs, long presentNs) {
        if (count > 0 && deadlineNs <= deadlines[(head + count - 1) % RING]) return;
        if (count == RING) {
            head = (head + 1) % RING;
            count--;
        }
        int tail = (head + count) % RING;
        deadlines[tail] = deadlineNs;
        presents[tail] = presentNs;
        count++;
    }

    /** The expected presentation of a frame handed to the display at {@code handedNs}; -1 when no recorded vsync covers it. */
    synchronized long estimate(long handedNs) {
        for (int i = 0; i < count; i++) {
            int slot = (head + i) % RING;
            // Before the oldest recorded deadline an earlier, forgotten vsync may have taken it
            if (deadlines[slot] >= handedNs) return i == 0 ? -1 : presents[slot];
        }
        return -1;
    }

}
