package com.limelight.shell.settings

import androidx.annotation.StringRes
import com.limelight.R

/** Android's presentation order, shared by XML, native and injected settings rows.
 * Legacy XML categories remain intact because capability filtering also uses their identities.
 * This table never defines values, defaults, dependencies or visibility.
 */
internal object SettingsLayout {
    data class Section(val tab: SettingsTab, @StringRes val title: Int, val keys: List<String>)

    val sections: List<Section> = listOf(
        Section(SettingsTab.STREAM, R.string.settings_section_video, listOf(
            // Owner's order (2026-11-29): the four basics, the link test and its advice, then the custom
            // values in the same order, then the rest. The aspect ratio first (owner, 2026-12-01): it filters the resolutions
            AspectRatios.KEY,
            "list_resolution",
            "list_fps",
            "seekbar_bitrate_kbps",
            "video_format",
            "list_pyrowave_chroma",
            // HDR is part of the stream's format (owner, 2026-11-29): under the codec and its PyroWave color detail
            "checkbox_enable_hdr",
            "link_test",
            "link_use_recommended",
            "edit_diy_w_h",
            "custom_refresh_rate",
            "edit_diy_bitrate",
            "seekbar_metered_bitrate_kbps",
            "checkbox_unlock_fps",
        )),
        Section(SettingsTab.STREAM, R.string.settings_section_timing, listOf(
            "frame_pacing",
            "pref_low_latency_frame_balance",
            "checkbox_ultra_low_latency",
            "checkbox_async_decode",
        )),
        Section(SettingsTab.STREAM, R.string.settings_section_network, listOf(
            "checkbox_prevent_packet_loss",
        )),
        Section(SettingsTab.DISPLAY, R.string.settings_section_picture, listOf(
            "list_video_scale_mode",
            CameraCutout.KEY,
            "seekbar_resolution_scale_factor",
            "checkbox_auto_orientation",
            "checkbox_auto_invert_video_resolution",
            "checkbox_enable_view_top_center",
            "checkbox_full_range",
        )),
        Section(SettingsTab.DISPLAY, R.string.settings_section_enhancement, listOf(
            // The stream menu's Upscaler page order (owner's variant D, 2026-12-14): DELOS Pearl's own rows right under Mode
            "checkbox_sgsr",
            "list_sgsr_quality",
            "list_sgsr_supersampling_level",
            "list_pearl_net",
            "seekbar_sgsr_sharpness",
            "list_frame_generation",
            "gpu_benchmark_run",
            "checkbox_ignore_gpu_fit",
        )),
        Section(SettingsTab.DISPLAY, R.string.settings_section_refresh, listOf(
            "list_vrr",
            "checkbox_reduce_refresh_rate",
            "checkbox_enforce_display_mode",
        )),
        Section(SettingsTab.DISPLAY, R.string.settings_native_section_displays, listOf(
            "checkbox_use_virtual_display",
            "checkbox_enable_fullexdisplay",
            "checkbox_enable_pip",
            "checkbox_window_fullscreen",
            "display_second_role",
            "display_main_screen",
            "display_companion_dim",
            "display_companion_dim_minutes",
        )),
        Section(SettingsTab.DISPLAY, R.string.settings_native_section_statistics, listOf(
            "checkbox_enable_perf_overlay",
            "checkbox_enable_perf_overlay_lite",
            "seekbar_stats_size",
            "ui_stats_position",
        )),
        Section(SettingsTab.AUDIO, R.string.settings_section_stream_audio, listOf(
            "list_audio_config",
            "checkbox_enable_audiofx",
            "checkbox_low_latency_audio",
            "checkbox_sound_on_device",
            "checkbox_host_audio",
        )),
        Section(SettingsTab.AUDIO, R.string.settings_native_section_interface, listOf(
            "ui_sounds",
        )),
        // The first thing in Controls (owner, 2026-12-22): on a phone the touch controls are the gamepad
        Section(SettingsTab.CONTROLS, R.string.subtitle_geranos, listOf(
            "checkbox_geranos",
            "list_geranos_layout",
            "list_geranos_pins",
            "list_geranos_main",
            "list_geranos_camera",
            "seekbar_geranos_sensitivity",
            "checkbox_geranos_invert",
            "seekbar_geranos_dead_zone",
            "seekbar_geranos_size",
            "seekbar_geranos_opacity",
            "checkbox_geranos_toggle",
            "checkbox_geranos_haptics",
        )),
        Section(SettingsTab.CONTROLS, R.string.settings_section_controllers, listOf(
            "checkbox_multi_controller",
            "seekbar_deadzone",
            "checkbox_flip_face_buttons",
            "checkbox_usb_driver",
            "checkbox_usb_bind_all",
            "checkbox_dualsense_usb",
            "checkbox_enable_joyconfix",
            "checkbox_gamepad_enable_battery_report",
        )),
        Section(SettingsTab.CONTROLS, R.string.settings_section_rumble, listOf(
            "checkbox_enable_rumble",
            "list_rumble_feel",
            "controller_rumble_intensity",
            "checkbox_vibrate_fallback",
            "checkbox_enable_device_rumble",
            "seekbar_vibrate_fallback_strength",
        )),
        Section(SettingsTab.CONTROLS, R.string.settings_section_motion, listOf(
            "checkbox_gamepad_motion_sensors",
            "checkbox_gamepad_motion_other_pads",
            "checkbox_gamepad_motion_fallback",
            "checkbox_force_device_motion",
            "seekbar_gyro_smoothing",
        )),
        Section(SettingsTab.CONTROLS, R.string.settings_section_mouse, listOf(
            "checkbox_mouse_emulation",
            "analog_scrolling",
            "mouse_mode_list",
            "checkbox_absolute_mouse_mode",
            "seekbar_trackpad_sensitivity_x",
            "seekbar_trackpad_sensitivity_y",
            "checkbox_trackpad_swap_axis",
            "checkbox_trackpad_drag_drop_vibration",
            "seekbar_trackpad_drag_drop_threshold",
            "checkbox_enable_touch_sensitivity",
            "checkbox_enable_global_touch_sensitivity",
            "checkbox_enable_touch_sensitivity_rotation_auto",
            "seekbar_touch_sensitivity_opacity_x",
            "seekbar_touch_sensitivity_opacity_y",
            "seekbar_touchpad_sensitivity_opacity",
            "seekbar_touchpad_sensitivity_y_opacity",
            "checkbox_remember_zoom_pan",
            "checkbox_gamepad_touchpad_as_mouse",
            "checkbox_mouse_local_cursor",
            "checkbox_mouse_nav_buttons",
            "checkbox_multi_touch_gestures",
        )),
        Section(SettingsTab.CONTROLS, R.string.debug_section_osc, listOf(
            "checkbox_show_onscreen_controls",
            "seekbar_osc_opacity",
            "checkbox_hide_osc_when_has_gamepad",
            "checkbox_vibrate_osc",
            "checkbox_only_show_L3R3",
            "checkbox_show_guide_button",
            "checkbox_enable_analog_stick_new",
            "seekbar_osc_free_analog_stick_opacity",
            "option_reset_osc_preference",
        )),
        Section(SettingsTab.CONTROLS, R.string.settings_section_physical_keyboard, listOf(
            "checkbox_force_qwerty",
            "checkbox_right_alt_as_meta",
            "checkbox_ignore_synth_events",
            "checkbox_enable_commit_text",
        )),
        Section(SettingsTab.CONTROLS, R.string.settings_section_onscreen_keyboard, listOf(
            "checkbox_system_text_keyboard",
            "onscreen_keyboard_autofit",
            "seekbar_onscreen_keyboard_height",
            "seekbar_onscreen_keyboard_width",
            "list_onscreen_keyboard_align_mode",
            "seekbar_keyboard_axi_opacity",
            "checkbox_vibrate_keyboard",
            "checkbox_enable_sticky_modifier_key_virtual_keyboard",
        )),
        Section(SettingsTab.CONTROLS, R.string.settings_section_send_keys, listOf(
            "checkbox_enable_clear_default_special_button",
            "import_special_button_file",
            "option_help_custom_keys",
        )),
        Section(SettingsTab.CONTROLS, R.string.settings_section_clipboard, listOf(
            "checkbox_smart_clipboard_sync",
            "checkbox_smart_clipboard_sync_toast",
            "checkbox_hide_clipboard_content",
        )),
        Section(SettingsTab.CONTROLS, R.string.settings_native_section_stream_menu, listOf(
            "checkbox_back_game_bar",
            "ui_stream_menu_buttons",
            "ui_stream_menu_swipe",
        )),
        Section(SettingsTab.CONTROLS, R.string.settings_native_section_interface, listOf(
            "ui_haptics",
        )),
        Section(SettingsTab.APPEARANCE, R.string.settings_section_colors, listOf(
            "ui_dark",
            "ui_material_you",
            "ui_palette",
            "ui_match_game_colors",
        )),
        Section(SettingsTab.APPEARANCE, R.string.settings_section_backgrounds, listOf(
            "ui_background",
            "ui_hero_background",
            "ui_hero_blur",
            "ui_hero_opacity",
        )),
        // Ambient mode (#174): between Backgrounds and Interface, as in the approved prototype; also the stream menu's More → Visuals
        Section(SettingsTab.APPEARANCE, R.string.title_ambient_mode, com.limelight.binding.video.AmbientSettings.KEYS),
        Section(SettingsTab.APPEARANCE, R.string.settings_native_section_interface, listOf(
            "ui_interface_size",
            "ui_reduced_motion",
            "ui_edge_blur",
            "ui_clock",
            "checkbox_disable_warnings",
        )),
        Section(SettingsTab.COVERS, R.string.settings_native_section_steamgriddb, listOf(
            "covers_sgdb_key",
            "covers_sgdb_phone",
            "covers_sgdb_auto",
            "covers_sgdb_missing",
            "covers_sgdb_refresh",
            "covers_sgdb_choose",
        )),
        Section(SettingsTab.DEVICES, R.string.settings_native_section_paired_pcs, listOf(
            "devices_manage",
            "devices_pair",
        )),
        Section(SettingsTab.DEVICES, R.string.settings_native_section_startup, listOf(
            "ui_default_pc",
            "ui_skip_start",
        )),
        Section(SettingsTab.ABOUT, R.string.settings_native_section_delos, listOf(
            "about_version",
            "about_based",
            "about_device",
            "list_languages",
            "about_welcome",
        )),
        Section(SettingsTab.ABOUT, R.string.settings_native_section_updates, listOf(
            "about_update_check",
            "about_update_now",
            "about_update_debug_server",
        )),
        Section(SettingsTab.ABOUT, R.string.settings_native_section_diagnostics, listOf(
            "about_diag_logs",
            "pref_debug_info",
            "about_ps_remote_play_debug",
            "about_network_preview_debug",
        )),
        Section(SettingsTab.ABOUT, R.string.settings_native_section_game_data, listOf(
            "about_igdb",
            "about_pcgw",
            "about_steam",
            "about_hltb",
        )),
    )

    private val byKey = sections.flatMap { section -> section.keys.map { it to section } }.toMap()
    private val positions = sections.flatMap { it.keys }.withIndex().associate { it.value to it.index }

    fun section(key: String): Section? = byKey[key]
    fun order(key: String): Int = positions[key] ?: Int.MAX_VALUE
}
