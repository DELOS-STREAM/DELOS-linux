package com.limelight.shell.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.ps.PsPrefs
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.settings.SettingScopes.Scope
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.PlatformSide.PC
import com.limelight.shell.side.PlatformSide.PLAYSTATION
import com.limelight.shell.side.PlatformSide.XBOX
import com.limelight.xbox.XboxPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One layout for the three platforms: every row of it has a scope, and each platform shows what makes sense there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class SettingScopesTest {
    private val rows = SettingsLayout.sections.flatMap { it.keys }

    private fun titles(tab: SettingsTab, side: PlatformSide) = SettingsLayout.sections.filter { it.tab == tab && it.keys.any { key -> SettingScopes.on(key, side) } }.map { it.title }

    @Test fun everyRowHasAScopeAndEveryScopeARow() {
        val catalog = SettingsCatalog(ApplicationProvider.getApplicationContext<Context>()).visible.map { it.row }
        assertEquals("a new row needs an entry in SettingScopes", emptyList<String>(), (rows + catalog).filterNot(SettingScopes::known))
        for (side in PlatformSide.entries) for (key in rows) if (SettingScopes.global(key)) assertEquals(key, Scope.GLOBAL, SettingScopes.of(key, side))
        assertEquals("a row nobody shows", emptyList<String>(), rows.filter { key -> PlatformSide.entries.none { SettingScopes.on(key, it) } })
        assertEquals(rows.size, rows.toSet().size)
    }

    @Test fun aPlatformHasTheTabsAndSectionsItHasRowsFor() {
        fun tabs(side: PlatformSide) = SettingsTab.entries.filter { SettingsLayout.rows(it, side).isNotEmpty() }
        assertEquals(SettingsTab.entries - SettingsTab.ACCOUNT, tabs(PC))
        assertEquals(SettingsTab.entries - SettingsTab.ACCOUNT - SettingsTab.COVERS, tabs(PLAYSTATION))
        assertEquals(SettingsTab.entries - SettingsTab.COVERS, tabs(XBOX))
        val stream = listOf(R.string.settings_section_video, R.string.settings_section_timing, R.string.settings_section_network)
        assertEquals(stream, titles(SettingsTab.STREAM, PC))
        assertEquals(stream + R.string.ps_settings_section_internet, titles(SettingsTab.STREAM, PLAYSTATION))
        assertEquals(stream + R.string.xbox_side_cloud, titles(SettingsTab.STREAM, XBOX))
        assertEquals("a console has no list of its own", titles(SettingsTab.DISPLAY, PC), titles(SettingsTab.DISPLAY, XBOX))
        assertEquals(titles(SettingsTab.ABOUT, PC), titles(SettingsTab.ABOUT, PLAYSTATION))
    }

    @Test fun aConsoleHasNoRowItsStreamCannotUse() {
        for (key in listOf("list_pyrowave_chroma", "checkbox_full_range", "list_audio_config", "checkbox_low_latency_audio", "checkbox_gamepad_enable_battery_report",
            "checkbox_auto_invert_video_resolution", "checkbox_enable_fullexdisplay", "list_geranos_camera", "ui_palette", "ui_background", "checkbox_mouse_emulation"))
            for (side in listOf(PLAYSTATION, XBOX)) assertFalse("$key on $side", SettingScopes.on(key, side))
        assertEquals(listOf("page:gamepad", "page:rumble", "page:gyroscope", "page:geranos", "page:keyboard", "page:menu"), ControlsPages.on(XBOX).map { it.entry })
        assertEquals(listOf("checkbox_system_text_keyboard"), ControlsPages.on(PLAYSTATION).first { it.id == ControlsPages.KEYBOARD }.keys)
        assertFalse(PsPrefs.DUALSENSE_USB in ControlsPages.on(XBOX).flatMap { it.keys })
        // Its own bitrates follow the bitrate, its internet play in one section with the sign-out last
        val video = SettingsLayout.rows(SettingsTab.STREAM, PLAYSTATION)
        assertEquals(video.indexOf("seekbar_bitrate_kbps") + 1, video.indexOf(PsPrefs.AUTO_BITRATE))
        assertEquals(listOf(PsPrefs.INTERNET_PLAY, PsPrefs.INTERNET_HANDOVER, PsPrefs.PSN_SIGN_OUT), video.takeLast(3))
    }

    @Test fun oneRowMayHaveAnotherKeyOnAnotherPlatform() {
        assertEquals(XboxPrefs.SIZE, SettingScopes.keyOn("list_resolution", XBOX))
        assertEquals("list_resolution", SettingScopes.keyOn(XboxPrefs.SIZE, PC))
        assertEquals("checkbox_sound_on_device", SettingScopes.keyOn(PsPrefs.SOUND_ON_DEVICE, PC))
        assertEquals("list_fps", SettingScopes.keyOn("list_fps", XBOX))
        assertNull(SettingScopes.keyOn("checkbox_enable_hdr", XBOX))
        assertNull("a shared row is nobody's own", SettingScopes.keyOn("ui_dark", XBOX))
        assertEquals(listOf(PC, PLAYSTATION), SettingScopes.others(XboxPrefs.SIZE, XBOX))
        assertEquals(emptyList<PlatformSide>(), SettingScopes.others("ui_palette", PC))
    }

    /** A heading's icon is neither its tab's nor one of its rows'. */
    @Test fun everySectionHasAnIconOfItsOwn() {
        val icons = SettingsCatalog(ApplicationProvider.getApplicationContext<Context>()).visible.associate { it.row to it.icon }
        for (section in SettingsLayout.sections.filter { it.title != R.string.debug_advanced_label }) {
            // A page's only group stands without a heading
            if (section.tab == SettingsTab.CONTROLS && ControlsPages.ALL.none { page -> page.groups.any { it.title == section.title } }) continue
            val icon = SettingsLayout.icon(section.title)
            assertFalse("the tab's: $section", icon == section.tab.icon)
            assertEquals("a row's", emptyList<String>(), section.keys.filter { icons[it] == icon })
        }
        for (tab in SettingsTab.entries.filter { it != SettingsTab.CONTROLS })
            SettingsLayout.sections.filter { it.tab == tab }.map { SettingsLayout.icon(it.title) }.let { assertEquals(it.size, it.toSet().size) }
    }

    @Test fun aSectionsFirstRowKeepsItsHeadingInView() {
        fun heading(key: String) = com.limelight.shell.screens.sectionHeading(ApplicationProvider.getApplicationContext<Context>().resources, key)
        val rows = SettingsLayout.rows(SettingsTab.STREAM, PC)
        assertEquals(setOf("list_aspect_ratio", "frame_pacing", "checkbox_prevent_packet_loss"), com.limelight.shell.screens.firstOfSections(rows, ::heading))
    }

    @Test fun aGameChangesOnlyWhatAPcHas() {
        assertTrue(GameSettingsStore.ROW_KEYS.all { SettingScopes.on(it, PC) })
        assertFalse(GameSettingsStore.KEYS.any { it.startsWith("ps_") || it.startsWith("xbox_") })
    }
}
