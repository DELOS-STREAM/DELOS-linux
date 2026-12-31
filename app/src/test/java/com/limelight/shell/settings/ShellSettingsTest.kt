package com.limelight.shell.settings

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.PyroWaveBitrate
import com.limelight.profiles.ProfilesManager
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.GlobalKeys
import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import com.limelight.R
import com.limelight.shell.screens.SettingsItem
import com.limelight.shell.screens.searchSettings
import com.limelight.shell.screens.settingSearchTerms
import com.limelight.shell.ui.RowValue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en", shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class ShellSettingsTest {
    private lateinit var context: Context
    private lateinit var catalog: SettingsCatalog

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
        catalog = SettingsCatalog(context)
    }

    @Test fun catalogIncludesEveryXmlControlAndPreservesValueTypes() {
        val keys = mutableSetOf<String>()
        context.resources.getXml(R.xml.preferences).use { xml ->
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG && xml.name != "PreferenceCategory" && xml.name != "PreferenceScreen") {
                    xml.getAttributeValue("http://schemas.android.com/apk/res/android", "key")?.let(keys::add)
                }
            }
        }
        assertEquals(keys, catalog.all.map { it.key }.toSet())
        assertEquals(keys.size, catalog.all.size)
        assertTrue(catalog.all.all { it.label.isNotBlank() && it.section.isNotBlank() })
        assertEquals(SettingKind.TOGGLE, spec("checkbox_enable_pip").kind)
        assertEquals(SettingKind.CHOICE, spec("list_languages").kind)
        assertEquals(SettingKind.SLIDER, spec("seekbar_bitrate_kbps").kind)
        assertEquals(1000, spec("seekbar_bitrate_kbps").divisor)
        assertEquals(1000, spec("seekbar_bitrate_kbps").min)
        assertEquals(1000, spec("seekbar_bitrate_kbps").step)
        assertEquals(1000000, spec("seekbar_bitrate_kbps").max)
    }

    @Test fun categoriesAreAssignedToApprovedTabs() {
        assertEquals(SettingsTab.AUDIO, spec("list_audio_config").tab)
        assertEquals(SettingsTab.AUDIO, spec("checkbox_host_audio").tab)
        assertEquals(SettingsTab.CONTROLS, spec("checkbox_smart_clipboard_sync").tab)
        assertEquals(SettingsTab.CONTROLS, spec("seekbar_touch_sensitivity_opacity_x").tab)
        assertEquals(SettingsTab.CONTROLS, spec("seekbar_keyboard_axi_opacity").tab)
        assertEquals(SettingsTab.STREAM, spec("checkbox_enable_hdr").tab)
        // HDR is part of the stream's format: right under the codec and its PyroWave color detail (owner, 2026-11-29)
        val video = SettingsLayout.rows(SettingsTab.STREAM, com.limelight.shell.side.PlatformSide.PC)
        assertEquals(listOf("video_format", "list_pyrowave_chroma", "checkbox_enable_hdr"),
            video.subList(video.indexOf("video_format"), video.indexOf("video_format") + 3))
        val psStream = SettingsLayout.rows(SettingsTab.STREAM, com.limelight.shell.side.PlatformSide.PLAYSTATION)
        assertEquals(psStream.indexOf("video_format") + 1, psStream.indexOf("checkbox_enable_hdr"))
        assertEquals(SettingsTab.DISPLAY, spec("checkbox_use_virtual_display").tab)
        assertEquals(SettingsTab.DISPLAY, spec("checkbox_enable_pip").tab)
        assertEquals(SettingsTab.STREAM, spec("video_format").tab)
        assertEquals(SettingsTab.ABOUT, spec("list_languages").tab)
    }

    @Test fun sectionOrderPerTabMatchesAndroidReference() {
        val expected = mapOf(
            SettingsTab.STREAM to listOf(R.string.settings_section_video, R.string.settings_section_timing, R.string.settings_section_network,
                R.string.ps_settings_section_internet, R.string.xbox_side_cloud),
            SettingsTab.DISPLAY to listOf(R.string.settings_section_picture, R.string.settings_section_enhancement,
                R.string.settings_section_refresh, R.string.settings_native_section_displays, R.string.settings_native_section_statistics),
            SettingsTab.AUDIO to listOf(R.string.settings_section_stream_audio, R.string.settings_native_section_interface),
            SettingsTab.CONTROLS to listOf(R.string.settings_page_gamepad, R.string.debug_advanced_label, R.string.settings_section_rumble,
                R.string.settings_page_gyroscope, R.string.debug_advanced_label, R.string.title_checkbox_geranos, R.string.debug_advanced_label,
                R.string.settings_section_touchscreen, R.string.settings_page_mouse, R.string.title_checkbox_mouse_emulation, R.string.debug_advanced_label,
                R.string.settings_section_onscreen_keyboard, R.string.settings_section_physical_keyboard, R.string.settings_section_send_keys,
                R.string.settings_section_clipboard, R.string.debug_advanced_label, R.string.settings_native_section_stream_menu),
            SettingsTab.APPEARANCE to listOf(R.string.settings_section_colors, R.string.settings_section_backgrounds, R.string.title_ambient_mode,
                R.string.settings_native_section_interface),
            SettingsTab.COVERS to listOf(R.string.settings_native_section_steamgriddb),
            SettingsTab.DEVICES to listOf(R.string.settings_native_section_paired_devices, R.string.settings_native_section_startup),
            SettingsTab.ACCOUNT to listOf(R.string.settings_native_section_xbox_account),
            SettingsTab.ABOUT to listOf(R.string.settings_native_section_delos, R.string.settings_native_section_updates,
                R.string.settings_native_section_diagnostics, R.string.settings_native_section_game_data),
        )
        assertEquals(SettingsTab.entries.toSet(), expected.keys)
        expected.forEach { (tab, titles) ->
            assertEquals(tab.name, titles, SettingsLayout.sections.filter { it.tab == tab }.map { it.title })
            val actual = catalog.visible.filter { it.tab == tab }.map { it.section }.distinct()
            val localized = titles.map(context.resources::getString).distinct()
            assertEquals("Catalog section order for $tab", localized.filter { it in actual }, actual)
        }
    }

    @Test fun everyVisibleRowHasOnePresentationPositionAndDependenciesFollowParents() {
        val keys = SettingsLayout.sections.flatMap { it.keys }
        assertEquals(keys.size, keys.toSet().size)
        catalog.visible.forEach { row ->
            assertNotNull("No presentation section for ${row.row}", SettingsLayout.section(row.row))
            assertEquals(context.getString(SettingsLayout.section(row.row)!!.title), row.section)
            row.dependency?.let { parent ->
                assertTrue("${row.key} must follow $parent",
                    SettingsLayout.order(parent) < SettingsLayout.order(row.row))
            }
        }
        val positions = catalog.all.withIndex().associate { it.value.key to it.index }
        catalog.all.forEach { row ->
            row.dependency?.let { parent ->
                assertTrue("XML ${row.key} must follow $parent", positions.getValue(parent) < positions.getValue(row.key))
            }
        }
        assertEquals(R.string.settings_native_section_statistics, SettingsLayout.section("ui_stats_position")!!.title)
        assertTrue(SettingsLayout.order("checkbox_enable_perf_overlay_lite") < SettingsLayout.order("ui_stats_position"))
        assertTrue(SettingsLayout.order("display_companion_dim") < SettingsLayout.order("display_companion_dim_minutes"))
        assertEquals(R.string.settings_native_section_diagnostics, spec("pref_debug_info").let { SettingsLayout.section(it.key)!!.title })
        assertEquals(R.string.settings_section_send_keys, SettingsLayout.section("import_special_button_file")!!.title)
        assertEquals(R.string.settings_section_rumble, spec("list_rumble_feel").let { SettingsLayout.section(it.key)!!.title })
        assertEquals(R.string.settings_native_section_displays, SettingsLayout.section("checkbox_enable_pip")!!.title)
        val singletonSections = SettingsLayout.sections.filter { it.keys.size == 1 }.map { it.tab to it.title }.toSet()
        assertEquals(setOf(SettingsTab.STREAM to R.string.xbox_side_cloud,
            SettingsTab.AUDIO to R.string.settings_native_section_interface,
            // The gyroscope's one advanced row
            SettingsTab.CONTROLS to R.string.debug_advanced_label,
            SettingsTab.CONTROLS to R.string.settings_section_physical_keyboard,
            SettingsTab.CONTROLS to R.string.settings_section_clipboard), singletonSections)
    }

    @Test fun everyCatalogSettingAndChoiceHasSpecificHelp() {
        catalog.all.forEach { spec ->
            assertTrue("Missing help for ${spec.key}", SettingsHelp.description(context.resources, spec.key, "").isNotBlank())
            spec.choices.forEach { choice ->
                assertTrue("Missing help for ${spec.key}/${choice.value}", SettingsHelp.choice(context.resources, spec.key, choice.value).isNotBlank())
            }
        }
        // A choice name finds its setting, and the words of a query match in any order
        assertTrue("frame_pacing" in search("Warp 2"))
        assertTrue("frame_pacing" in search("warp pacing"))
        assertTrue("frame_pacing" in search("pacing warp"))
        assertTrue(search("no such setting anywhere").isEmpty())
        assertTrue(SettingsHelp.choice(context.resources, "list_resolution", "2560x1600").contains("2560 × 1600"))
        assertTrue(SettingsHelp.choice(context.resources, "list_fps", "119.88").contains("119.88"))
    }

    @Test fun helpFollowsSelectedPacingAndExplainsLfrPrecedence() {
        val pacing = spec("frame_pacing")
        val values = mutableMapOf<String, Any>("frame_pacing" to "warp2", "pref_low_latency_frame_balance" to true)
        val warp = SettingsHelp.details(context.resources, pacing, values)
        assertTrue(warp.startsWith("Warp 2\n"))
        assertTrue(warp.contains("four times"))
        assertTrue(warp.contains(context.getString(com.limelight.R.string.help_note_lfr_balanced)))
        values["frame_pacing"] = "fast-vsync"
        val nano = SettingsHelp.details(context.resources, pacing, values)
        assertTrue(nano.startsWith("Fast V-Sync"))
        assertFalse(nano.contains("four times"))
        assertFalse(nano.contains(context.getString(com.limelight.R.string.help_note_lfr_balanced)))
        assertTrue(nano.contains(context.getString(com.limelight.R.string.help_note_fast_vsync_lfr)))
    }

    @Test fun pyroWaveRunsTheUpscalerButNotMediaCodecOnlyControls() {
        val prefs = context.getSharedPreferences("help_pyrowave", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("video_format", "pyrowave").putBoolean("checkbox_sgsr", true).commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        assertTrue(stream.enabled(spec("checkbox_sgsr"), null))
        assertTrue(stream.enabled(spec("list_sgsr_quality"), null))
        assertTrue(stream.enabled(spec("seekbar_sgsr_sharpness"), null))
        listOf("checkbox_async_decode", "checkbox_ultra_low_latency", "pref_low_latency_frame_balance").forEach {
            assertFalse("Should not apply to PyroWave: $it", stream.enabled(spec(it), null))
        }
        // DELOS Pearl runs on PyroWave as on every codec: its neural model is a live choice there too
        assertTrue(stream.enabled(spec("list_pearl_net"), null))
        assertFalse(SettingsHelp.details(context.resources, spec("list_pearl_net"), prefs.all)
            .contains(context.getString(com.limelight.R.string.help_note_not_with_pyrowave)))
        prefs.edit().putBoolean("checkbox_sgsr", false).commit()
        assertFalse(stream.enabled(spec("list_sgsr_quality"), null))
        prefs.edit().putString("video_format", "forceav1").putBoolean("checkbox_sgsr", true).commit()
        assertTrue(stream.enabled(spec("seekbar_sgsr_sharpness"), null))
        assertTrue(stream.enabled(spec("checkbox_async_decode"), null))
        stream.close()
    }

    @Test fun unavailableStoredChoiceIsNotShownAsAnotherMode() {
        val pacing = spec("frame_pacing")
        val supported = pacing.choices.filter { it.value != "fast-vsync" && it.value != "phase-lock" }
        assertEquals("Fast V-Sync (Nano Pacer) (unavailable)", pacing.choiceLabel(context.resources, "fast-vsync", supported))
        assertEquals(supported.first(), nextSettingChoice("fast-vsync", supported, 1))
        assertEquals(supported.last(), nextSettingChoice("fast-vsync", supported, -1))
        assertNull(nextSettingChoice("fast-vsync", emptyList(), 1))
        val help = SettingsHelp.details(context.resources, pacing, mapOf("frame_pacing" to "fast-vsync"), supported)
        assertTrue(help.startsWith("Fast V-Sync"))
        assertTrue(help.contains(context.getString(com.limelight.R.string.help_note_unavailable)))
    }

    @Test fun noExperimentalOrBetaLabels() {
        // Device-dependent features say so in their descriptions instead
        val labels = catalog.all.flatMap { spec -> listOf(spec.label) + spec.choices.map { it.label } }
        assertTrue(labels.none { it.contains("experimental", ignoreCase = true) || it.contains("(beta)", ignoreCase = true) })
        assertTrue(spec("frame_pacing").description.contains("may not work on every device"))
    }

    @Test fun searchShortcutConsumesBothEdgesAndOpensOnceOnReleaseOnlyInSettings() {
        val keys = GlobalKeys()
        var opened = 0
        keys.onSearch = { opened++ }
        val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)
        val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_Y)
        assertFalse(keys.dispatch(down))
        assertFalse(keys.dispatch(up))
        keys.canSearch = { true }
        assertTrue(keys.dispatch(down))
        assertEquals(0, opened)
        assertTrue(keys.dispatch(up))
        assertEquals(1, opened)
        keys.canSearch = { false } // A dialog, portal or another screen must not open search.
        assertFalse(keys.dispatch(down))
        assertFalse(keys.dispatch(up))
        assertEquals(1, opened)
    }

    @Test fun filterShortcutTogglesOnReleaseWhereAllowedAndLeavesSettingsSearchAlone() {
        val keys = GlobalKeys()
        var search = 0
        var filter = 0
        keys.onSearch = { search++ }
        keys.onFilter = { filter++ }
        val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)
        val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_Y)
        assertFalse(keys.dispatch(down))
        assertFalse(keys.dispatch(up))
        keys.canFilter = { true }
        assertTrue(keys.dispatch(down))
        assertEquals(0, filter)
        assertTrue(keys.dispatch(up))
        assertEquals(1, filter)
        keys.canSearch = { true } // Settings never shows filters; search wins if both were ever allowed.
        assertTrue(keys.dispatch(up))
        assertEquals(1, search)
        assertEquals(1, filter)
    }

    @Test fun newProfileCopiesStreamValuesThenSwitchingKeepsUsersIndependent() {
        val base = PreferenceManager.getDefaultSharedPreferences(context)
        base.edit().putInt("seekbar_bitrate_kbps", 15000).putBoolean("checkbox_enable_perf_overlay", true).commit()
        val profiles = ProfileStore(context)
        val first = profiles.create("One", 0)
        val stream = StreamSettingsStore(catalog, profiles::settings)
        stream.write(spec("seekbar_bitrate_kbps"), 22000)
        val second = profiles.create("Two", 1)
        assertEquals(22000, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        stream.reload()
        stream.write(spec("seekbar_bitrate_kbps"), 38000)
        base.edit().putBoolean("checkbox_enable_perf_overlay", false).commit()
        profiles.switchTo(first.id)
        assertEquals(22000, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        val overlay = ProfilesManager.getInstance().getOverlayingSharedPreferences(context)
        assertEquals(22000, overlay.getInt("seekbar_bitrate_kbps", -1))
        assertTrue(overlay.getBoolean("checkbox_enable_perf_overlay", false))
        assertEquals(first.id, ProfilesManager.getInstance().active.uuid.toString())
        profiles.switchTo(second.id)
        assertEquals(38000, ProfilesManager.getInstance().getOverlayingSharedPreferences(context).getInt("seekbar_bitrate_kbps", -1))
        assertEquals(15000, base.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
        profiles.streamProfiles.close()
    }

    @Test fun streamReaderReceivesResolutionFpsCodecAndBitrateFromUserProfile() {
        val profiles = ProfileStore(context)
        profiles.create("Player", 0)
        val stream = StreamSettingsStore(catalog, profiles::settings)
        stream.write(spec("list_resolution"), "1920x1080")
        stream.write(spec("list_fps"), "90")
        stream.write(spec("video_format"), "neverh265")
        stream.write(spec("seekbar_bitrate_kbps"), 34000)
        val config = PreferenceConfiguration.readPreferences(context)
        assertEquals(1920, config.width)
        assertEquals(1080, config.height)
        assertEquals(90f, config.fps, 0f)
        assertEquals(34000, config.bitrate)
        assertEquals(PreferenceConfiguration.FormatOption.FORCE_H264, config.videoFormat)
        stream.close()
        profiles.streamProfiles.close()
    }

    @Test fun aNewProfileStreamsAtTheScreensOwnSizeBeforeSettingsWasEverOpened() {
        val profiles = ProfileStore(context)
        profiles.create("Player", 0)
        val phone = SettingsCapabilities(listOf(NativeResolution(2400, 1080)), 3840, 60f, hdr = false, brokenHdr = false, hevc = true,
            av1 = false, hidden = emptySet(), nativeWidth = 2400, nativeHeight = 1080)
        val stream = StreamSettingsStore(catalog, profiles::settings)
        // What the shell does as it starts: the 20:9 phone's size of 720p, as Settings would pick it, not 16:9 1280 x 720
        stream.pickDefaultResolution(context.resources, phone)
        PreferenceConfiguration.readPreferences(context).let { assertEquals(1600 to 720, it.width to it.height) }
        // A resolution the player chose stays on the next start, also one the screen's shape does not offer
        stream.write(spec("list_resolution"), "1280x720")
        stream.pickDefaultResolution(context.resources, phone)
        PreferenceConfiguration.readPreferences(context).let { assertEquals(1280 to 720, it.width to it.height) }
        stream.close()
        profiles.streamProfiles.close()
    }

    /**
     * The default of a profile that never chose a resolution is one rule on every platform (owner, 2026-12-13; DELOS for Apple
     * `StreamResolution.forDisplay`, Linux through this code): the HD class in the screen's shape on a phone or handheld, the
     * shape at 1080 lines on a tablet, TV or computer monitor.
     */
    @Test fun theDefaultResolutionFollowsTheScreensShapeAndClassOnEveryDevice() {
        val profiles = ProfileStore(context)
        profiles.create("Player", 0)
        data class Screen(val width: Int, val height: Int, val large: Boolean, val expected: Pair<Int, Int>)
        listOf(
            Screen(1920, 1080, false, 1280 to 720), // AYN Odin 2
            Screen(2400, 1080, false, 1600 to 720), // 20:9 phone
            Screen(2868, 1320, false, 1564 to 720), // iPhone 17 Pro Max
            Screen(1280, 800, false, 1280 to 800), // Steam Deck
            Screen(2752, 2064, true, 1440 to 1080), // iPad Pro 13"
            Screen(2560, 1600, true, 1728 to 1080), // 16:10 tablet
            Screen(3840, 2160, true, 1920 to 1080), // 4K TV, Apple TV 4K
            Screen(1920, 1080, true, 1920 to 1080), // 1080p TV or monitor
            Screen(2560, 1440, true, 1920 to 1080), // 1440p monitor
            Screen(5120, 2880, true, 1920 to 1080), // 5K monitor
            Screen(3440, 1440, true, 2580 to 1080), // 21:9 monitor
            Screen(1280, 800, true, 1280 to 800), // a large screen with fewer lines keeps its own size
        ).forEach { screen ->
            profiles.settings().edit().remove("list_resolution").commit()
            val caps = SettingsCapabilities(listOf(NativeResolution(screen.width, screen.height)), 3840, 60f, hdr = false, brokenHdr = false,
                hevc = true, av1 = false, hidden = emptySet(), nativeWidth = screen.width, nativeHeight = screen.height, largeScreen = screen.large)
            val stream = StreamSettingsStore(catalog, profiles::settings)
            stream.pickDefaultResolution(context.resources, caps)
            PreferenceConfiguration.readPreferences(context).let { assertEquals(screen.toString(), screen.expected, it.width to it.height) }
            // The default is one of the list's own sizes, so loading the profile again keeps it
            stream.normalize(context.resources, caps)
            PreferenceConfiguration.readPreferences(context).let { assertEquals(screen.toString(), screen.expected, it.width to it.height) }
            stream.close()
        }
        profiles.streamProfiles.close()
    }

    @Test fun aLargeScreenIsATvATabletOrAComputerMonitor() {
        assertTrue(AspectRatios.largeScreen(television = true, smallestWidthDp = 360, diagonalInches = 55.0))
        assertTrue(AspectRatios.largeScreen(television = false, smallestWidthDp = 600, diagonalInches = null))
        assertFalse(AspectRatios.largeScreen(television = false, smallestWidthDp = 411, diagonalInches = 13.0))
        // Without a smallest width (a computer): its diagonal, and large when the monitor does not say
        assertFalse(AspectRatios.largeScreen(television = false, smallestWidthDp = 0, diagonalInches = 7.4))
        assertTrue(AspectRatios.largeScreen(television = false, smallestWidthDp = 0, diagonalInches = 27.0))
        assertTrue(AspectRatios.largeScreen(television = false, smallestWidthDp = 0, diagonalInches = null))
    }

    @Test fun automaticBitrateUsesRequestedSdrChromaButHdrAlwaysUses420() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().putString("video_format", "pyrowave").putString("list_resolution", "1920x1080")
            .putString("list_fps", "60").remove("seekbar_bitrate_kbps").commit()
        for (hdr in listOf(false, true)) {
            for (chroma in listOf("420", "444")) {
                prefs.edit().putBoolean("checkbox_enable_hdr", hdr).putString("list_pyrowave_chroma", chroma).commit()
                val expected = PyroWaveBitrate.recommendedKbps(1920, 1080, 60, chroma == "444" && !hdr, hdr)
                assertEquals(expected, PreferenceConfiguration.readPreferences(context).bitrate)
            }
        }
        prefs.edit().putInt("seekbar_bitrate_kbps", 528000).commit()
        assertEquals(528000, PreferenceConfiguration.readPreferences(context).bitrate)
    }

    @Test fun newProfileSeedsMissingBitrateFromSdr444Recommendation() {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putString("video_format", "pyrowave").putString("list_resolution", "1920x1080")
            .putString("list_fps", "60").putString("list_pyrowave_chroma", "444").commit()
        val profiles = ProfileStore(context)
        profiles.create("Player", 0)
        val expected = PyroWaveBitrate.recommendedKbps(1920, 1080, 60, true, false)
        assertEquals(expected, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        assertEquals(expected, PreferenceConfiguration.readPreferences(context).bitrate)
        profiles.streamProfiles.close()
    }

    @Test fun profileSurvivesRestartAndClassicProfileEditsArePickedUp() {
        val profiles = ProfileStore(context)
        val user = profiles.create("Player", 0)
        profiles.settings().edit().putInt("seekbar_bitrate_kbps", 29000).commit()
        profiles.streamProfiles.close()
        val manager = ProfilesManager.getInstance()
        manager.load(context) // Gson restores numeric options as doubles.
        val active = manager.active
        active.options["seekbar_bitrate_kbps"] = 41000.0
        manager.update(active)
        val reopened = ProfileStore(context)
        reopened.streamProfiles.resume()
        assertEquals(user.id, reopened.profiles.value.currentId)
        assertEquals(41000, reopened.settings().getInt("seekbar_bitrate_kbps", -1))
        reopened.streamProfiles.close()
    }

    @Test fun aStartThatChangesNothingWritesNoProfilesFile() {
        val file = java.io.File(context.filesDir, "profiles/profiles.json")
        fun restart(): ProfileStore {
            ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
            ProfilesManager.getInstance().load(context)
            return ProfileStore(context)
        }
        ProfileStore(context).apply { create("One", 0); settings().edit().putInt("seekbar_bitrate_kbps", 37_000).commit() }.streamProfiles.close()
        file.setLastModified(1_000)
        val profiles = restart()
        assertEquals("every number of the file is a double, which is no change", 1_000, file.lastModified())
        assertEquals(37_000, PreferenceConfiguration.readPreferences(context).bitrate)
        profiles.settings().edit().putInt("seekbar_bitrate_kbps", 38_000).commit()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue("a change is written", file.lastModified() > 1_000)
        profiles.streamProfiles.close()
    }

    @Test fun nonPyroWaveQualityChangesPreserveTheUsersBitrate() {
        val prefs = context.getSharedPreferences("test-settings", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("list_resolution", "1280x720").putString("list_fps", "60")
            .putInt("seekbar_bitrate_kbps", 34000).commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        listOf("auto", "forceav1", "forceh265", "neverh265").forEach { codec ->
            stream.write(spec("video_format"), codec)
            stream.write(spec("list_resolution"), "1920x1080")
            stream.write(spec("list_fps"), "120")
            stream.write(spec("checkbox_enable_hdr"), true)
            stream.write(spec("list_pyrowave_chroma"), "444")
            assertEquals("Bitrate changed for $codec", 34000, prefs.getInt("seekbar_bitrate_kbps", -1))
        }
        stream.close()
    }

    @Test fun codecBitratesSurviveForwardAndReverseSwitchesAndReopening() {
        val prefs = context.getSharedPreferences("test-settings", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("video_format", "forceav1").putString("list_resolution", "1920x1080")
            .putString("list_fps", "120").putBoolean("checkbox_enable_hdr", true)
            .putInt("seekbar_bitrate_kbps", 200000).commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        stream.write(spec("video_format"), "forceh265")
        assertEquals(200000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("seekbar_bitrate_kbps"), 80000)
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(530000, prefs.getInt("seekbar_bitrate_kbps", -1))
        assertNull(stream.writeText(context.resources, spec("edit_diy_bitrate"), "528"))
        stream.write(spec("video_format"), "forceav1")
        assertEquals(200000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(528000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceh265")
        assertEquals(80000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceav1")
        assertEquals(200000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
        val reopened = StreamSettingsStore(catalog) { prefs }
        reopened.write(spec("video_format"), "forceh265")
        assertEquals(80000, prefs.getInt("seekbar_bitrate_kbps", -1))
        reopened.write(spec("video_format"), "pyrowave")
        assertEquals(528000, prefs.getInt("seekbar_bitrate_kbps", -1))
        reopened.close()
    }

    @Test fun leavingPyroWaveForAnUnvisitedCodecUsesDefaultAndSavesItsOwnValue() {
        val prefs = context.getSharedPreferences("test-settings", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("video_format", "pyrowave").putString("list_resolution", "1920x1080")
            .putString("list_fps", "120").putBoolean("checkbox_enable_hdr", true)
            .putInt("seekbar_bitrate_kbps", 528000).commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        stream.write(spec("video_format"), "forceav1")
        assertEquals(PreferenceConfiguration.getDefaultBitrate("1920x1080", "120", "forceav1", true, false),
            prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(528000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceh265")
        assertEquals(PreferenceConfiguration.getDefaultBitrate("1920x1080", "120", "forceh265", true, false),
            prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
    }

    @Test fun pyroWaveQualityChangesRecalculateLiveBitrateUntilTheCodecIsLeft() {
        val prefs = context.getSharedPreferences("test-settings", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("video_format", "forceav1").putString("list_resolution", "1920x1080")
            .putString("list_fps", "120").putBoolean("checkbox_enable_hdr", true)
            .putInt("seekbar_bitrate_kbps", 200000).commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        stream.write(spec("video_format"), "pyrowave")
        stream.write(spec("seekbar_bitrate_kbps"), 528000)
        stream.write(spec("video_format"), "forceav1")
        stream.write(spec("video_format"), "pyrowave")
        stream.write(spec("list_fps"), "60")
        assertEquals(PreferenceConfiguration.getDefaultBitrate("1920x1080", "60", "pyrowave", true, false),
            prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("checkbox_enable_hdr"), false)
        assertEquals(225000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("list_resolution"), "2560x1440")
        val recalculated = PreferenceConfiguration.getDefaultBitrate("2560x1440", "60", "pyrowave", false, false)
        assertEquals(recalculated, prefs.getInt("seekbar_bitrate_kbps", -1))
        assertEquals(528000, prefs.getInt(codecBitrateKey("pyrowave"), -1))
        stream.write(spec("video_format"), "forceav1")
        assertEquals(200000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("list_resolution"), "3840x2160")
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(recalculated, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
    }

    @Test fun pyroWaveChromaChangesRecalculateWithoutReplacingOtherCodecMemory() {
        val prefs = context.getSharedPreferences("test-settings", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("video_format", "forceav1").putString("list_resolution", "1920x1080")
            .putString("list_fps", "60").putString("list_pyrowave_chroma", "444")
            .putInt("seekbar_bitrate_kbps", 200000).commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        val sdr444 = PyroWaveBitrate.recommendedKbps(1920, 1080, 60, true, false)
        val sdr420 = PyroWaveBitrate.recommendedKbps(1920, 1080, 60, false, false)
        val hdr420 = PyroWaveBitrate.recommendedKbps(1920, 1080, 60, false, true)
        assertNotEquals(sdr420, sdr444)
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(sdr444, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("list_pyrowave_chroma"), "420")
        assertEquals(sdr420, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("list_pyrowave_chroma"), "444")
        assertEquals(sdr444, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("checkbox_enable_hdr"), true)
        assertEquals(hdr420, prefs.getInt("seekbar_bitrate_kbps", -1))
        for (chroma in listOf("420", "444")) {
            stream.write(spec("list_pyrowave_chroma"), chroma)
            assertEquals(hdr420, prefs.getInt("seekbar_bitrate_kbps", -1))
        }
        stream.write(spec("checkbox_enable_hdr"), false)
        assertEquals(sdr444, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("list_fps"), "120")
        assertEquals(PyroWaveBitrate.recommendedKbps(1920, 1080, 120, true, false),
            prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("list_resolution"), "2560x1440")
        val recalculated = PyroWaveBitrate.recommendedKbps(2560, 1440, 120, true, false)
        assertEquals(recalculated, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceav1")
        assertEquals(200000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("list_pyrowave_chroma"), "420")
        assertEquals(200000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(recalculated, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("list_pyrowave_chroma"), "420")
        assertEquals(PyroWaveBitrate.recommendedKbps(2560, 1440, 120, false, false),
            prefs.getInt("seekbar_bitrate_kbps", -1))
        assertEquals(recalculated, prefs.getInt(codecBitrateKey("pyrowave"), -1))
        stream.close()
    }

    @Test fun handEditsOnlyUpdateTheSlotOnExitAndWritingTheSameCodecKeepsThem() {
        val prefs = context.getSharedPreferences("test-settings", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("video_format", "forceav1").putString("list_resolution", "1920x1080")
            .putString("list_fps", "60").putInt("seekbar_bitrate_kbps", 200000).commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        stream.write(spec("video_format"), "forceh265")
        stream.write(spec("seekbar_bitrate_kbps"), 80000)
        stream.write(spec("video_format"), "forceav1")
        stream.write(spec("seekbar_bitrate_kbps"), 205000)
        stream.write(spec("video_format"), "forceav1")
        assertEquals(205000, prefs.getInt("seekbar_bitrate_kbps", -1))
        assertNull(stream.writeText(context.resources, spec("edit_diy_bitrate"), "206"))
        assertEquals(200000, prefs.getInt(codecBitrateKey("forceav1"), -1))
        stream.write(spec("video_format"), "forceh265")
        assertEquals(80000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceav1")
        assertEquals(206000, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
    }

    @Test fun codecSlotsAreCopiedIsolatedAndDeletedWithTheirProfile() {
        val profiles = ProfileStore(context) { _, purge -> purge() }
        val first = profiles.create("One", 0)
        val stream = StreamSettingsStore(catalog, profiles::settings)
        stream.write(spec("video_format"), "forceav1")
        stream.write(spec("seekbar_bitrate_kbps"), 200000)
        stream.write(spec("video_format"), "forceh265")
        stream.write(spec("seekbar_bitrate_kbps"), 80000)
        stream.write(spec("video_format"), "pyrowave")
        stream.write(spec("seekbar_bitrate_kbps"), 528000)
        stream.write(spec("video_format"), "forceav1")
        val second = profiles.create("Two", 1)
        stream.reload()
        stream.write(spec("video_format"), "forceh265")
        assertEquals(80000, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(528000, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceav1")
        assertEquals(200000, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("seekbar_bitrate_kbps"), 310000)
        stream.write(spec("video_format"), "forceh265")
        profiles.switchTo(first.id)
        stream.reload()
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(528000, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceh265")
        assertEquals(80000, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceav1")
        assertEquals(200000, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        profiles.delete(second.id)
        val removed = context.getSharedPreferences("ui_profile_${second.id}", Context.MODE_PRIVATE)
        assertTrue(removed.all.keys.none(::isCodecBitrateStorageKey))
        stream.close()
        profiles.streamProfiles.close()
    }

    @Test fun codecSlotsStayPrivateFromEffectiveValuesCatalogAndLaunchSnapshots() {
        val profiles = ProfileStore(context)
        profiles.create("One", 0)
        val stream = StreamSettingsStore(catalog, profiles::settings)
        stream.write(spec("video_format"), "forceav1")
        stream.write(spec("seekbar_bitrate_kbps"), 200000)
        stream.write(spec("video_format"), "forceh265")
        val game = GameSettingsStore(profiles.settings(), "pc-slot-privacy", 1)
        val gameStream = StreamSettingsStore(catalog) { game.preferences }
        gameStream.write(spec("seekbar_bitrate_kbps"), 150000)
        gameStream.write(spec("video_format"), "pyrowave")
        assertEquals(200000, profiles.settings().getInt(codecBitrateKey("forceav1"), -1))
        assertTrue(stream.values.value.keys.none(::isCodecBitrateStorageKey))
        assertTrue(game.preferences.all.keys.none(::isCodecBitrateStorageKey))
        assertTrue(catalog.all.none { isCodecBitrateStorageKey(it.key) })
        assertTrue(game.snapshot().keySet().none(::isCodecBitrateStorageKey))
        gameStream.close()
        stream.close()
        profiles.streamProfiles.close()
    }

    @Test fun upscalerOptionsNeedOpenGlEs31ForEveryCodec() {
        val prefs = context.getSharedPreferences("test-delos-output", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("video_format", "forceh265").putBoolean("checkbox_sgsr", true).commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        val withoutGles31 = SettingsCapabilities(emptyList(), 1920, 60f, false, false, true, true, emptySet(), pyroWave = true, delosOutput = false)
        UPSCALER_KEYS.forEach {
            assertFalse("$it needs OpenGL ES 3.1 for MediaCodec codecs", stream.enabled(spec(it), withoutGles31))
            assertTrue(stream.enabled(spec(it), withoutGles31.copy(delosOutput = true)))
        }
        prefs.edit().putString("video_format", "pyrowave").commit()
        assertFalse(stream.enabled(spec("checkbox_sgsr"), withoutGles31))
        stream.close()
    }

    @Test fun importedShortcutsAreCopiedAndClearedOnlyForTheCurrentUser() {
        context.getSharedPreferences("specialPrefs", Context.MODE_PRIVATE).edit().putString("button", "original").commit()
        val profiles = ProfileStore(context)
        val first = profiles.create("One", 0)
        assertEquals("original", ProfileShortcuts.preferences(context).getString("button", null))
        ProfileShortcuts.preferences(context).edit().putString("button", "custom").commit()
        val second = profiles.create("Two", 1)
        assertEquals("custom", ProfileShortcuts.preferences(context).getString("button", null))
        ProfileShortcuts.preferences(context).edit().clear().commit()
        profiles.switchTo(first.id)
        assertEquals("custom", ProfileShortcuts.preferences(context).getString("button", null))
        profiles.switchTo(second.id)
        assertTrue(ProfileShortcuts.preferences(context).all.isEmpty())
        assertEquals("original", context.getSharedPreferences("specialPrefs", Context.MODE_PRIVATE).getString("button", null))
        profiles.streamProfiles.close()
    }

    @Test fun validationRejectsInvalidNumbersWithoutChangingSettings() {
        val prefs = context.getSharedPreferences("test-validation", Context.MODE_PRIVATE)
        val stream = StreamSettingsStore(catalog) { prefs }
        listOf("NaN", "Infinity", "-1", "0", "oops").forEach {
            assertNotNull(stream.writeText(context.resources, spec("custom_refresh_rate"), it))
            assertNotNull(stream.writeText(context.resources, spec("edit_diy_bitrate"), it))
        }
        assertNotNull(stream.writeText(context.resources, spec("edit_diy_w_h"), "1920x0"))
        assertTrue(prefs.all.isEmpty())
        assertNull(stream.writeText(context.resources, spec("custom_refresh_rate"), "59.940"))
        assertEquals("59.94", prefs.getString("custom_refresh_rate", null))
        assertNull(stream.writeText(context.resources, spec("edit_diy_bitrate"), "10.25"))
        assertEquals(10250, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
    }

    @Test fun aDecimalCommaFromALocalNumberPadIsTheDecimalPoint() {
        val prefs = context.getSharedPreferences("test-decimal-comma", Context.MODE_PRIVATE)
        val stream = StreamSettingsStore(catalog) { prefs }
        assertNull(stream.writeText(context.resources, spec("custom_refresh_rate"), "59,94"))
        assertEquals("59.94", prefs.getString("custom_refresh_rate", null))
        assertNull(stream.writeText(context.resources, spec("edit_diy_bitrate"), "12,5"))
        assertEquals("12.5", prefs.getString("edit_diy_bitrate", null))
        assertEquals(12500, prefs.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
    }

    @Test fun nestedDependenciesDisableChildrenAndKeepThemSearchable() {
        val prefs = context.getSharedPreferences("test-dependencies", Context.MODE_PRIVATE)
        val stream = StreamSettingsStore(catalog) { prefs }
        // The strength depends on emulated rumble, which depends on rumble itself
        prefs.edit().putBoolean("checkbox_enable_rumble", false).putString("list_device_vibration", "fallback").commit()
        assertFalse(stream.enabled(spec("seekbar_vibrate_fallback_strength"), null))
        prefs.edit().putBoolean("checkbox_enable_rumble", true).commit()
        assertTrue(stream.enabled(spec("seekbar_vibrate_fallback_strength"), null))
        assertTrue("seekbar_vibrate_fallback_strength" in search("rumble"))
        stream.close()
    }

    @Test fun theTouchControlsListTheRumbleFeelAndTheStrengthOnceMore() {
        val prefs = context.getSharedPreferences("test-touch-rumble", Context.MODE_PRIVATE)
        prefs.edit().clear().putBoolean(GeranosPrefs.ENABLED, true).commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        for (key in listOf(GeranosPrefs.FEEL, GeranosPrefs.STRENGTH)) {
            val (vibration, touch) = catalog.visible.filter { it.key == key }
            assertEquals(context.getString(R.string.debug_advanced_label), touch.section)
            assertEquals(context.getString(R.string.settings_section_rumble), vibration.section)
            stream.write(touch, if (key == GeranosPrefs.FEEL) "GENTLE" else 140)
            assertEquals("one value", stream.value(touch), stream.value(vibration))
            // In the vibration section the strength rests with the fallback for gamepads off, which is not about touch play
            assertTrue(stream.enabled(touch, null))
        }
        assertEquals(140, prefs.getInt(GeranosPrefs.STRENGTH, 0))
        assertEquals(com.limelight.utils.RumblePresets.GENTLE, com.limelight.utils.RumblePreferences.activePreset(prefs))
        prefs.edit().putBoolean("checkbox_enable_rumble", false).commit()
        assertTrue(catalog.visible.filter { it.key == GeranosPrefs.RUMBLE || it.row in GeranosPrefs.PLACES }.none { stream.enabled(it, null) })
        stream.close()
        assertTrue(GeranosPrefs.RUMBLE in search("game vibration"))
    }

    @Test fun aFeelTheMotorCannotPlaySaysWhy() {
        val caps = SettingsCapabilities(emptyList(), 1920, 60f, false, false, false, false, emptySet(), rumble = com.limelight.utils.RumbleCapabilities(1, false))
        val why = context.getString(R.string.rumble_unavailable_no_amplitude)
        assertTrue(why in caps.note(context.resources, GeranosPrefs.FEEL, mapOf(GeranosPrefs.FEEL to "PULSE_25"))!!)
        assertNull(caps.note(context.resources, GeranosPrefs.FEEL, mapOf(GeranosPrefs.FEEL to "GENTLE")))
    }

    @Test fun rumbleFeelIsDerivedFromTheRumbleKeysAndAppliesThePresetPath() {
        val prefs = context.getSharedPreferences("test-rumble-feel", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        val feel = spec("list_rumble_feel")
        assertEquals(listOf("ORIGINAL", "GENTLE", "KICK_ONLY", "PULSE_25", "haptic"), feel.choices.map { it.value })
        assertEquals("ORIGINAL", stream.value(feel))
        stream.write(feel, "KICK_ONLY")
        assertEquals("KICK_ONLY", stream.value(feel))
        assertFalse(prefs.contains("list_rumble_feel"))
        assertEquals(com.limelight.utils.RumblePresets.KICK_ONLY, com.limelight.utils.RumblePreferences.activePreset(prefs))
        // A preset chosen elsewhere (Debug lab, stream menu) and an Advanced edit show up in the row
        com.limelight.utils.RumblePreferences.applyPreset(prefs, com.limelight.utils.RumblePresets.PULSE_25)
        assertEquals("PULSE_25", stream.value(feel))
        com.limelight.utils.RumblePreferences.saveCustom(prefs, com.limelight.utils.RumblePresets.PULSE_25.profile, true)
        assertEquals("CUSTOM", stream.value(feel))
        val caps = SettingsCapabilities(emptyList(), 1920, 60f, false, false, false, false, emptySet())
        assertEquals("CUSTOM", caps.choices(context.resources, feel, stream.values.value).last().value)
        assertEquals(5, caps.choices(context.resources, feel, mapOf("list_rumble_feel" to "GENTLE")).size)
        stream.write(feel, "CUSTOM")
        assertEquals("CUSTOM", stream.value(feel))
        stream.close()
    }

    @Test fun deviceChoicesRetainNativeAndCustomValuesAndFilterUnsupportedCodecs() {
        val caps = SettingsCapabilities(listOf(NativeResolution(2400, 1080)), 1920, 60f, false, false, false, false, emptySet())
        val values = mapOf("edit_diy_w_h" to "2560x1600", "custom_refresh_rate" to "59.94")
        val resolution = caps.choices(context.resources, spec("list_resolution"), values).map { it.value }
        assertTrue("2400x1080" in resolution)
        assertTrue("2560x1600" in resolution)
        assertFalse("3840x2160" in resolution)
        assertTrue("59.94" in caps.choices(context.resources, spec("list_fps"), values).map { it.value })
        assertFalse("120" in caps.choices(context.resources, spec("list_fps"), values).map { it.value })
        assertTrue("120" in caps.choices(context.resources, spec("list_fps"), values + ("checkbox_unlock_fps" to true)).map { it.value })
        assertEquals(setOf("auto", "neverh265"), caps.choices(context.resources, spec("video_format"), values).map { it.value }.toSet())
        assertTrue("pyrowave" in caps.copy(pyroWave = true).choices(context.resources, spec("video_format"), values).map { it.value })
    }

    @Test fun cameraCutoutMovesANativeResolutionAndKeepsOthers() {
        val prefs = context.getSharedPreferences("cutout-settings", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("list_resolution", "2340x1080").commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        // A 2340 x 1080 phone with a 96 px punch hole (Camera cutout, #166)
        stream.capabilities = SettingsCapabilities(listOf(NativeResolution(2340, 1080)), 3840, 60f, false, false, true, false, emptySet(),
            nativeWidth = 2340, nativeHeight = 1080, cutoutWidth = 2240, cutoutHeight = 1080)
        val cutout = spec(CameraCutout.KEY)
        stream.write(cutout, CameraCutout.BESIDE)
        assertEquals("2240x1080", prefs.getString("list_resolution", null))
        stream.write(cutout, CameraCutout.WHOLE)
        assertEquals("2340x1080", prefs.getString("list_resolution", null))
        // A size the player chose from a preset ratio or typed stays
        prefs.edit().putString("list_resolution", "1920x1080").commit()
        stream.write(cutout, CameraCutout.BESIDE)
        assertEquals("1920x1080", prefs.getString("list_resolution", null))
        stream.close()
    }

    private fun spec(key: String) = catalog.all.first { it.key == key }

    private fun search(query: String) = searchSettings(context.resources, catalog.all.map {
        SettingsItem(it.key, it.tab, it.section, it.icon, it.label, it.description, RowValue.Info(""), searchTerms = settingSearchTerms(context.resources, it))
    }, query).map { it.key }
}
