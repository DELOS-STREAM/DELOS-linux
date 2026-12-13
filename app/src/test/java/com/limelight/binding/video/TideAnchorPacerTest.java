package com.limelight.binding.video;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** DELOS Tide's waiting anchor (DELOS for Apple's FrameGenerationTests, "The waiting anchor", ported). */
public class TideAnchorPacerTest {
    private static final long MS = 1_000_000L;
    private static final long REFRESH = 1_000_000_000L / 120;

    /** The step offsets of a pair (refresh after the picture's display), the anchor first, for a wait asked of [delay]. */
    private static int[] offsets(int refreshes, int steps, int delay) {
        int given = TideDecisions.anchorDelay(delay, true, refreshes, steps);
        // Without a wait the anchor takes the picture's own refresh (0) and the steps follow from 1; with one it is step 0
        int[] out = new int[steps];
        for (int step = 0; step < steps; step++) out[step] = TideDecisions.offset(step, refreshes, steps) + given;
        return out;
    }

    @Test public void aWaitingAnchorMovesEveryStepByItsDelayAndAFastGpuChangesNothing() {
        // 30 fps at 2× on 120 Hz: the anchor on the picture's refresh, the picture two later
        assertEquals(2, TideDecisions.maximumAnchorDelay(4, 2));
        assertArrayEquals(new int[] {0, 2}, offsets(4, 2, 0));
        // A refresh's wait: the anchor a refresh later, the picture still two refreshes after it
        assertArrayEquals(new int[] {1, 3}, offsets(4, 2, 1));
        // Without interpolation there is no anchor to wait
        assertEquals(0, TideDecisions.anchorDelay(2, false, 4, 2));
    }

    @Test public void theAnchorWaitsAtMostUntilTheNextPicturesRefresh() {
        assertEquals(2, TideDecisions.anchorDelay(5, true, 4, 2));
        assertArrayEquals(new int[] {2, 4}, offsets(4, 2, 5));
        assertEquals(0, TideDecisions.anchorDelay(-1, true, 4, 2));
    }

    /** A plan with a step at every refresh never waits: 30 fps at 4× and 60 fps at 2× on 120 Hz keep their offsets. */
    @Test public void aPlanWithAStepAtEveryRefreshNeverWaits() {
        assertEquals(0, TideDecisions.maximumAnchorDelay(4, 4));
        assertEquals(0, TideDecisions.anchorDelay(2, true, 4, 4));
        assertArrayEquals(new int[] {0, 1, 2, 3}, offsets(4, 4, 2));
        assertEquals(0, TideDecisions.maximumAnchorDelay(2, 2));
        assertArrayEquals(new int[] {0, 1}, offsets(2, 2, 1));
    }

    /**
     * The iPad at its lowest clock: about 24 ms of work against a 16.7 ms lead waits two refreshes (one would leave too little
     * room); a fast GPU waits none; coming back from a wait needs 2 ms more room.
     */
    @Test public void theAnchorWaitsForTheWorkTimeOfThePicturesBefore() {
        TideAnchorPacer pacer = new TideAnchorPacer();
        long lead = 2 * REFRESH;
        assertEquals(0, pacer.delay(lead, REFRESH));
        for (int i = 0; i < TideAnchorPacer.WINDOW; i++) pacer.anchorDrawn(0, 24_500_000L);
        assertEquals(2, pacer.delay(lead, REFRESH));
        for (int i = 0; i < TideAnchorPacer.WINDOW; i++) pacer.anchorDrawn(0, 20 * MS);
        assertEquals(1, pacer.delay(lead, REFRESH));
        // 15 ms leaves 1.7 ms: enough to wait no longer from nothing, not to come back from a wait
        for (int i = 0; i < TideAnchorPacer.WINDOW; i++) pacer.anchorDrawn(0, 15 * MS);
        assertEquals(1, pacer.delay(lead, REFRESH));
        for (int i = 0; i < TideAnchorPacer.WINDOW; i++) pacer.anchorDrawn(0, 8 * MS);
        assertEquals(0, pacer.delay(lead, REFRESH));
        for (int i = 0; i < TideAnchorPacer.WINDOW; i++) pacer.anchorDrawn(0, 15 * MS);
        assertEquals(0, pacer.delay(lead, REFRESH));
        // An unknown lead waits none
        assertEquals(0, pacer.delay(-1, REFRESH));
    }

    /** One slow picture in sixteen is under the 90th percentile: no wait for a single hitch. */
    @Test public void aSingleSlowPictureDoesNotMakeTheAnchorWait() {
        TideAnchorPacer pacer = new TideAnchorPacer();
        for (int i = 0; i < TideAnchorPacer.WINDOW - 1; i++) pacer.anchorDrawn(0, 4 * MS);
        pacer.anchorDrawn(0, 30 * MS);
        assertEquals(0, pacer.delay(2 * REFRESH, REFRESH));
    }

    /**
     * A prepared picture's work ends with its anchor, less the GPU's wait for the anchor's refresh, in either order of the two
     * reports; another picture's report does not count.
     */
    @Test public void aPreparedPicturesWorkEndsWithItsAnchorLessTheWaitForItsRefresh() {
        TideAnchorPacer pacer = new TideAnchorPacer();
        pacer.preparing(5, 1000 * MS);
        pacer.anchorDrawn(4, 1020 * MS, 1030 * MS);
        pacer.anchorDrawn(5, 1020 * MS, 1022 * MS);
        assertEquals(-1, pacer.neededNs());
        pacer.prepared(5, 1018 * MS);
        assertEquals(20 * MS, pacer.neededNs());
        pacer.preparing(6, 2000 * MS);
        pacer.prepared(6, 2025 * MS);
        pacer.anchorDrawn(6, 2010 * MS, 2027 * MS);
        // The anchor ran behind the preparation: no wait to take off
        assertEquals(27 * MS, pacer.neededNs());
    }
}
