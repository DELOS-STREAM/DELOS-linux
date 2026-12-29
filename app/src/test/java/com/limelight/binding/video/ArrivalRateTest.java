package com.limelight.binding.video;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.*;

public class ArrivalRateTest {
    /** A console's frames: they come at a rate, each up to {@link #jitterMs} early or late, and what the estimate says is watched. */
    private static final class Stream {
        final ArrivalRate rate;
        final Random random = new Random(62);
        double jitterMs = 5;
        double timeUs = 1_000_000;
        long lastUs;
        int changes;

        Stream(int setting) { rate = new ArrivalRate(setting); }

        Stream play(double fps, double seconds) {
            for (double until = timeUs + seconds * 1e6; timeUs < until; timeUs += 1e6 / fps) {
                // Frames never overtake each other
                lastUs = Math.max(lastUs + 1, (long) (timeUs + (random.nextDouble() * 2 - 1) * jitterMs * 1000));
                int before = rate.fps();
                rate.arrived(lastUs);
                if (rate.fps() != before) changes++;
            }
            return this;
        }

        Stream nothing(double seconds) { timeUs += seconds * 1e6; return this; }

        void expect(int fps, int changes) {
            assertEquals(fps, rate.fps());
            assertEquals("changes", changes, this.changes);
        }
    }

    @Test public void itStartsWithTheSettingOfTheTwoRatesAConsoleHas() {
        assertEquals(60, new ArrivalRate(60).fps());
        assertEquals(30, new ArrivalRate(30).fps());
        // Before enough frames came nothing is known
        new Stream(60).play(29.8, 3).expect(60, 0);
    }

    @Test public void aSteadyRateThatIsTheSettingNeverChanges() {
        new Stream(60).play(60, 600).expect(60, 0);
        new Stream(60).play(59.94, 600).expect(60, 0);
        new Stream(30).play(30, 600).expect(30, 0);
        new Stream(30).play(29.8, 600).expect(30, 0);
    }

    @Test public void aThirtyFpsGameUnderSixtyIsFoundOnceAndKept() {
        new Stream(60).play(29.8, 12).expect(30, 1);
        new Stream(60).play(29.8, 600).expect(30, 1);
        Stream uneven = new Stream(60);
        uneven.jitterMs = 15;
        uneven.play(29.8, 600).expect(30, 1);
    }

    @Test public void aLoadingScreenOrADipDoesNotCount() {
        new Stream(60).play(60, 30).play(30, 8).play(60, 30).expect(60, 0);
        // A slow loading screen, however long, and a stream that stands still
        new Stream(60).play(60, 10).play(12, 60).play(60, 10).nothing(20).play(60, 10).expect(60, 0);
        // Short dips one after another do not add up
        Stream dips = new Stream(60);
        for (int i = 0; i < 40; i++) dips.play(60, 3).play(30, 3);
        dips.expect(60, 0);
        // And the other way: a stall in a 30 fps game, whose frames then come at once
        Stream stalls = new Stream(60).play(29.8, 15);
        for (int i = 0; i < 40; i++) stalls.play(29.8, 5.3).nothing(0.3).play(300, 0.03);
        stalls.nothing(5).play(29.8, 5).expect(30, 1);
    }

    @Test public void aGameBetweenTheTwoRatesIsPacedAsSixtyWhichDropsNothing() {
        new Stream(60).play(40, 120).expect(60, 0);
        new Stream(60).play(50, 120).expect(60, 0);
        new Stream(60).play(29.8, 15).play(45, 3).expect(60, 2);
    }

    @Test public void aChangeInTheMiddleIsFollowedUpFastAndDownSlowly() {
        Stream stream = new Stream(60).play(60, 60).play(29.8, 9);
        stream.expect(60, 0);
        stream.play(29.8, 3).expect(30, 1);
        stream.play(60, 1.6).expect(60, 2);
        stream.play(29.8, 12).expect(30, 3);
        // More than the setting may come as well
        new Stream(30).play(60, 1.6).expect(60, 1);
    }

    @Test public void aClockThatGoesBackStartsAnew() {
        Stream stream = new Stream(60).play(29.8, 9);
        stream.timeUs = 500_000;
        stream.lastUs = 0;
        stream.play(29.8, 9).expect(60, 0);
        stream.play(29.8, 3).expect(30, 1);
    }

    /** Fast V-Sync on a 60 Hz display with a 30 fps game under the setting of 60, then with a 60 fps one. */
    @Test public void fastVsyncLocksOnTheRateThatArrivesAndNotOnTheSetting() {
        long[] now = {1_000_000_000L};
        NanoPacer bySetting = new NanoPacer(() -> now[0]), byArrival = new NanoPacer(() -> now[0]);
        ArrivalRate rate = new ArrivalRate(60);
        int locked = 0;
        for (int i = 0; i < 600; i++) {
            now[0] += 33_557_047L;
            rate.arrived(now[0] / 1000);
            bySetting.updatePacingMode(true, 60, 60f);
            byArrival.updatePacingMode(true, rate.fps(), 60f);
            assertFalse(bySetting.isLocked());
            if (byArrival.isLocked()) locked++;
        }
        // All but the first ten seconds and the lock's own second
        assertTrue("locked for " + locked + " frames", locked > 600 - 11 * 30 - 30);
        for (int i = 0; i < 180; i++) {
            now[0] += 16_666_667L;
            rate.arrived(now[0] / 1000);
            byArrival.updatePacingMode(true, rate.fps(), 60f);
        }
        assertEquals(60, rate.fps());
        assertTrue(byArrival.isLocked());
    }

    /** How often Balanced shows a 29.8 fps game's frame for another time than two refreshes of a 60 Hz display, in 1200 frames. */
    private static int unevenSteps(int pacedFps, double jitterMs) {
        long period = 16_666_667L;
        RefreshRelease release = new RefreshRelease();
        release.publish(100_000_000L, 90_000_000L, period);
        RefreshRelease.Decision decision = new RefreshRelease.Decision();
        Random random = new Random(324);
        int uneven = 0;
        long shown = 0;
        for (int i = 0; i < 1200; i++) {
            long now = 200_000_000L + i * 33_557_047L + (long) ((random.nextDouble() * 2 - 1) * jitterMs * 1e6);
            release.decide(now, RefreshRelease.Policy.NEWEST, 1_000_000_000L / pacedFps, decision);
            assertFalse("frame " + i + " was dropped", decision.replaces);
            if (shown != 0 && Math.round((decision.targetNs - shown) / (double) period) != 2) uneven++;
            shown = decision.targetNs;
        }
        return uneven;
    }

    @Test public void balancedKeepsItsSlackWithAThirtyFpsGameUnderSixty() {
        for (double jitterMs : new double[]{3, 5, 8}) {
            int bySetting = unevenSteps(60, jitterMs), byArrival = unevenSteps(30, jitterMs);
            assertTrue("±" + jitterMs + " ms: " + byArrival + " uneven steps instead of " + bySetting, byArrival * 4 < bySetting);
        }
    }
}
