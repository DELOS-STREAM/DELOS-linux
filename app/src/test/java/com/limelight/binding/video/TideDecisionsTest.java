package com.limelight.binding.video;

import org.junit.Test;
import java.nio.ByteBuffer;
import static org.junit.Assert.*;

public class TideDecisionsTest {
    @Test public void gridUsesUnsignedLargestDifferenceStrictThresholdAndMeanError() {
        ByteBuffer grid = ByteBuffer.allocate(64 * 36 * 4);
        grid.put(0, (byte) 24); grid.put(1, (byte) 255);
        grid.put(4, (byte) 25); grid.put(5, (byte) 128);
        grid.put(8, (byte) 255); grid.put(9, (byte) 1);
        grid.put(grid.capacity() - 4, (byte) 25);
        grid.position(grid.capacity()); // Absolute access must not depend on the readback cursor.
        TideDecisions.Difference diff = new TideDecisions.Difference();
        diff.read(grid);
        assertEquals(3, diff.changed);
        assertEquals(384, diff.error);
        diff.read(ByteBuffer.allocate(grid.capacity()));
        assertEquals(0, diff.changed); assertEquals(0, diff.error);
    }

    @Test public void noiseAndRefinementBoundariesDoNotHideTheNextGamePicture() {
        assertTrue(TideDecisions.repeated(0, false));
        assertTrue(TideDecisions.repeated(11, false));
        assertFalse(TideDecisions.repeated(12, false));
        assertTrue(TideDecisions.refinement(34, false, 100));
        assertFalse(TideDecisions.refinement(35, false, 100));
        assertFalse(TideDecisions.refinement(12, false, 59));
        assertTrue(TideDecisions.refinement(20, false, 60));
        assertFalse(TideDecisions.refinement(20, true, 60));
        assertFalse(TideDecisions.refinement(11, false, 100));
        assertTrue(TideDecisions.repeated(34, true));
    }

    @Test public void plansRequireTwoIncreasingPicturesAndResetAfterHitches() {
        assertFalse(TideDecisions.validPair(0, 33, 8, 0));
        assertFalse(TideDecisions.validPair(1, 0, 8, 33));
        assertFalse(TideDecisions.validPair(1, -1, 8, 33));
        assertFalse(TideDecisions.validPair(1, 33, 0, 33));
        assertFalse(TideDecisions.validPair(1, 33, -1, 33));
        assertTrue(TideDecisions.validPair(1, 33, 8, 0));
        assertTrue(TideDecisions.validPair(2, 99, 8, 33));
        assertFalse(TideDecisions.validPair(2, 100, 8, 33));
        assertEquals(32, TideDecisions.smoothInterval(0, 32, 0));
        assertEquals(33, TideDecisions.smoothInterval(32, 36, 0));
        assertEquals(4, TideDecisions.refreshes(33_333_333, 8_333_333));
        assertEquals(2, TideDecisions.refreshes(33_333_333, 16_666_667));
        assertEquals(1, TideDecisions.refreshes(1, 100));
    }

    private static final long FPS_60 = 16_666_667, FPS_48 = 20_833_333, FPS_30 = 33_333_333, FPS_24 = 41_666_667;
    private static final long HZ_90 = 11_111_111, HZ_120 = 8_333_333, HZ_144 = 6_944_444;

    @Test public void sixtyFpsOnNinetyHertzPlansNoGeneratedFrames() {
        assertEquals(1, TideDecisions.refreshes(FPS_60, HZ_90));
        assertEquals(1, TideDecisions.steps(TideDecisions.refreshes(FPS_60, HZ_90), 2));
    }

    @Test public void wholeAndNearWholeRatiosKeepTheirRefreshes() {
        assertEquals(2, TideDecisions.refreshes(FPS_60, HZ_120));
        assertEquals(3, TideDecisions.refreshes(FPS_30, HZ_90));
        assertEquals(4, TideDecisions.refreshes(FPS_30, HZ_120));
        assertEquals(5, TideDecisions.refreshes(FPS_24, HZ_120));
        assertEquals(2, TideDecisions.refreshes(FPS_60, HZ_144));
        assertEquals(2, TideDecisions.refreshes(FPS_48, HZ_120));
        // Jitter just under a whole count still plans it
        assertEquals(2, TideDecisions.refreshes(HZ_120 * 2 - 1_500_000, HZ_120));
    }

    private static final long PERIOD_120_HZ = 8_333_333;

