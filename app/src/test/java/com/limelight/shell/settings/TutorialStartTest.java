package com.limelight.shell.settings;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TutorialStartTest {
    @Test public void existingUserGetsTheNewTutorialOnAPlainStart() {
        assertTrue(TutorialStart.shouldShow(false, true, false));
    }

    @Test public void completionOrSkipSuppressesFutureStarts() {
        assertFalse(TutorialStart.shouldShow(true, true, false));
    }

    @Test public void freshInstallKeepsItsExistingFirstRunFlow() {
        assertFalse(TutorialStart.shouldShow(false, false, false));
    }

    @Test public void streamEntryDefersWithoutConsumingTheOffer() {
        assertFalse(TutorialStart.shouldShow(false, true, true));
        assertTrue(TutorialStart.shouldShow(false, true, false));
    }

    /** 1.7.0's tutorial (owner, 2026-12-16): a player who finished or skipped the first one sees the new one once. */
    @Test public void anUpgradeFromTheFirstTutorialShowsTheNewOneOnce() {
        int upgraded = TutorialStore.Companion.versionOf(0, true);
        assertTrue(upgraded < TutorialStore.CURRENT);
        assertTrue(TutorialStart.shouldShow(upgraded >= TutorialStore.CURRENT, true, false));
        // After it, the stored version is the current one: never again
        int after = TutorialStore.Companion.versionOf(TutorialStore.CURRENT, true);
        assertFalse(TutorialStart.shouldShow(after >= TutorialStore.CURRENT, true, false));
    }

    @Test public void aFreshInstallHasSeenNothingAndKeepsTheFirstRunFlow() {
        int fresh = TutorialStore.Companion.versionOf(0, false);
        assertTrue(fresh == 0);
        // No profile yet: the first run's own flow (intro, profile, tutorial) runs it, not the start offer
        assertFalse(TutorialStart.shouldShow(false, false, false));
    }

    @Test public void changingProfilesDoesNotReviveACompletedTutorial() {
        assertFalse(TutorialStart.shouldShow(true, false, false));
        assertFalse(TutorialStart.shouldShow(true, true, false));
    }
}
