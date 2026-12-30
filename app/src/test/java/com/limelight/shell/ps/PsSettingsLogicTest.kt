package com.limelight.shell.ps

import com.limelight.R
import com.limelight.ps.PsPrefs
import org.junit.Assert.*
import org.junit.Test

class PsSettingsLogicTest {
    @Test fun `PS4 and PS5 share console stream choices and exclude PC-only formats`() {
        assertEquals(setOf("640x360", "1280x720", "1920x1080"), PsSettingsLogic.allowed["list_resolution"])
        assertEquals(setOf("30", "60"), PsSettingsLogic.allowed["list_fps"])
        assertEquals(setOf("neverh265", "forceh265"), PsSettingsLogic.allowed["video_format"])
        assertEquals(setOf("latency", "balanced", "smoothness", "fast-vsync"), PsSettingsLogic.allowed["frame_pacing"])
    }

    @Test fun `bitrate defaults and bounds follow the unlock switch`() {
        assertEquals(2000, PsSettingsLogic.bitrate(null, PsSettingsLogic.maxBitrate(false)))
        assertEquals(2000, PsSettingsLogic.bitrate("bad", PsSettingsLogic.maxBitrate(true)))
        assertEquals(2000, PsSettingsLogic.bitrate(-1, PsSettingsLogic.maxBitrate(false)))
        assertEquals(50000, PsSettingsLogic.bitrate(200000, PsSettingsLogic.maxBitrate(false)))
        assertEquals(100000, PsSettingsLogic.bitrate(Int.MAX_VALUE, PsSettingsLogic.maxBitrate(true)))
        assertEquals(30000, PsSettingsLogic.bitrate(30000L, PsSettingsLogic.maxBitrate(false)))
        assertEquals(50000, PsSettingsLogic.maxBitrate(false))
        assertEquals(100000, PsSettingsLogic.maxBitrate(true))
        assertEquals(50000, PsSettingsLogic.relockedBitrate(200000, false))
        assertEquals(100000, PsSettingsLogic.relockedBitrate(200000, true))
        assertEquals(80000, PsSettingsLogic.relockedBitrate(80000, true))
        assertEquals(30000, PsSettingsLogic.relockedBitrate(30000, false))
        assertEquals(0, PsSettingsLogic.relockedBitrate(0, false))
    }

    @Test fun `gyro rows clamp corrupt values but retain axis specific defaults`() {
        assertEquals(100, PsSettingsLogic.gyro(null, 100))
        assertEquals(180, PsSettingsLogic.gyro("bad", 180))
        assertEquals(25, PsSettingsLogic.gyro(Int.MIN_VALUE, 100))
        assertEquals(300, PsSettingsLogic.gyro(Int.MAX_VALUE, 180))
        assertEquals(150, PsSettingsLogic.gyro(150, 100))
    }

    @Test fun `unknown choice selects first and both navigation directions wrap`() {
        val options = listOf("few", "normal", "many")
        assertEquals(0, PsSettingsLogic.choiceIndex(options, "unknown"))
        assertEquals(1, PsSettingsLogic.choiceIndex(options, "normal"))
        assertEquals(2, PsSettingsLogic.nextChoice(0, -1, 3))
        assertEquals(0, PsSettingsLogic.nextChoice(2, 1, 3))
        assertEquals(1, PsSettingsLogic.nextChoice(0, 1, 3))
    }

    @Test fun `the metered bitrate caps a session only on a metered network`() {
        assertEquals(PsPrefs.METERED_BITRATE_DEFAULT_KBPS, PsSettingsLogic.meteredBitrate(null))
        assertEquals(PsPrefs.MIN_BITRATE_KBPS, PsSettingsLogic.meteredBitrate(500))
        assertEquals(PsPrefs.MAX_BITRATE_KBPS, PsSettingsLogic.meteredBitrate(900_000))
        // A fixed bitrate or the automatic ceiling, whichever is set, is held to the metered value; never raised to it
        assertEquals(5_000, PsPrefs.sessionBitrateKbps(30_000, metered = true, meteredKbps = 5_000))
        assertEquals(3_000, PsPrefs.sessionBitrateKbps(3_000, metered = true, meteredKbps = 5_000))
        assertEquals(30_000, PsPrefs.sessionBitrateKbps(30_000, metered = false, meteredKbps = 5_000))
    }

    @Test fun `a session's automatic bitrate is the metered choice on a metered network and the home choice elsewhere`() {
        for (auto in listOf(false, true)) for (meteredAuto in listOf(false, true)) {
            assertEquals(auto, PsPrefs.sessionAutoBitrate(auto, meteredAuto, metered = false))
            assertEquals(meteredAuto, PsPrefs.sessionAutoBitrate(auto, meteredAuto, metered = true))
        }
        // What the notice tells: 5 Mbit/s is 2.25 GB in an hour
        assertEquals(2.25, PsPrefs.gigabytesPerHour(5_000), 1e-9)
    }

    @Test fun `the internet play switch reuses a kept sign-in and opens the sign-in only without one`() {
        var calls = ""
        fun switch(want: Boolean, signedIn: Boolean, accepted: Boolean) =
            PsSettingsLogic.switchInternetPlay(want, signedIn, { calls += "on "; accepted }, { calls += "off " })
        // Off keeps the sign-in: only turned off, never signed out
        assertEquals(PsSettingsLogic.InternetSwitch.OFF, switch(false, signedIn = true, accepted = true))
        assertEquals("off ", calls)
        // On with a kept sign-in PSN still accepts: no sign-in screen
        calls = ""
        assertEquals(PsSettingsLogic.InternetSwitch.ON, switch(true, signedIn = true, accepted = true))
        assertEquals("on ", calls)
        // PSN refused the kept sign-in: the sign-in screen
        assertEquals(PsSettingsLogic.InternetSwitch.SIGN_IN, switch(true, signedIn = true, accepted = false))
        // Never signed in: the sign-in screen at once, PSN not asked
        calls = ""
        assertEquals(PsSettingsLogic.InternetSwitch.SIGN_IN, switch(true, signedIn = false, accepted = true))
        assertEquals("", calls)
    }
}
