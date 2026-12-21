package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.*;

public class RefreshReleaseTest {
    private static final long MS = 1_000_000L;

    private static RefreshRelease grid(long presentNs, long deadlineNs, long periodNs) {
        RefreshRelease release = new RefreshRelease();
        release.publish(presentNs, deadlineNs, periodNs);
        return release;
    }

    private static RefreshRelease.Decision decide(RefreshRelease release, long nowNs, RefreshRelease.Policy policy, long minIntervalNs) {
        RefreshRelease.Decision out = new RefreshRelease.Decision();
        release.decide(nowNs, policy, minIntervalNs, out);
        return out;
    }

    @Test public void withoutARefreshGridBalancedShowsAtOnceAndTheInOrderModesKeepTimestampZero() {
        RefreshRelease release = new RefreshRelease();
        RefreshRelease.Decision balanced = decide(release, 50 * MS, RefreshRelease.Policy.NEWEST, 13 * MS);
        assertEquals(50 * MS, balanced.timestampNs);
        assertEquals(0, balanced.targetNs);
        assertEquals(0, decide(release, 51 * MS, RefreshRelease.Policy.IN_ORDER, 0).timestampNs);
    }

    @Test public void aFrameThatCanMakeTheNextRefreshIsDueAtOnce() {
        RefreshRelease release = grid(100 * MS, 96 * MS, 16 * MS);
        RefreshRelease.Decision first = decide(release, 90 * MS, RefreshRelease.Policy.NEWEST, 13 * MS);
        assertEquals(100 * MS, first.targetNs);
        // Due at once: the compositor's next latch takes it, nothing holds it for a later refresh
        assertEquals(90 * MS, first.timestampNs);
        assertFalse(first.replaces);
        // Past that refresh's deadline: the next one, again due at once
        RefreshRelease.Decision late = decide(release, 97 * MS, RefreshRelease.Policy.NEWEST, 13 * MS);
        assertEquals(116 * MS, late.targetNs);
        assertEquals(97 * MS, late.timestampNs);
        assertFalse(late.replaces);
    }

    @Test public void aBalancedFrameThatComesEarlyWaitsForItsRefreshAndOnlyABurstReplacesTheWaitingOne() {
        RefreshRelease release = grid(100 * MS, 96 * MS, 16 * MS);
        decide(release, 90 * MS, RefreshRelease.Policy.NEWEST, 13 * MS);
        // Early, before the first frame's refresh: it waits for the next refresh instead of dropping the first (#324)
        RefreshRelease.Decision early = decide(release, 95 * MS, RefreshRelease.Policy.NEWEST, 13 * MS);
        assertEquals(116 * MS, early.targetNs);
        assertFalse(early.replaces);
        // A third frame in the same refresh would wait more than a frame: it takes the waiting frame's refresh
        RefreshRelease.Decision burst = decide(release, 95 * MS + 500_000L, RefreshRelease.Policy.NEWEST, 13 * MS);
        assertEquals(116 * MS, burst.targetNs);
        assertTrue(burst.replaces);
    }

    @Test public void balancedKeepsAnEvenCadenceForSixtyFramesOnAHundredTwentyHertzDisplay() {
        RefreshRelease release = grid(100 * MS, 98 * MS, 8 * MS);
        long minInterval = 1_000_000_000L / 60;
        assertEquals(100 * MS, decide(release, 97 * MS, RefreshRelease.Policy.NEWEST, minInterval).targetNs);
        // An early frame would land on the very next refresh: it waits in the display for the one after, not in the app
        RefreshRelease.Decision early = decide(release, 99 * MS, RefreshRelease.Policy.NEWEST, minInterval);
        assertEquals(116 * MS, early.targetNs);
        assertEquals(112 * MS, early.timestampNs);
        assertFalse(early.replaces);
        // A frame newer still, before that refresh's deadline, takes its place
        RefreshRelease.Decision newer = decide(release, 101 * MS, RefreshRelease.Policy.NEWEST, minInterval);
        assertEquals(116 * MS, newer.targetNs);
        assertEquals(112 * MS, newer.timestampNs);
        assertTrue(newer.replaces);
    }

    /** Jitter of frame k in nanoseconds, a fixed spread of about +-{@code spreadMs}. */
    private static long jitterNs(int k, double spreadMs) {
        return (long) ((((k * 7919) % 11) - 5) / 5.0 * spreadMs * MS);
    }

