package com.limelight.ps

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A PS4 and a PS5 keep their own PlayStation settings (#180). */
@RunWith(RobolectricTestRunner::class)
class PsPrefsModelTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before fun clean() {
        for (file in listOf(PsPrefs.FILE, PsPrefs.FILE_PS4, "ps_consoles")) context.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun aPs4StartsFromThePs5SettingsWithWhatAPs4Streams() {
        PsPrefs.prefs(context, ps5 = true).edit()
            .putBoolean(PsPrefs.SWAP_CHANNELS, true)
            .putInt(PsPrefs.GYRO_AIM_H, 150)
            .putBoolean("checkbox_enable_hdr", true)
            .commit()
        val ps4 = PsPrefs.prefs(context, ps5 = false)
        // What is not about the picture carries over
        assertEquals(true, ps4.getBoolean(PsPrefs.SWAP_CHANNELS, false))
        assertEquals(150, ps4.getInt(PsPrefs.GYRO_AIM_H, 0))
        // The picture is a PS4's: 720p, H.264, no HDR, the bitrate for 720p
        assertEquals("1280x720", ps4.getString("list_resolution", null))
        assertEquals("neverh265", ps4.getString("video_format", null))
        assertFalse(ps4.getBoolean("checkbox_enable_hdr", true))
        assertEquals(PsPrefs.idealBitrateKbps(720), ps4.getInt("seekbar_bitrate_kbps", 0))
    }

    @Test fun eachModelKeepsItsOwnChangesAfterTheFirstTime() {
        val ps4 = PsPrefs.prefs(context, ps5 = false)
        ps4.edit().putString("list_fps", "30").commit()
        PsPrefs.prefs(context, ps5 = true).edit().putString("list_fps", "60").putBoolean(PsPrefs.SWAP_CHANNELS, true).commit()
        val again = PsPrefs.prefs(context, ps5 = false)
        assertEquals("30", again.getString("list_fps", null))
        // A later PS5 change is not copied again
        assertFalse(again.getBoolean(PsPrefs.SWAP_CHANNELS, false))
        assertEquals("60", PsPrefs.prefs(context, ps5 = true).getString("list_fps", null))
    }

    @Test fun aConsoleNoLongerPairedUsesThePs5Settings() {
        PsPrefs.prefs(context, ps5 = true).edit().putString("list_fps", "60").commit()
        PsPrefs.prefs(context, ps5 = false).edit().putString("list_fps", "30").commit()
        assertEquals("60", PsPrefs.forConsole(context, "gone").getString("list_fps", null))
        assertEquals("60", PsPrefs.forConsole(context, null).getString("list_fps", null))
    }

    /** What one congestion report tells the console for 100 units received, 10 missing, 2 of them beyond FEC (#190). */
    @Test fun theBitrateSettingsDecideWhatTheConsoleIsToldAboutLoss() {
        val prefs = PsPrefs.prefs(context, ps5 = true)
        fun told() = PsPrefs.lossReport(prefs, metered = false).counts(received = 100, measured = 10, visible = 2)
        // Automatic, the default: only the loss the picture shows
        assertEquals(100 to 2, told())
        prefs.edit().putBoolean(PsPrefs.VISIBLE_LOSS, false).commit()
        assertEquals(100 to 10, told())
        // A fixed bitrate: the loss held at 3 %
        prefs.edit().putBoolean(PsPrefs.AUTO_BITRATE, false).commit()
        assertEquals(100 to 3, told())
    }

    /** Home and metered networks keep their own choice of automatic or fixed bitrate (owner, 2026-12-12). */
    @Test fun aMeteredNetworkHasItsOwnAutomaticBitrateChoice() {
        val prefs = PsPrefs.prefs(context, ps5 = true)
        // Defaults: automatic everywhere
        assertTrue(PsPrefs.autoBitrate(prefs, metered = false))
        assertTrue(PsPrefs.autoBitrate(prefs, metered = true))
        // Fixed at home, automatic on mobile data: the metered session is told the loss, the home one holds it
        prefs.edit().putBoolean(PsPrefs.AUTO_BITRATE, false).commit()
        assertFalse(PsPrefs.autoBitrate(prefs, metered = false))
        assertTrue(PsPrefs.autoBitrate(prefs, metered = true))
        assertEquals(100 to 3, PsPrefs.lossReport(prefs, metered = false).counts(received = 100, measured = 10, visible = 2))
        assertEquals(100 to 2, PsPrefs.lossReport(prefs, metered = true).counts(received = 100, measured = 10, visible = 2))
        // Automatic at home, fixed on mobile data
        prefs.edit().putBoolean(PsPrefs.AUTO_BITRATE, true).putBoolean(PsPrefs.METERED_AUTO_BITRATE, false).commit()
        assertTrue(PsPrefs.autoBitrate(prefs, metered = false))
        assertFalse(PsPrefs.autoBitrate(prefs, metered = true))
        assertEquals(100 to 3, PsPrefs.lossReport(prefs, metered = true).counts(received = 100, measured = 10, visible = 2))
    }
}
