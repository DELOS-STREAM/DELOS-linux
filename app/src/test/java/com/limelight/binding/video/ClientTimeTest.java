package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ClientTimeTest {
    private static final long MS = 1_000_000L;

    @Test public void theWindowAveragesEachFrameFromCompleteToHandOver() {
        ClientTime time = new ClientTime();
        time.record(10 * MS, 16 * MS);
        time.record(20 * MS, 30 * MS);
        // Unknown complete time, a hand-over before completion and a second-long gap are no client time
        time.record(0, 40 * MS);
        time.record(50 * MS, 49 * MS);
        time.record(60 * MS, 60 * MS + ClientTime.MAX_NS);
        assertEquals(8f, time.takeAverageMs(), 1e-4f);
        // The next window starts empty: unmeasured, not 0
        assertEquals(-1f, time.takeAverageMs(), 0f);
    }
}