    /** The refreshes planned per pair, as Tide.onRealFrame plans them, for picture intervals in microseconds. */
    private static int[] plannedRefreshes(long... intervalsUs) {
        int frames = 1;
        long smoothed = 0, last = 0;
        int[] planned = new int[intervalsUs.length];
        for (int i = 0; i < intervalsUs.length; i++) {
            long interval = intervalsUs[i] * 1000;
            assertTrue(TideDecisions.validPair(frames, interval, PERIOD_120_HZ, smoothed));
            smoothed = TideDecisions.smoothInterval(smoothed, interval, last);
            last = interval;
            frames++;
            planned[i] = TideDecisions.refreshes(smoothed, PERIOD_120_HZ);
        }
        return planned;
    }

    private static void assertEvenPlans(int expected, int[] planned, int from) {
        for (int i = from; i < planned.length; i++) assertEquals("pair " + i, expected, planned[i]);
    }

    @Test public void aThirtyFpsGameThatMissesAFrameKeepsItsEvenPlan() {
        // PS5 GTA 6 in a 60 fps stream, captured on the Odin: game pictures 33 ms apart with arrival jitter, one 50 ms late
        int[] planned = plannedRefreshes(32012, 34062, 33587, 32755, 32940, 32712, 34233, 34208, 32682, 33444, 33118, 50407,
                32645, 34197, 33498, 32394, 34285, 32858, 33108, 33344, 34056, 33382, 32859, 33243, 34154);
        assertEvenPlans(4, planned, 0);
        // 4 refreshes: 2x and 4x show at every second or every refresh, evenly
        assertEquals(2, TideDecisions.steps(4, 2));
        assertEquals(2, TideDecisions.offset(1, 4, 2));
        assertEquals(4, TideDecisions.steps(4, 4));
        for (int step = 1; step < 4; step++) assertEquals(step, TideDecisions.offset(step, 4, 4));
    }

    @Test public void sixtyFpsArrivalJitterAndBurstsDoNotChangeThePlan() {
        // Returnal at 60 fps, captured on the Odin: alternating arrival jitter, then a late picture followed by a burst
        assertEvenPlans(2, plannedRefreshes(16158, 16659, 21305, 11979, 21112, 12157, 16705, 16232, 18239, 15822, 15953, 16686), 0);
        assertEvenPlans(2, plannedRefreshes(16640, 20422, 19399, 10530, 37253, 2577, 9316, 17285, 16467, 17605, 15830, 20369,
                13813), 0);
    }

    @Test public void aNewRateIsFollowedAfterTwoAgreeingIntervals() {
        // The first pair after a pause spans the pause (Returnal, 625 ms): the plan is even again from the third pair
        int[] planned = plannedRefreshes(625281, 15994, 17655, 16433, 16150, 22218, 11034, 17364);
        assertEquals(75, planned[0]);
        assertEquals(75, planned[1]);
        assertEvenPlans(2, planned, 2);
        // 30 fps to 60 and back: one interval of the new rate is a hitch, the second one is the new rate
        planned = plannedRefreshes(33333, 33333, 33333, 16667, 16667, 16667, 33333, 33333, 33333);
        assertArrayEquals(new int[] {4, 4, 4, 4, 2, 2, 2, 4, 4}, planned);
    }

    @Test public void multiplierCapsCountButStepsRemainSpreadAcrossTheGameInterval() {
        for (int refreshes = 1; refreshes <= 8; refreshes++) {
            for (int multiplier = 1; multiplier <= 4; multiplier++) {
                int steps = TideDecisions.steps(refreshes, multiplier);
                assertTrue(steps <= Math.min(refreshes, multiplier));
                int previous = 0;
                for (int step = 1; step < steps; step++) {
                    int offset = TideDecisions.offset(step, refreshes, steps);
                    assertTrue(offset > previous); assertTrue(offset < refreshes);
                    previous = offset;
                }
            }
        }
        assertEquals(2, TideDecisions.offset(1, 4, 2));
        assertEquals(1, TideDecisions.offset(1, 4, 3));
        assertEquals(3, TideDecisions.offset(2, 4, 3));
        assertEquals(0, TideDecisions.steps(4, 0));
        // 30 fps on 120 Hz: 3x would be uneven (0, 1, 3), so it runs evenly as 2x; 2x and 4x stay
        assertEquals(2, TideDecisions.steps(4, 3));
        assertEquals(2, TideDecisions.steps(4, 2));
        assertEquals(4, TideDecisions.steps(4, 4));
        // 40 fps on 120 Hz has no even count above 1: the multiplier stays as it was
        assertEquals(2, TideDecisions.steps(3, 2));
        assertEquals(3, TideDecisions.steps(6, 4));
    }

