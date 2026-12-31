// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.geranos.GeranosMigration
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.profiles.ProfilesManager
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the on-screen gamepad of 1.7 left in the desktop's files: the switch and the opacity become DELOS Geranos', the rest goes. */
class GeranosMigrationDesktopTest {
    private val home: File = Files.createTempDirectory("geranos-migration").toFile()

    /** The files as a newly started DELOS reads them. */
    private fun start() = Context(home, home, ShellText("en"))

    /** The stream profiles of the whole process: a profile this test leaves active would give every later test its values. */
    private val streamProfiles = ProfilesManager.getInstance()
    private val profilesBefore = streamProfiles.profiles.map { it.uuid }
    private val activeBefore = streamProfiles.active?.uuid

    @AfterTest fun cleanUp() {
        streamProfiles.profiles.map { it.uuid }.filter { it !in profilesBefore }.forEach(streamProfiles::delete)
        streamProfiles.setActive(activeBefore)
        home.deleteRecursively()
    }

    @Test fun theOldGamepadsSettingsGoOverOnceAndItsLayoutsGo() {
        val before = start()
        val profiles = ProfileStore(before)
        val player = profiles.create("One", 0)
        profiles.streamProfiles.close()
        fun Context.profile() = getSharedPreferences("ui_profile_${player.id}", Context.MODE_PRIVATE)
        before.profile().edit().remove(GeranosPrefs.ENABLED).remove(GeranosPrefs.OPACITY).putBoolean("checkbox_show_onscreen_controls", true).putInt("seekbar_osc_opacity", 40)
            .putBoolean("checkbox_hide_osc_when_has_gamepad", true).commit()
        for (name in listOf("OSC", "ui_layout_${player.id}_OSC")) before.getSharedPreferences(name, Context.MODE_PRIVATE).edit().putString("1", "{}").commit()

        val now = start().also(GeranosMigration::run)
        assertTrue(now.profile().getBoolean(GeranosPrefs.ENABLED, false))
        assertEquals(40, now.profile().getInt(GeranosPrefs.OPACITY, 0))
        assertNull(now.profile().all.keys.firstOrNull { "osc" in it.lowercase() || it == "checkbox_show_onscreen_controls" })
        for (name in listOf("OSC", "ui_layout_${player.id}_OSC")) assertFalse(File(home, "shared_prefs/$name.json").exists(), name)

        // 120 % on a touch computer's 13 inch panel (286 x 179 mm, 1440 x 900 dp) stays as large in the hand: 100 % is 1.48 times as large there now
        assertEquals(1.48f, GeranosControls.base(900, 179f / 900), .01f)
        assertEquals(1f, GeranosControls.base(800, 95f / 800), 0f, "a Steam Deck's screen")

        // The player's later choice stays
        now.profile().edit().putBoolean(GeranosPrefs.ENABLED, false).commit()
        val later = start().also(GeranosMigration::run)
        assertFalse(later.profile().getBoolean(GeranosPrefs.ENABLED, true))
    }
}
