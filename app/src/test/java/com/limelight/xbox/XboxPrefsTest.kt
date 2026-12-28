package com.limelight.xbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class XboxPrefsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun aNewFileHoldsWhatAConsoleStreams() {
        val prefs = XboxPrefs.prefs(context)
        assertEquals(listOf("1920x1080", "60", "neverh265"), listOf("list_resolution", "list_fps", "video_format").map { prefs.getString(it, null) })
        assertFalse(prefs.getBoolean("checkbox_enable_hdr", true))
        assertFalse(prefs.getBoolean(XboxPrefs.EXPERIMENTAL_1440P, false))
    }

    @Test fun theExperimentalSizeIsWhatTheStreamReadsAndSurvivesARestart() {
        XboxPrefs.set1440p(XboxPrefs.prefs(context), true)
        assertEquals("2560x1440", XboxPrefs.prefs(context).getString("list_resolution", null))
        XboxPrefs.set1440p(XboxPrefs.prefs(context), false)
        assertEquals("1920x1080", XboxPrefs.prefs(context).getString("list_resolution", null))
    }

    @Test fun aPacingAConsoleCannotHaveGoesBackToTheDefault() {
        XboxPrefs.prefs(context).edit().putString("frame_pacing", "phase-lock").commit()
        assertFalse(XboxPrefs.prefs(context).contains("frame_pacing"))
        XboxPrefs.prefs(context).edit().putString("frame_pacing", "balanced").commit()
        assertEquals("balanced", XboxPrefs.prefs(context).getString("frame_pacing", null))
    }

    @Test fun everyClassicRowIsASettingOfTheApp() {
        val known = Regex("android:key=\"([^\"]+)\"").findAll(File("src/main/res/xml/preferences.xml").readText()).map { it.groupValues[1] }.toSet()
        val rows = com.limelight.shell.xbox.XboxSettingsTab.entries.flatMap { tab -> tab.sections.flatMap { it.keys } }
        assertEquals(rows.size, rows.toSet().size)
        for (key in rows) if (!key.startsWith("xbox_")) assertTrue(key, key in known)
    }
}