    @Test public void onlyMotionThatIsStoppingDampsExtrapolationAndNeverBelowSixtyPercent() {
        assertEquals(1f, TideDecisions.damping(0, 0), 0f);
        // A camera turn whose speed varies keeps its full steps
        assertEquals(1f, TideDecisions.damping(60, 100), 0f);
        assertEquals(1f, TideDecisions.damping(50, 100), 0f);
        assertEquals(.92f, TideDecisions.damping(40, 100), .0001f);
        assertEquals(.6f, TideDecisions.damping(0, 100), 0f);
        assertEquals(1f, TideDecisions.damping(120, 100), 0f);
    }

    private static final long P = 8_333_333L;

    @Test public void nextVsyncStaysOnTheCallbackGrid() {
        long vsync = 1_000_000_000L;
        assertEquals(vsync, TideDecisions.nextVsyncNs(vsync, vsync, P));
        assertEquals(vsync + P, TideDecisions.nextVsyncNs(vsync + 1, vsync, P));
        assertEquals(vsync + P, TideDecisions.nextVsyncNs(vsync + P, vsync, P));
        // A grid seconds old still gives a refresh of the same phase
        assertEquals(vsync + 120 * P, TideDecisions.nextVsyncNs(vsync + 119 * P + 3_000_000L, vsync, P));
        // A callback newer than now is the next vsync itself
        assertEquals(vsync, TideDecisions.nextVsyncNs(vsync - 2_000_000L, vsync, P));
    }

    @Test public void jitteredPicturesOf30FpsKeepEvenRefreshesOnThe120HzGrid() {
        // PS5 at 30 fps on the Odin's 120 Hz: each picture's slot is 4 refreshes after the previous one; the network moves the
        // first refresh a picture can reach by up to a refresh either way, and every one of them still lands on its slot
        long grid = 5_000_000_000L;
        long[] jitter = {0L, -P + 1_000_000L, P / 2, -P, 3_000_000L, -P / 2 - 1_000_000L};
        for (long early : jitter) {
            long slot = grid + 4 * P;
            grid = TideDecisions.pictureRefreshNs(slot + early, slot, P);
            assertEquals(slot, grid);
        }
    }

    @Test public void latePictureMovesTheGridByWhatItMissedAndAMuchEarlierOneStartsANewGrid() {
        long slot = 7_000_000_000L;
        assertEquals("no grid yet", slot + 123, TideDecisions.pictureRefreshNs(slot + 123, 0L, P));
        assertEquals(slot + P, TideDecisions.pictureRefreshNs(slot + P / 2 + 1, slot, P));
        assertEquals(slot + P, TideDecisions.pictureRefreshNs(slot + P, slot, P));
        assertEquals(slot + P, TideDecisions.pictureRefreshNs(slot + P + P / 2, slot, P));
        assertEquals(slot + 2 * P, TideDecisions.pictureRefreshNs(slot + P + P / 2 + 1, slot, P));
        // The game's rate rose (30 -> 60 fps): two refreshes early is not jitter
        assertEquals(slot - 2 * P, TideDecisions.pictureRefreshNs(slot - 2 * P, slot, P));
    }

    @Test public void lateHoldMovesTheGridOnlyWhenEveryRefreshShowsAFrame() {
        long slot = 9_000_000_000L;
        assertEquals(slot, TideDecisions.heldSlotNs(slot - P, slot, P, true, 4, 2));
        assertEquals(0L, TideDecisions.heldSlotNs(slot - 2 * P, slot, P, true, 4, 2));
        assertEquals(0L, TideDecisions.heldSlotNs(slot, slot, P, true, 4, 2));
        // 60 fps at 2x on 120 Hz: a late picture waits one refresh more (#171)
        assertEquals(slot + 2 * P, TideDecisions.heldSlotNs(slot + P, slot, P, true, 2, 2));
        // 30 fps at 2x on 120 Hz: the extra refresh would leave a 3-refresh gap, so it goes out at once
        assertEquals(0L, TideDecisions.heldSlotNs(slot + P, slot, P, true, 4, 2));
        assertEquals(0L, TideDecisions.heldSlotNs(slot + P, slot, P, false, 2, 2));
    }
}
