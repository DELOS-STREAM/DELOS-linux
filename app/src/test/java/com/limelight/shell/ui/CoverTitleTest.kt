package com.limelight.shell.ui

import com.limelight.shell.screens.HomeCompact
import com.limelight.shell.screens.StartFit
import com.limelight.shell.screens.TutorialCovers
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverTitleTest {
    @Test fun aPcCardsCoversAreTooSmallForATitleAndTheLibrarysAreNot() {
        assertFalse(CoverTitle.shown(StartFit.CARD_COVER_H * 2f / 3f))
        assertTrue(CoverTitle.shown(HomeCompact.TILE * .5f))
        assertTrue(CoverTitle.shown(HomeCompact.TILE * TutorialCovers.ROW))
    }
}
