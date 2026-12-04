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

    @Test public void aNewerBalancedFrameTakesTheRefreshOfTheOneStillWaiting() {
        RefreshRelease release = grid(100 * MS, 96 * MS, 16 * MS);
        decide(release, 90 * MS, RefreshRelease.Policy.NEWEST, 13 * MS);
        RefreshRelease.Decision newer = decide(release, 95 * MS, RefreshRelease.Policy.NEWEST, 13 * MS);
        // Same refresh, both due: the compositor latches only the newer one, no frame queues behind another
        assertEquals(100 * MS, newer.targetNs);
        assertEquals(95 * MS, newer.timestampNs);
        assertTrue(newer.replaces);
    }

    @Test public void balancedKeepsAnEvenCadenceForSixtyFramesOnAHundredTwentyHertzDisplay() {
        RefreshRelease release = grid(100 * MS, 98 * MS, 8 * MS);
        long minInterval = 800_000_000L / 60;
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

    @Test public void atTheDisplayRateTheFrameWaitIsOnlyTheAppsOwnStep() {
        // 120 FPS on a 120 Hz display, frames +-3 ms off their slot; each frame leaves the codec, is released 50 us later
        long period = 8_333_333L;
        RefreshRelease release = grid(100 * MS, 94 * MS, period);
        AbFrames frames = new AbFrames();
        frames.drain(0);
        RefreshRelease.Decision decision = new RefreshRelease.Decision();
        for (int k = 0; k < 240; k++) {
            long decodedNs = 200 * MS + k * period + jitterNs(k, 3);
            long releaseNs = decodedNs + 50_000L;
            release.decide(releaseNs, RefreshRelease.Policy.NEWEST, 800_000_000L / 120, decision);
            frames.onReleased(k, decodedNs, releaseNs, releaseNs + 30_000L, decision.timestampNs);
        }
        AbFrames.Window window = frames.drain(3000 * MS);
        // Nothing is held for a later refresh: the wait is the 50 us from the codec to the release (Linux: 0.26 ms)
        assertEquals(0.05f, window.frameWait.avgMs, 0.001f);
        assertEquals(0.05f, window.frameWait.p95Ms, 0.001f);
    }

    @Test public void sixtyFramesOnAHundredTwentyHertzKeepAnEvenCadenceUnderJitter() {
        long period = 8_333_333L;
        long minInterval = 800_000_000L / 60;
        RefreshRelease release = grid(100 * MS, 94 * MS, period);
        RefreshRelease.Decision decision = new RefreshRelease.Decision();
        long shown = 0;
        boolean shownHeld = false;
        int held = 0, frames = 0;
        for (int k = 0; k < 300; k++) {
            long nowNs = 200 * MS + k * 16_666_667L + jitterNs(k, 5);
            release.decide(nowNs, RefreshRelease.Policy.NEWEST, minInterval, decision);
            boolean isHeld = decision.timestampNs > nowNs;
            if (!isHeld) assertEquals("not held: due at once", nowNs, decision.timestampNs);
            if (decision.replaces) {
                // It takes the waiting frame's refresh: the shown refresh stays the same
                assertEquals(shown, decision.targetNs);
                continue;
            }
            frames++;
            if (isHeld) {
                held++;
                // A hold never follows a hold: no steady extra refresh of delay
                assertFalse("two holds in a row at frame " + k, shownHeld);
            }
            // At least 80 % of a stream frame between shown refreshes, except the one step that ends a hold
            if (shown != 0 && !shownHeld) {
                assertTrue("uneven at frame " + k, decision.targetNs - shown >= minInterval - RefreshRelease.GRID_JITTER_NS);
            }
            shown = decision.targetNs;
            shownHeld = isHeld;
        }
        assertTrue("held " + held + " of " + frames, held * 3 < frames);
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
