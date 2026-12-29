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

    @Test fun `console specific help replaces every PC description that needs it`() {
        assertEquals(mapOf(
            "list_resolution" to R.string.ps_help_list_resolution,
            "list_fps" to R.string.ps_help_list_fps,
            "video_format" to R.string.ps_help_video_format,
            "checkbox_enable_hdr" to R.string.ps_help_checkbox_enable_hdr,
            "frame_pacing" to R.string.ps_help_frame_pacing,
            "checkbox_sgsr" to R.string.ps_help_checkbox_sgsr,
            "list_sgsr_supersampling_level" to R.string.ps_help_list_sgsr_supersampling_level,
        ), PsSettingsLogic.help)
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

    @Test fun `console tabs pin localized section order and every visible key occurs once`() {
        val expected = mapOf(
            PsSettingsTab.STREAM to listOf(R.string.settings_section_video, R.string.settings_section_timing),
            PsSettingsTab.PICTURE to listOf(R.string.settings_section_picture, R.string.settings_section_enhancement,
                R.string.settings_native_section_displays, R.string.settings_native_section_statistics),
            PsSettingsTab.NETWORK to listOf(R.string.settings_section_network, R.string.ps_settings_section_internet),
            PsSettingsTab.CONTROLLER to listOf(R.string.settings_section_controllers, R.string.settings_section_rumble, R.string.settings_section_motion),
            PsSettingsTab.AUDIO to listOf(R.string.settings_section_stream_audio),
            PsSettingsTab.APPEARANCE to listOf(R.string.title_ambient_mode, R.string.settings_native_section_interface),
        )
        assertEquals(PsSettingsTab.entries.toSet(), expected.keys)
        expected.forEach { (tab, titles) -> assertEquals(tab.name, titles, tab.sections.map { it.title }) }
        val keys = PsSettingsTab.entries.flatMap { it.sections }.flatMap { it.keys }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(setOf(
            "list_resolution", "list_fps", "seekbar_bitrate_kbps", "video_format", "checkbox_enable_hdr", "frame_pacing",
            "checkbox_sgsr", "list_sgsr_quality", "list_pearl_net", "seekbar_sgsr_sharpness", "list_sgsr_supersampling_level",
            "list_frame_generation", "gpu_benchmark_run", "checkbox_ignore_gpu_fit",
            "list_video_scale_mode", "list_display_cutout", "checkbox_enable_perf_overlay", "checkbox_enable_perf_overlay_lite", "seekbar_stats_size",
            "checkbox_prevent_packet_loss", "checkbox_enable_pip", "checkbox_enable_rumble", "list_rumble_feel",
            "controller_rumble_intensity", "checkbox_vibrate_fallback", "seekbar_deadzone", "checkbox_gamepad_motion_fallback",
            "checkbox_force_device_motion", "seekbar_gyro_smoothing", "checkbox_flip_face_buttons",
            "ps_auto_bitrate", "ps_unlock_bitrate", "ps_metered_bitrate", "ps_metered_auto_bitrate", "ps_internet_play", "ps_internet_handover", "ps_psn_sign_out", "ps_keyframe_on_loss", "ps_visible_loss", "ps_video_queue",
            "ps_sound_on_device", "ps_audio_buffer", "ps_swap_channels", "ps_microphone", "ps_dualsense_usb",
            "ps_touchscreen_touchpad", "ps_gyro_aim", "ps_gyro_aim_h", "ps_gyro_aim_v",
            "checkbox_ambient_mode", "list_ambient_style", "seekbar_ambient_opacity", "seekbar_ambient_blur",
            "checkbox_ambient_remove_letterbox", EDGE_BLUR_KEY,
        ), keys.toSet())
        PsSettingsTab.entries.forEach { tab ->
            assertEquals(tab.sections.flatMap { it.keys }.filterNot { it.startsWith("ps_") || it == EDGE_BLUR_KEY }, tab.classic)
            tab.sections.forEach { section ->
                section.keys.forEach { assertEquals(section.title, tab.section(it)) }
            }
        }
        val singleton = PsSettingsTab.entries.flatMap { tab -> tab.sections.filter { it.keys.size == 1 }.map { tab to it.title } }
        assertEquals(listOf(PsSettingsTab.STREAM to R.string.settings_section_timing,
            PsSettingsTab.PICTURE to R.string.settings_native_section_displays,
            PsSettingsTab.APPEARANCE to R.string.settings_native_section_interface), singleton)
    }

    @Test fun `console dependent rows follow their parent and window modes share Displays`() {
        val stream = PsSettingsTab.STREAM
        // Owner's order: the automatic bitrate switch sits right under the bitrate slider it controls
        assertEquals(stream.order("seekbar_bitrate_kbps") + 1, stream.order("ps_auto_bitrate"))
        assertTrue(stream.order("seekbar_bitrate_kbps") < stream.order("ps_unlock_bitrate"))
        // The metered bitrate follows the bitrate rows, as on PC; internet play has its own section, the handover under its switch
        assertEquals(stream.order("ps_unlock_bitrate") + 1, stream.order("ps_metered_bitrate"))
        assertEquals(stream.order("ps_metered_bitrate") + 1, stream.order("ps_metered_auto_bitrate"))
        val network = PsSettingsTab.NETWORK
        assertEquals(R.string.ps_settings_section_internet, network.section("ps_internet_play"))
        assertEquals(network.order("ps_internet_play") + 1, network.order("ps_internet_handover"))
        // Sign out of PSN closes the internet play section, under the switch and its handover
        assertEquals(R.string.ps_settings_section_internet, network.section("ps_psn_sign_out"))
        assertEquals(network.order("ps_internet_handover") + 1, network.order("ps_psn_sign_out"))
        val picture = PsSettingsTab.PICTURE
        assertEquals(R.string.settings_native_section_displays, picture.section("checkbox_enable_pip"))
        assertTrue(picture.order("checkbox_sgsr") < picture.order("list_sgsr_quality"))
        assertTrue(picture.order("checkbox_enable_perf_overlay") < picture.order("checkbox_enable_perf_overlay_lite"))
        val controls = PsSettingsTab.CONTROLLER
        assertTrue(controls.order("checkbox_enable_rumble") < controls.order("checkbox_vibrate_fallback"))
        assertTrue(controls.order("checkbox_gamepad_motion_fallback") < controls.order("checkbox_force_device_motion"))
        assertTrue(controls.order("ps_gyro_aim") < controls.order("ps_gyro_aim_h"))
        assertTrue(controls.order("ps_gyro_aim") < controls.order("ps_gyro_aim_v"))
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
