package com.limelight.binding.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The presses of Guide/Home and Back: a tap, a hold, a chord, and a console's button from the press. Fake clock. */
public class GuideTapHoldTest {
    /** The fake clock: milliseconds since the test started. */
    private long now = 1_000;

    private final GuideTapHold g = new GuideTapHold();

    private void advance(long ms) {
        now += ms;
    }

    @Test
    public void aConsolesButtonIsDownFromThePress() {
        assertTrue("Guide goes down at once", g.pressGuide(now));
        assertTrue(g.isGuideDown());
        assertFalse("a repeat of the held button changes nothing", g.pressGuide(now + 50));
        assertEquals("a late hold timer does nothing", GuideTapHold.Action.NONE, g.onHoldTimeout(now + GuideTapHold.HOLD_MS));
        advance(80);
        assertEquals("a short press is still Guide, no menu", GuideTapHold.Action.GUIDE_UP, g.onUp());
        assertFalse(g.isGuideDown());
    }

    @Test
    public void aChordIsGuideUntilTheReleaseAndEndsTheDecision() {
        assertFalse("nothing is down", g.chord());
        g.onDown(now);
        assertTrue(g.chord());
        assertTrue(g.isGuideDown());
        assertFalse("once", g.chord());
        assertEquals(GuideTapHold.Action.NONE, g.onHoldTimeout(now + GuideTapHold.HOLD_MS));
        assertEquals("no pulse", GuideTapHold.Action.GUIDE_UP, g.onUp());
        g.onDown(now);
        g.onHoldTimeout(now + GuideTapHold.HOLD_MS);
        assertFalse("Task View was it", g.chord());
        assertEquals(GuideTapHold.Action.NONE, g.onUp());
    }

    @Test
    public void aTapRequestsOneGuidePulse() {
        assertTrue("the first down starts the hold timer", g.onDown(now));
        assertFalse("a repeat does not", g.onDown(now + 20));
        advance(80);
        assertEquals(GuideTapHold.Action.GUIDE_TAP, g.onUp());
        assertFalse(g.isGuideDown());
        assertEquals("a release without a press", GuideTapHold.Action.NONE, g.onUp());
        advance(500);
        assertEquals("a late timer", GuideTapHold.Action.NONE, g.onHoldTimeout(now));
    }

    @Test
    public void aHoldRequestsTaskViewWhileDownAndNothingOnRelease() {
        g.onDown(now);
        advance(GuideTapHold.HOLD_MS - 1);
        assertEquals("an early timer decides nothing", GuideTapHold.Action.NONE, g.onHoldTimeout(now));
        advance(1);
        assertEquals(GuideTapHold.Action.TASK_VIEW, g.onHoldTimeout(now));
        assertFalse(g.isGuideDown());
        assertEquals("once", GuideTapHold.Action.NONE, g.onHoldTimeout(now + 100));
        assertEquals(GuideTapHold.Action.NONE, g.onUp());
    }

    @Test
    public void aResetForgetsThePressAndTellsWhetherGuideWasDown() {
        g.onDown(now);
        assertFalse(g.reset());
        advance(500);
        assertEquals(GuideTapHold.Action.NONE, g.onHoldTimeout(now));
        assertEquals(GuideTapHold.Action.NONE, g.onUp());
        g.pressGuide(now);
        assertTrue(g.reset());
        assertEquals(GuideTapHold.Action.NONE, g.onUp());
        assertTrue("a new press works after a reset", g.onDown(now));
    }
}
