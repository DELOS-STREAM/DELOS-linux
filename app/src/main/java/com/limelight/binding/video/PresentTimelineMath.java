package com.limelight.binding.video;

/** The vsync deadlines and expected presentations PresentTimeline keeps, oldest first; separate so it can be tested. */
final class PresentTimelineMath {
    // The render callbacks come in batches: two seconds at 120 Hz, or the older frames of one find no vsync
    private static final int RING = 256;
    // How many vsyncs past the newest recorded one are still told from its rhythm
    private static final int MAX_AHEAD = 8;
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

    /** The expected presentation of a frame handed to the display at {@code handedNs}; -1 when no vsync is known for it. */
    synchronized long estimate(long handedNs) {
        for (int i = 0; i < count; i++) {
            int slot = (head + i) % RING;
            // Before the oldest recorded deadline an earlier, forgotten vsync may have taken it
            if (deadlines[slot] >= handedNs) return i == 0 ? -1 : presents[slot];
        }
        // Handed over after the newest recorded vsync: its callback has not come yet
        if (count < 2) return -1;
        int last = (head + count - 1) % RING;
        long period = deadlines[last] - deadlines[(last + RING - 1) % RING];
        long ahead = (handedNs - deadlines[last] + period - 1) / period;
        return ahead <= MAX_AHEAD ? presents[last] + ahead * period : -1;
    }

}
