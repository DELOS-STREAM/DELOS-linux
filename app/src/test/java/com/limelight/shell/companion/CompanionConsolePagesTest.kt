package com.limelight.shell.companion

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.ps.PsPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the page of a paired console says about its streams, from the settings its model really uses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CompanionConsolePagesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun card(ps5: Boolean, internet: Boolean? = true) = ConsoleCard.of("id", "Console", ps5, PsPrefs.prefs(context, ps5), internet)

    @Test fun aNewPs5StreamsItsDefaults() {
        val card = card(ps5 = true)
        assertEquals("1080p", card.resolution)
        assertEquals("60 FPS", card.fps)
        assertEquals("HEVC", card.codec)
        assertEquals(true, card.internet)
    }

    @Test fun aPs4NeverClaimsWhatItCannotStream() {
        // Even with a PS5's values in its file
        PsPrefs.prefs(context, false).edit().putString("video_format", "forceh265").putBoolean("checkbox_enable_hdr", true).commit()
        val card = card(ps5 = false)
        assertEquals("H.264", card.codec)
        assertFalse(card.hdr)
        assertNull("internet play is a PS5's", card.internet)
        assertEquals("720p", card.resolution)
    }

    @Test fun thePageFollowsWhatTheUserSet() {
        PsPrefs.prefs(context, true).edit().putString("list_resolution", "1280x720").putString("list_fps", "30").putString("video_format", "neverh265").putBoolean("checkbox_enable_hdr", true).commit()
        val card = card(ps5 = true, internet = null)
        assertEquals(listOf("720p", "30 FPS", "H.264"), listOf(card.resolution, card.fps, card.codec))
        assertTrue(card.hdr)
        assertNull(card.internet)
    }
}