    /**
     * Balanced at a stream rate and display refresh with jitter: no frame is dropped, every shown frame follows the one before
     * by {@code refreshes} refreshes once the cadence has settled (at most one late start), and no frame waits more than a
     * stream frame beyond the first refresh it could make. The host's clock drifts by one refresh over the run, so the
     * frames' phase against the latch sweeps over every offset.
     */
    private static void assertEvenWithoutDrops(long periodNs, long frameNs, int refreshes, double jitterMs) {
        RefreshRelease release = grid(100 * MS, 100 * MS - periodNs * 6 / 10, periodNs);
        RefreshRelease.Decision decision = new RefreshRelease.Decision();
        int frames = 600, restarts = 0;
        long shown = 0;
        for (int k = 0; k < frames; k++) {
            long nowNs = 200 * MS + k * frameNs + k * periodNs / frames + jitterNs(k, jitterMs);
            release.decide(nowNs, RefreshRelease.Policy.NEWEST, frameNs, decision);
            assertFalse("frame " + k + " dropped the waiting one", decision.replaces);
            // The first refresh it could make is at most a period and its latch margin away; the wait adds at most a frame
            assertTrue("frame " + k + " waits " + (decision.targetNs - nowNs) / 1e6 + " ms",
                    decision.targetNs - nowNs <= frameNs + periodNs + periodNs * 6 / 10 + MS);
            if (shown != 0 && Math.abs(decision.targetNs - shown - refreshes * periodNs) > periodNs / 2) restarts++;
            shown = decision.targetNs;
        }
        assertTrue("the cadence restarted " + restarts + " times", restarts <= 2);
    }

    /** DELOS-android #324: 1.7.0's newest-wins Balanced dropped about 4 % of a 60 FPS stream on 60 Hz with +-2 ms jitter. */
    @Test public void sixtyFramesOnSixtyHertzWithJitterDropNothing() {
        assertEvenWithoutDrops(16_666_667L, 16_666_667L, 1, 2);
        assertEvenWithoutDrops(16_666_667L, 16_666_667L, 1, 5);
    }

    @Test public void atTheDisplayRateWithJitterNoFrameIsDroppedOrShownTwice() {
        assertEvenWithoutDrops(8_333_333L, 8_333_333L, 1, 3);
    }

    @Test public void sixtyFramesOnAHundredTwentyHertzKeepAnEvenCadenceUnderJitter() {
        assertEvenWithoutDrops(8_333_333L, 16_666_667L, 2, 5);
    }

    @Test public void aResetForgetsTheWaitingFrame() {
        RefreshRelease release = grid(100 * MS, 96 * MS, 16 * MS);
        decide(release, 90 * MS, RefreshRelease.Policy.NEWEST, 13 * MS);
        release.reset();
        assertFalse(decide(release, 91 * MS, RefreshRelease.Policy.NEWEST, 13 * MS).replaces);
    }

    @Test public void theInOrderModesShowEveryFrameInTurnWithTimestampZero() {
        RefreshRelease release = grid(100 * MS, 96 * MS, 16 * MS);
        RefreshRelease.Decision first = decide(release, 90 * MS, RefreshRelease.Policy.IN_ORDER, 0);
        RefreshRelease.Decision second = decide(release, 91 * MS, RefreshRelease.Policy.IN_ORDER, 0);
        assertEquals(0, first.timestampNs);
        assertEquals(0, second.timestampNs);
        assertEquals(100 * MS, first.targetNs);
        assertEquals(116 * MS, second.targetNs);
        assertEquals(0, first.backlog);
        assertEquals(1, second.backlog);
        assertFalse(second.replaces);
    }

    @Test public void aBacklogThatPersistsHalfASecondIsCutByOneFrame() {
        RefreshRelease release = grid(100 * MS, 96 * MS, 16 * MS);
        decide(release, 90 * MS, RefreshRelease.Policy.IN_ORDER, 0);
        // From here every frame waits behind the one before it
        long now = 91 * MS;
        RefreshRelease.Decision decision = decide(release, now, RefreshRelease.Policy.IN_ORDER, 0);
        int frames = 0;
        while (!decision.replaces) {
            assertEquals(1, decision.backlog);
            assertEquals(0, decision.timestampNs);
            now += 16 * MS;
            decision = decide(release, now, RefreshRelease.Policy.IN_ORDER, 0);
            frames++;
        }
        assertTrue(now - 91 * MS >= RefreshRelease.BACKLOG_TRIM_NS);
        assertTrue(frames < 40);
        // Due at once: the display drops the frame queued before it, which takes that frame's refresh
        assertEquals(now, decision.timestampNs);
        long trimmedTarget = decision.targetNs;
        RefreshRelease.Decision after = decide(release, now + 16 * MS, RefreshRelease.Policy.IN_ORDER, 0);
        assertEquals(0, after.backlog);
        assertEquals(trimmedTarget + 16 * MS, after.targetNs);
    }

    @Test public void aBacklogThatClearsInTimeDropsNothing() {
        RefreshRelease release = grid(100 * MS, 96 * MS, 16 * MS);
        decide(release, 90 * MS, RefreshRelease.Policy.IN_ORDER, 0);
        long now = 91 * MS;
        for (int i = 0; i < 25; i++, now += 16 * MS) {
            assertFalse(decide(release, now, RefreshRelease.Policy.IN_ORDER, 0).replaces);
        }
        // A gap lets the queue run empty; the next backlog starts its half second anew
        now += 100 * MS;
        assertEquals(0, decide(release, now, RefreshRelease.Policy.IN_ORDER, 0).backlog);
        now += MS;
        for (int i = 0; i < 25; i++, now += 16 * MS) {
            RefreshRelease.Decision decision = decide(release, now, RefreshRelease.Policy.IN_ORDER, 0);
            assertEquals(1, decision.backlog);
            assertFalse(decision.replaces);
        }
    }
}
