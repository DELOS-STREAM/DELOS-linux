package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.*;

/** The rule behind DELOS Pearl's and DELOS Tide's green, yellow and red, with the Odin's measured passes (Pearl 1080p to 1440p 7.92 ms). */
public class GpuFitTest {
    private static final GpuFit.Cost ODIN = new GpuFit.Cost(7.92f, 10f, 2.6f, 1f);

    private static GpuFit.Fit pearl(GpuFit.Cost cost, float baseMs, float fps) {
        return GpuFit.fit(GpuFit.pearlLoad(cost, baseMs, fps));
    }

    private static GpuFit.Fit tide(GpuFit.Cost cost, float fps, float refreshHz, int multiplier, boolean pearl) {
        return GpuFit.fit(GpuFit.tideLoad(cost, 0f, fps, refreshHz, multiplier, pearl));
    }

    @Test public void pearlFitsSixtyButNotOneHundredTwentyFps() {
        assertEquals(GpuFit.Fit.FITS, pearl(ODIN, 0f, 60f));
        assertEquals(GpuFit.Fit.TOO_SLOW, pearl(ODIN, 0f, 120f));
    }

    @Test public void workBetweenFourFifthsAndAWholeFrameIsOnTheEdge() {
        // 6 + 7.92 ms of a 16.7 ms frame is 0.84, 8 + 7.92 ms 0.96, 9 + 7.92 ms 1.02
        assertEquals(GpuFit.Fit.EDGE, pearl(ODIN, 6f, 60f));
        assertEquals(GpuFit.Fit.EDGE, pearl(ODIN, 8f, 60f));
        assertEquals(GpuFit.Fit.TOO_SLOW, pearl(ODIN, 9f, 60f));
    }

    @Test public void aMeasuredBaseBelowTheBenchmarksDoesNotCount() {
        assertEquals(GpuFit.pearlLoad(ODIN, 0f, 60f), GpuFit.pearlLoad(ODIN, 0.5f, 60f), 0.0001f);
    }

    @Test public void tideHasNoRoomAtSixtyFpsOnNinetyHz() {
        assertFalse(GpuFit.tideRoom(60f, 90f));
        assertEquals(GpuFit.Fit.TOO_SLOW, tide(ODIN, 60f, 90f, 2, false));
        assertTrue(GpuFit.tideRoom(45f, 90f));
        assertTrue(GpuFit.tideRoom(60f, 120f));
    }

    @Test public void tideFitsAloneButNotWithPearlsPicture() {
        assertEquals(GpuFit.Fit.FITS, tide(ODIN, 60f, 120f, 2, false));
        assertEquals(GpuFit.Fit.TOO_SLOW, tide(ODIN, 60f, 120f, 2, true));
    }

    @Test public void furtherStepsAddTheirCost() {
        GpuFit.Cost slowStep = new GpuFit.Cost(7.92f, 6f, 4f, 1f);
        assertEquals(GpuFit.Fit.FITS, tide(slowStep, 30f, 120f, 2, false));
        assertEquals(GpuFit.Fit.FITS, tide(slowStep, 30f, 120f, 4, false));
        assertEquals(GpuFit.Fit.TOO_SLOW, tide(new GpuFit.Cost(7.92f, 6f, 12f, 1f), 30f, 120f, 4, false));
    }

    @Test public void tideThatCannotRunNeverFits() {
        assertEquals(GpuFit.Fit.TOO_SLOW, tide(new GpuFit.Cost(1f, -1f, -1f, 0.1f), 30f, 120f, 2, false));
    }

    @Test public void aChipThatSlowsDownCostsMorePerPassButNeverLess() {
        GpuFit.Slowdown slowdown = GpuFit.Slowdown.of(ODIN, new GpuFit.Cost(9.9f, 15f, 2.6f, 0.8f));
        assertEquals(1.25f, slowdown.pearl, 0.001f);
        assertEquals(1.5f, slowdown.tideFirst, 0.001f);
        assertEquals(1f, slowdown.tideStep, 0.001f);
        assertEquals(1f, slowdown.present, 0.001f);
        GpuFit.Cost slowed = slowdown.apply(ODIN);
        assertEquals(9.9f, slowed.pearlMs, 0.001f);
        assertEquals(15f, slowed.tideFirstMs, 0.001f);
        // Below the noise a pass keeps its speed; Tide that cannot run stays unable
        assertEquals(1f, new GpuFit.Slowdown(1.04f, 1f, 1f, 1f).pearl, 0.001f);
        assertEquals(-1f, slowdown.apply(new GpuFit.Cost(1f, -1f, -1f, 0.1f)).tideFirstMs, 0.001f);
        assertEquals(slowdown, GpuFit.Slowdown.decode(slowdown.encode()));
        assertEquals(GpuFit.Slowdown.NONE, GpuFit.Slowdown.decode(null));
    }

    @Test public void slowedWorkIsGreenOnlyWhenItFitsSlowedAndRedOnlyWhenNotEvenAtFullSpeed() {
        assertEquals(GpuFit.Fit.FITS, GpuFit.fit(0.5f, 0.8f));
        assertEquals(GpuFit.Fit.EDGE, GpuFit.fit(0.5f, 1.4f));
        assertEquals(GpuFit.Fit.EDGE, GpuFit.fit(1f, 2f));
        assertEquals(GpuFit.Fit.TOO_SLOW, GpuFit.fit(1.1f, 2.4f));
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
