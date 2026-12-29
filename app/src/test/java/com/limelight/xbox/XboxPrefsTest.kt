package com.limelight.xbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.ps.PsPrefs
import com.limelight.shell.ps.PsSettingsTab
import com.limelight.shell.xbox.XboxSettingsTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.limelight.shadows.ShadowMoonBridge::class])
class XboxPrefsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val prefs get() = XboxPrefs.prefs(context)

    @Test fun aNewFileHoldsWhatAConsoleStreams() {
        assertEquals(listOf("auto", "2560x1440", "60", "neverh265"), listOf(XboxPrefs.SIZE, "list_resolution", "list_fps", "video_format").map { prefs.getString(it, null) })
        assertFalse(prefs.getBoolean("checkbox_enable_hdr", true))
        assertTrue(prefs.getBoolean("checkbox_vibrate_fallback", false))
        assertEquals("nothing is asked of the console, and the bitrate follows the network",
            XboxStreamSettings(bitsPerSecond = 30_000_000, automaticBitrate = true, visibleLossOnly = true), XboxStreamSettings.of(prefs, metered = false))
    }

    @Test fun everyStreamSettingReachesTheStream() {
        XboxPrefs.setSize(prefs, "1440")
        assertEquals("2560x1440", prefs.getString("list_resolution", null))
        assertEquals(XboxWantedPicture(2560, 1440, 60, "1440"), XboxStreamSettings.of(prefs, false).picture)
        XboxPrefs.setSize(prefs, "720")
        prefs.edit().putString("list_fps", "30").putBoolean(PsPrefs.AUTO_BITRATE, false).putInt("seekbar_bitrate_kbps", 25_000)
            .putBoolean(PsPrefs.VISIBLE_LOSS, false).putBoolean(PsPrefs.KEYFRAME_ON_LOSS, true).putString(PsPrefs.VIDEO_QUEUE, "many").commit()
        assertEquals(XboxStreamSettings(bitsPerSecond = 25_000_000, automaticBitrate = false, visibleLossOnly = false, keyframeAtGap = true, videoQueue = 8,
            picture = XboxWantedPicture(1280, 720, 30, "720HQ")), XboxStreamSettings.of(prefs, false))
        prefs.edit().putBoolean(PsPrefs.AUTO_BITRATE, true).commit()
        assertEquals("automatic goes no higher than the size needs", 10_000_000, XboxStreamSettings.of(prefs, false).bitsPerSecond)
        XboxPrefs.setSize(prefs, "auto")
        assertEquals("only the rate is limited", XboxWantedPicture(2560, 1440, 30, "Auto"), XboxStreamSettings.of(prefs, false).picture)
    }

    @Test fun theHighQualityTierIsAskedForAndTheStoredSizeStays() {
        assertEquals(listOf("Auto", "720HQ", "1080HQ", "1440"), XboxPrefs.SIZES.map { size ->
            XboxPrefs.setSize(prefs, size)
            assertEquals(size, prefs.getString("xbox_resolution", null))
            XboxQuality.tier(size)
        })
    }

    @Test fun theBitratesZonesEndWhereTheTiersDo() {
        val bitrate = XboxSettingsTab.KIND.bitrate
        assertEquals(listOf(5 to 8, 12 to 18, 20 to 30), listOf(720, 1080, 1440).map { bitrate.sure(it) / 1000 to bitrate.reported(it) / 1000 })
        assertEquals("nothing to unlock", listOf(30_000, 30_000), listOf(bitrate.most(false), bitrate.most(true)))
        assertEquals(30_000, com.limelight.shell.ps.PsSettingsLogic.bitrate(50_000, bitrate.most(false)))
        assertEquals("what is sure is never above what is automatic", emptyList<String>(), XboxPrefs.SIZES.drop(1).filter { bitrate.reported(it.toInt()) > XboxPrefs.autoCeilingKbps(it) })
    }

    @Test fun aTierUnderTestIsLimitedByNothingElse() {
        XboxPrefs.setSize(prefs, "720")
        XboxQuality.trial = "1080"
        try {
            val tried = XboxQuality.tried(XboxStreamSettings.of(prefs, false))
            assertEquals(XboxWantedPicture(1920, 1080, 60, "1080") to 30_000_000, tried.picture to tried.bitsPerSecond)
            assertFalse(tried.automaticBitrate)
            assertEquals("a metered network keeps its limit", 5_000_000, XboxQuality.tried(XboxStreamSettings.of(prefs, true), metered = true).bitsPerSecond)
        } finally { XboxQuality.trial = null }
        assertEquals("720HQ", XboxQuality.tried(XboxStreamSettings.of(prefs, false)).picture!!.alias)
    }

    /** The classic key says what really comes, so that the decoder's limits and the loader speak of the right size. */
    @Test fun anOlderFileOfAnAutomaticSizeLearnsWhatTheConsoleSends() {
        prefs.edit().putString("list_resolution", "1920x1080").commit()
        val config = com.limelight.preferences.PreferenceConfiguration.readPreferences(context, prefs)
        assertEquals(2560 to 1440, config.width to config.height)
        val h264 = setOf(com.limelight.shell.settings.VideoCodec.H264)
        val mode = com.limelight.shell.settings.VideoMode.of(h264.single(), false, 2560, 1440, 60f)
        val decoder = com.limelight.shell.settings.VideoDecoder("c2.test.avc", h264.single(), false) { null }
        fun store() = com.limelight.shell.settings.DecoderLimitsStore(context, listOf(decoder), "test/1") { 1_000_000L }
        store().record(mode, started = false)
        val toast = com.limelight.binding.video.DecoderFallback(context, config, h264, store()).atStart()
        assertTrue(toast, "1920 × 1080" in toast!!)
        assertEquals("the size that is then asked for", "1080", XboxPrefs.sizeWithin(prefs, config.height))
    }

    @Test fun theSizeAskedForNeverGoesOverTheDecodersAndKeepsThePlayers() {
        fun within(size: String, height: Int): String { XboxPrefs.setSize(prefs, size); return XboxPrefs.sizeWithin(prefs, height) }
        assertEquals(listOf("auto", "1080", "720", "720"), listOf(1440, 1080, 900, 360).map { within("auto", it) })
        assertEquals(listOf("1080", "1080", "720"), listOf(1440, 1080, 720).map { within("1080", it) })
    }

    @Test fun aMeteredNetworkHasItsOwnBitrate() {
        fun bitrate(metered: Boolean) = XboxStreamSettings.of(prefs, metered).let { it.bitsPerSecond to it.automaticBitrate }
        prefs.edit().putBoolean(PsPrefs.AUTO_BITRATE, false).putInt("seekbar_bitrate_kbps", 45_000).putInt(PsPrefs.METERED_BITRATE, 7_000).commit()
        assertEquals(7_000_000 to true, bitrate(true))
        prefs.edit().putBoolean(PsPrefs.METERED_AUTO_BITRATE, false).commit()
        assertEquals(7_000_000 to false, bitrate(true))
        assertEquals("an older file has more than any XBOX sends", 30_000_000 to false, bitrate(false))
    }

    @Test fun theAudioBufferKeepsItsTimeWhateverAFrameLasts() {
        assertEquals(listOf(1 to 4, 2 to 5, 3 to 6), listOf("low", "normal", "high").map { prefs.edit().putString(PsPrefs.AUDIO_BUFFER, it).commit(); XboxPrefs.audioBuffer(prefs, 20) })
        assertEquals(6 to 12, XboxPrefs.audioBuffer(prefs, 10))
        assertEquals("the way to the cloud is less even", listOf(2 to 5, 2 to 5, 4 to 7), listOf("low", "normal", "high").map {
            prefs.edit().putString(PsPrefs.AUDIO_BUFFER, it).commit(); XboxPrefs.audioBuffer(prefs, 20, internet = true) })
    }

    @Test fun aPacingAConsoleCannotHaveGoesBackToTheDefault() {
        XboxPrefs.prefs(context).edit().putString("frame_pacing", "phase-lock").commit()
        assertFalse(XboxPrefs.prefs(context).contains("frame_pacing"))
        for ((stored, now) in mapOf("warp" to "latency", "warp2" to "latency", "cap-fps" to "smoothness", "balanced" to "balanced", "fast-vsync" to "fast-vsync")) {
            prefs.edit().putString("frame_pacing", stored).commit()
            repeat(2) { assertEquals(stored, now, prefs.getString("frame_pacing", null)) }
        }
        assertEquals(setOf("latency", "balanced", "smoothness", "fast-vsync"), XboxSettingsTab.KIND.allowed["frame_pacing"])
    }

    @Test fun everyClassicRowIsASettingOfTheApp() {
        val known = Regex("android:key=\"([^\"]+)\"").findAll(File("src/main/res/xml/preferences.xml").readText()).map { it.groupValues[1] }.toSet()
        val rows = com.limelight.shell.xbox.XboxSettingsTab.entries.flatMap { tab -> tab.sections.flatMap { it.keys } }
        assertEquals(rows.size, rows.toSet().size)
        for (key in rows) if (!key.startsWith("xbox_") && !key.startsWith("ps_") && key != "gpu_benchmark_run" && key != "ui_edge_blur") assertTrue(key, key in known)
    }

    @Test fun theMicrophoneIsARowOfTheSoundAndOffByDefault() {
        assertTrue(PsPrefs.MICROPHONE in XboxSettingsTab.AUDIO.sections.flatMap { it.keys })
        assertFalse(XboxPrefs.prefs(context).getBoolean(PsPrefs.MICROPHONE, false))
    }

    @Test fun theRowsAreThePlayStationsWithoutWhatAnXboxCannotDo() {
        fun rows(tab: PsSettingsTab) = tab.sections.flatMap { it.keys }
        for (tab in XboxSettingsTab.entries) {
            val like = tab.like ?: continue
            val own = tab.sections.flatMap { it.keys }
            assertEquals("$tab has only its own rows beside them", emptyList<String>(), own.filter { !it.startsWith("xbox_") && it !in rows(like) })
            assertEquals("$tab misses a row without a reason", emptyList<String>(), rows(like).filter { it !in own && it !in XboxSettingsTab.KIND.hidden })
        }
        assertEquals("the account comes last", XboxSettingsTab.ACCOUNT, XboxSettingsTab.entries.last())
        assertEquals(PsSettingsTab.entries.toSet(), XboxSettingsTab.entries.mapNotNull { it.like }.toSet())
    }

    @Test fun aTabWithoutARowOnThisDeviceIsLeftOut() {
        assertEquals(XboxSettingsTab.entries.toList(), XboxSettingsTab.visible(emptySet()))
        val ambient = com.limelight.binding.video.AmbientSettings.KEYS.toSet() + "ui_edge_blur"
        assertEquals(XboxSettingsTab.entries - XboxSettingsTab.APPEARANCE, XboxSettingsTab.visible(ambient))
    }

    @Test fun aRowComesBackToItsTab() {
        assertEquals(com.limelight.shell.Screen.XboxSettings("PICTURE", "gpu_benchmark_run"), XboxSettingsTab.KIND.settings(PsSettingsTab.PICTURE.name, "gpu_benchmark_run"))
    }
}
