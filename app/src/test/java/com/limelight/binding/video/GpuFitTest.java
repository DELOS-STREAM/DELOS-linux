package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.*;

/** The rule behind greying DELOS Pearl and DELOS Tide out, with the Odin's measured passes (Pearl 1080p to 1440p 7.92 ms). */
public class GpuFitTest {
    private static final GpuFit.Cost ODIN = new GpuFit.Cost(7.92f, 10f, 2.6f, 1f);

    @Test public void pearlFitsSixtyButNotOneHundredTwentyFps() {
        assertTrue(GpuFit.pearlFits(ODIN, 0f, 60f));
        assertFalse(GpuFit.pearlFits(ODIN, 0f, 120f));
    }

    @Test public void aMeasuredBaseAboveTheBenchmarksCountsInstead() {
        assertTrue(GpuFit.pearlFits(ODIN, 6f, 60f));
        assertFalse(GpuFit.pearlFits(ODIN, 8f, 60f));
    }

    @Test public void tideHasNoRoomAtSixtyFpsOnNinetyHz() {
        assertFalse(GpuFit.tideRoom(60f, 90f));
        assertFalse(GpuFit.tideFits(ODIN, 0f, 60f, 90f, 2, false));
        assertTrue(GpuFit.tideRoom(45f, 90f));
        assertTrue(GpuFit.tideRoom(60f, 120f));
    }

    @Test public void tideFitsAloneButNotWithPearlsPicture() {
        assertTrue(GpuFit.tideFits(ODIN, 0f, 60f, 120f, 2, false));
        assertFalse(GpuFit.tideFits(ODIN, 0f, 60f, 120f, 2, true));
    }

    @Test public void furtherStepsAddTheirCost() {
        GpuFit.Cost slowStep = new GpuFit.Cost(7.92f, 6f, 4f, 1f);
        assertTrue(GpuFit.tideFits(slowStep, 0f, 30f, 120f, 2, false));
        assertTrue(GpuFit.tideFits(slowStep, 0f, 30f, 120f, 4, false));
        assertFalse(GpuFit.tideFits(new GpuFit.Cost(7.92f, 6f, 12f, 1f), 0f, 30f, 120f, 4, false));
    }

    @Test public void tideThatCannotRunNeverFits() {
        assertFalse(GpuFit.tideFits(new GpuFit.Cost(1f, -1f, -1f, 0.1f), 0f, 30f, 120f, 2, false));
    }

    @Test public void costsSurviveTheirStoredForm() {
        GpuFit.Cost back = GpuFit.Cost.decode(ODIN.encode());
        assertNotNull(back);
        assertEquals(ODIN.pearlMs, back.pearlMs, 0.001f);
        assertEquals(ODIN.tideStepMs, back.tideStepMs, 0.001f);
        assertNull(GpuFit.Cost.decode("1,2"));
        assertNull(GpuFit.Cost.decode("a,b,c,d"));
    }
}
