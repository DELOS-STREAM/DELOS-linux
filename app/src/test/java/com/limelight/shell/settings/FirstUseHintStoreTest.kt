package com.limelight.shell.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.ui.FirstUseHints
import com.limelight.shell.ui.HintKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The stream menu's tour goes on where a closed menu paused it, ends for good, and a replayed tutorial starts it over. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class FirstUseHintStoreTest {
    private lateinit var store: FirstUseHintStore

    @Before fun setUp() {
        store = FirstUseHintStore(ApplicationProvider.getApplicationContext<Context>())
        store.resetAll()
    }

    @Test fun aPausedTourGoesOnAtItsStepInANewStore() {
        assertEquals(0, store.step(HintKind.STREAM_MENU))
        store.pause(HintKind.STREAM_MENU, 4)
        val reopened = FirstUseHintStore(ApplicationProvider.getApplicationContext<Context>())
        assertEquals(4, reopened.step(HintKind.STREAM_MENU))
        assertEquals(0, reopened.step(HintKind.HOME))
        assertFalse(reopened.done(HintKind.STREAM_MENU))
    }

    @Test fun aFinishedHintIsDoneAndNoLongerShows() {
        store.finish(HintKind.STREAM_MENU)
        assertTrue(store.done(HintKind.STREAM_MENU))
        assertFalse(store.shows(HintKind.STREAM_MENU))
        assertFalse(store.done(HintKind.GUIDE))
    }

    @Test fun theGuideHintStopsAfterItsShowings() {
        repeat(FirstUseHints.MAX_SHOWINGS) {
            assertTrue(store.shows(HintKind.GUIDE))
            store.shown(HintKind.GUIDE)
        }
        assertFalse(store.shows(HintKind.GUIDE))
        assertFalse(store.done(HintKind.GUIDE))
    }

    @Test fun replayingTheTutorialStartsTheTourOver() {
        store.pause(HintKind.STREAM_MENU, 6)
        store.finish(HintKind.STREAM_MENU)
        store.resetAll()
        assertEquals(0, store.step(HintKind.STREAM_MENU))
        assertFalse(store.done(HintKind.STREAM_MENU))
        assertTrue(store.shows(HintKind.GUIDE))
    }
}
