package com.limelight.shell.ps

import androidx.annotation.StringRes
import com.limelight.R
import com.limelight.shell.ui.Symbols

internal data class PsSettingsSection(@StringRes val title: Int, val keys: List<String>)

/** Settings → Appearance → Edge blur ([com.limelight.shell.settings.EdgeBlur]): the profile's one value, a row on both settings screens. */
internal const val EDGE_BLUR_KEY = "ui_edge_blur"

/** Presentation only: console settings retain their own stores, capabilities and dependencies. */
internal enum class PsSettingsTab(@StringRes val label: Int, val icon: String, val sections: List<PsSettingsSection>) {
    STREAM(R.string.settings_tab_stream, Symbols.CAST, listOf(
        // As on PC (SettingsLayout.kt, owner's order): resolution, frame rate, bitrate with its automatic switch right
        // after it, codec, HDR, then the bitrate extra; timing in its own section
        PsSettingsSection(R.string.settings_section_video, listOf(
            "list_resolution",
            "list_fps",
            "seekbar_bitrate_kbps",
            "ps_auto_bitrate",
            "video_format",
            "checkbox_enable_hdr",
            "ps_unlock_bitrate",
            "ps_metered_bitrate",
            "ps_metered_auto_bitrate",
        )),
        PsSettingsSection(R.string.settings_section_timing, listOf(
            "frame_pacing",
        )),
    )),
    PICTURE(R.string.ps_settings_tab_picture, Symbols.MONITOR, listOf(
        PsSettingsSection(R.string.settings_section_picture, listOf(
            "list_video_scale_mode",
            com.limelight.shell.settings.CameraCutout.KEY,
        )),
        PsSettingsSection(R.string.settings_section_enhancement, listOf(
            // The stream menu's Upscaler page order (owner's variant D, 2026-12-14): DELOS Pearl's own rows right under Mode
            "checkbox_sgsr",
            "list_sgsr_quality",
            "list_sgsr_supersampling_level",
            "list_pearl_net",
            "seekbar_sgsr_sharpness",
            "list_frame_generation",
            // As on PC (owner, 2026-12-14): the device benchmark again, then ignoring its limits
            "gpu_benchmark_run",
            "checkbox_ignore_gpu_fit",
        )),
        PsSettingsSection(R.string.settings_native_section_displays, listOf(
            "checkbox_enable_pip",
        )),
        PsSettingsSection(R.string.settings_native_section_statistics, listOf(
            "checkbox_enable_perf_overlay",
            "checkbox_enable_perf_overlay_lite",
            "seekbar_stats_size",
        )),
    )),
    NETWORK(R.string.ps_settings_tab_network, Symbols.NETWORK_CHECK, listOf(
        PsSettingsSection(R.string.settings_section_network, listOf(
            "checkbox_prevent_packet_loss",
            "ps_keyframe_on_loss",
            "ps_visible_loss",
            "ps_video_queue",
        )),
        // Internet play (Android, PS5): the opt-in, the handover of a home stream to it, and the sign-out of the PSN sign-in it keeps
        PsSettingsSection(R.string.ps_settings_section_internet, listOf(
            "ps_internet_play",
            "ps_internet_handover",
            "ps_psn_sign_out",
        )),
    )),
    CONTROLLER(R.string.settings_tab_controls, Symbols.SPORTS_ESPORTS, listOf(
        PsSettingsSection(R.string.settings_section_controllers, listOf(
            "seekbar_deadzone",
            "checkbox_flip_face_buttons",
            "ps_dualsense_usb",
            "ps_touchscreen_touchpad",
        )),
        PsSettingsSection(R.string.settings_section_rumble, listOf(
            "checkbox_enable_rumble",
            "list_rumble_feel",
            "controller_rumble_intensity",
            "checkbox_vibrate_fallback",
        )),
        PsSettingsSection(R.string.settings_section_motion, listOf(
            "checkbox_gamepad_motion_fallback",
            "checkbox_force_device_motion",
            "seekbar_gyro_smoothing",
            "ps_gyro_aim",
            "ps_gyro_aim_h",
            "ps_gyro_aim_v",
        )),
    )),
    AUDIO(R.string.settings_tab_audio, Symbols.GRAPHIC_EQ, listOf(
        PsSettingsSection(R.string.settings_section_stream_audio, listOf(
            "ps_sound_on_device",
            "ps_audio_buffer",
            "ps_swap_channels",
            "ps_microphone",
        )),
    )),
    // The last tab, named and drawn as the PC settings' Appearance tab, holds Ambient mode (#174, as DELOS for Apple; the console keeps
    // its own values, which its stream's More → Visuals reads and writes) and Edge blur (owner, 2026-12-15: the profile's one value, the
    // same as the PC settings' Appearance → Interface row; not on a TV)
    APPEARANCE(R.string.settings_tab_appearance, Symbols.APPEARANCE, listOf(
        PsSettingsSection(R.string.title_ambient_mode, com.limelight.binding.video.AmbientSettings.KEYS),
        PsSettingsSection(R.string.settings_native_section_interface, listOf(EDGE_BLUR_KEY)),
    ));

    private val keys = sections.flatMap { it.keys }
    /** The catalog's rows of this tab (the console's own `ps_` rows and the profile's Edge blur are built apart). */
    val classic: List<String> = keys.filterNot { it.startsWith("ps_") || it == EDGE_BLUR_KEY }
    private val byKey = sections.flatMap { section -> section.keys.map { it to section.title } }.toMap()
    private val positions = keys.withIndex().associate { it.value to it.index }

    fun section(key: String): Int = byKey.getValue(key)
    fun order(key: String): Int = positions.getValue(key)

    companion object {
        /** The tabs with a row the device shows: a tab whose rows it hides all (Appearance where the stream draws no Ambient fill) is left out. */
        fun visible(hidden: Set<String>): List<PsSettingsTab> = entries.filter { tab -> tab.keys.any { it.startsWith("ps_") || it !in hidden } }

        /**
         * Whether [key] has a row while a Kishi V3 Pro XL is connected ([sensa]): it plays the DualSense haptics as Sensa HD frames,
         * which the Rumble feel presets do not shape, so that row is left out; the strength stays.
         */
        fun shows(key: String, sensa: Boolean): Boolean = !(sensa && key == "list_rumble_feel")
    }
}
