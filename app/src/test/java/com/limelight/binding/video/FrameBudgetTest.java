package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.limelight.preferences.UpscalerMode;

import java.util.Map;

import org.junit.Test;

/** The frame budget rule (FrameBudget): more than 5 % missed over at least 30 measured seconds misses it. */
public class FrameBudgetTest {
    private static final String TIDE = FrameBudget.combination(60f, true, UpscalerMode.PEARL, 1, 2);

    /** [seconds] one-second windows of [expected] frames with [missed] of them not shown. */
    private static void windows(FrameBudget.Tally tally, String combination, int seconds, int expected, int missed, boolean supersampled) {
        for (int i = 0; i < seconds; i++) tally.add(combination, 1f, expected, missed, supersampled);
    }

    @Test
    public void moreThanFivePercentMissedOverThirtySecondsMissesTheBudget() {
        FrameBudget.Tally tally = new FrameBudget.Tally();
        windows(tally, TIDE, 30, 120, 7, true);
        FrameBudget.Verdict verdict = tally.verdicts().get(TIDE);
        assertFalse(verdict.kept);
        assertTrue(verdict.supersampled);
    }

    @Test
    public void fivePercentOrLessKeepsTheBudget() {
        FrameBudget.Tally tally = new FrameBudget.Tally();
        windows(tally, TIDE, 40, 120, 6, false);
        assertTrue(tally.verdicts().get(TIDE).kept);
    }

    @Test
    public void aShortRunGivesNoVerdict() {
        FrameBudget.Tally tally = new FrameBudget.Tally();
        windows(tally, TIDE, 29, 120, 60, false);
        assertTrue(tally.verdicts().isEmpty());
    }

    @Test
    public void quietWindowsNeitherCountNorDilute() {
        FrameBudget.Tally tally = new FrameBudget.Tally();
        windows(tally, TIDE, 20, 120, 12, false);
        // A paused stream: few frames, all of them shown, for minutes
        windows(tally, TIDE, 300, 10, 0, false);
        assertTrue(tally.verdicts().isEmpty());
        windows(tally, TIDE, 10, 120, 12, false);
        assertFalse(tally.verdicts().get(TIDE).kept);
    }

    @Test
    public void aLiveChangeStartsAnotherCombination() {
        FrameBudget.Tally tally = new FrameBudget.Tally();
        String plain = FrameBudget.combination(60f, true, UpscalerMode.PEARL, 1, 1);
        windows(tally, TIDE, 30, 120, 20, true);
        windows(tally, plain, 30, 60, 0, true);
        Map<String, FrameBudget.Verdict> verdicts = tally.verdicts();
        assertFalse(verdicts.get(TIDE).kept);
        assertTrue(verdicts.get(plain).kept);
    }

    @Test
    public void theCombinationNamesTheOutputRateAndEverySettingThatCosts() {
        assertEquals("120hz-pearl-ss2-tide2", FrameBudget.combination(60f, true, UpscalerMode.PEARL, 2, 2));
        // Supersampling is only Pearl's: Sharpen only and an upscaler that is off have none
        assertEquals("60hz-sharpen-ss0-tide1", FrameBudget.combination(60f, true, UpscalerMode.SHARPEN_ONLY, 2, 1));
        assertEquals("120hz-off-ss0-tide2", FrameBudget.combination(60f, false, UpscalerMode.PEARL, 2, 2));
    }
}
