package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LaunchArrivalBackendTest {
    private static final long S = 1_000_000_000L;
    private final LaunchArrivalBackend state = new LaunchArrivalBackend();

    @Test public void aDecoderThatStartsAgainGetsItsEffectAgainOncePerStart() {
        Object first = new Object(), second = new Object();
        assertTrue(state.isEmpty() && state.wants(first));
        state.prepared(first, 1);
        assertFalse(state.wants(first));
        state.asked(S);
        state.closed(first, "the decoder's output is gone", false);
        assertEquals("the decoder's output is gone", state.error());
        assertFalse("not at the same start", state.retry(1, false));
        state.decoderStarted(3 * S);
        assertTrue(state.retry(2, false));
        assertNull(state.error());
        assertTrue(state.isEmpty() && state.wants(second));
        assertNull("its time counts from the new start", state.missing(4 * S));
        state.prepared(second, 2);
        assertFalse(state.retry(2, false));
        state.closed(second, null, false);
        assertFalse("once per start", state.retry(2, false));
        assertTrue(state.retry(3, false));
    }

    @Test public void nothingIsPreparedAgainInsideTheOpeningOrAfterTheEffectBrokeTheOutput() {
        Object backend = new Object();
        state.prepared(backend, 1);
        state.closed(backend, "gpu", false);
        assertFalse(state.retry(2, true));
        assertEquals("gpu", state.error());
        state.giveUp();
        assertFalse(state.retry(2, false));
    }

    /** Odin, 2026-12-29: every effect that had played reported "no usable decoder output backend" at its end. */
    @Test public void anEffectThatIsDoneHasNoErrorHoweverLongAgoItWasAskedFor() {
        Object backend = new Object();
        state.asked(S);
        state.prepared(backend, 1);
        state.closed(backend, null, true);
        assertTrue(state.isComplete());
        assertNull(state.missing(S + 10 * LaunchArrivalBackend.MISSING_WAIT_NS));
        assertFalse(state.retry(2, false));
    }

    @Test public void aBackendThatNeverComesIsToldOnlyOnceAskedFor() {
        assertNull(state.missing(100 * S));
        state.asked(S);
        assertNull(state.missing(S + LaunchArrivalBackend.MISSING_WAIT_NS - 1));
        assertEquals(LaunchArrivalBackend.MISSING, state.missing(S + LaunchArrivalBackend.MISSING_WAIT_NS));
    }

    @Test public void aLateCloseOfAnOlderBackendChangesNothing() {
        Object old = new Object(), current = new Object();
        state.prepared(old, 1);
        state.prepared(current, 2);
        state.closed(old, "late", false);
        assertNull(state.error());
        assertTrue(state.isPrepared(current));
    }
}
