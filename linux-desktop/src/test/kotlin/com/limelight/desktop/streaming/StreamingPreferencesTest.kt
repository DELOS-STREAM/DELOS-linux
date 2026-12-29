// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.input.SdlController
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.JsonSharedPreferences
import com.limelight.shell.platform.ShellText
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreamingPreferencesTest {
    // PreferenceConfiguration reads MoonBridge, whose class is lost for every later test when it is used before its library is there
    init { com.limelight.desktop.nativeapi.NativeMoonlightCore.load() }

    @Test fun persistedColourRangeReachesNativeConfiguration() = withPreferences { prefs, read ->
        assertEquals(false, NativeStream.streamRequest(read(), attachedPads = 0).fullRange)
        for (enabled in listOf(true, false, true)) {
            prefs.edit().putBoolean("checkbox_full_range", enabled).apply()
            val request = NativeStream.streamRequest(read(), attachedPads = 0)
            assertEquals(enabled, request.fullRange)
            val expected = if (enabled) "full" else "limited"
            assertTrue(NativeMoonlightCore.connectionSmoke(request.fullRange).contains("colorRange=$expected;"))
        }
    }

    @Test fun persistedBatteryToggleReachesNativeReportGate() = withPreferences { prefs, read ->
        assertTrue(read().enableBatteryReport)
        assertTrue(SdlController.initialize())
        try {
            for (enabled in listOf(false, true, false)) {
                prefs.edit().putBoolean("checkbox_gamepad_enable_battery_report", enabled).apply()
                SdlController.setPadOptions(read())
                assertEquals(enabled, SdlController.padRulesSmoke()!!.last() == 1)
            }
        } finally {
            SdlController.setPadOptions(true, false, false, 5, false, true)
            SdlController.close()
        }
    }

    @Test fun topAlignmentSurvivesFreshPreferenceLoads() = withPreferences { prefs, read ->
        assertEquals(false, read().alignDisplayTopCenter)
        for (enabled in listOf(true, false, true)) {
            prefs.edit().putBoolean("checkbox_enable_view_top_center", enabled).apply()
            assertEquals(enabled, read().alignDisplayTopCenter)
        }
    }

    @Test fun persistedMeteredBitrateAppliesOnlyToMeteredLaunches() = withPreferences { prefs, read ->
        prefs.edit().putInt("seekbar_bitrate_kbps", 20_000).apply()
        assertEquals(20_000, NativeStream.streamRequest(read(), attachedPads = 0).bitrateKbps)
        assertEquals(5_000, NativeStream.streamRequest(read(), attachedPads = 0, metered = true).bitrateKbps)
        prefs.edit().putInt("seekbar_metered_bitrate_kbps", 7_000).apply()
        assertEquals(7_000, NativeStream.streamRequest(read(), attachedPads = 0, metered = true).bitrateKbps)
        assertEquals(20_000, NativeStream.streamRequest(read(), attachedPads = 0, metered = false).bitrateKbps)
    }

    private fun withPreferences(test: (JsonSharedPreferences, () -> PreferenceConfiguration) -> Unit) {
        assertTrue(NativeMoonlightCore.load())
        val directory = Files.createTempDirectory("stream-prefs").toFile()
        try {
            val context = Context(directory, directory, ShellText("en"))
            val file = File(directory, "prefs.json")
            test(JsonSharedPreferences(file)) { PreferenceConfiguration.readPreferences(context, JsonSharedPreferences(file)) }
        } finally { directory.deleteRecursively() }
    }
}
