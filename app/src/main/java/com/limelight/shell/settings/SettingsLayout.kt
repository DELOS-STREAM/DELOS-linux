package com.limelight.shell.settings

import androidx.annotation.StringRes
import com.limelight.R
import com.limelight.ps.PsPrefs
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.Symbols
import com.limelight.xbox.XboxPrefs

/** Android's presentation order, shared by XML, native and injected settings rows, of every side: a side shows its rows of it ([SettingScopes]).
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
            XboxPrefs.SIZE,
            "list_fps",
            "seekbar_bitrate_kbps",
            PsPrefs.AUTO_BITRATE,
            "video_format",
            XBOX_FORMAT,
            "list_pyrowave_chroma",
            // HDR is part of the stream's format (owner, 2026-11-29): under the codec and its PyroWave color detail
            "checkbox_enable_hdr",
            "link_test",
            "link_use_recommended",
            "edit_diy_w_h",
            "custom_refresh_rate",
            "edit_diy_bitrate",
            "seekbar_metered_bitrate_kbps",
            PsPrefs.METERED_BITRATE,
            PsPrefs.METERED_AUTO_BITRATE,
            PsPrefs.UNLOCK_BITRATE,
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
            PsPrefs.KEYFRAME_ON_LOSS,
            PsPrefs.VISIBLE_LOSS,
            PsPrefs.VIDEO_QUEUE,
        )),
        // Internet play (Android, PS5): the opt-in, the handover of a home stream to it, and the sign-out of the PSN sign-in it keeps
        Section(SettingsTab.STREAM, R.string.ps_settings_section_internet, listOf(
            PsPrefs.INTERNET_PLAY,
            PsPrefs.INTERNET_HANDOVER,
            PsPrefs.PSN_SIGN_OUT,
        )),
        Section(SettingsTab.STREAM, R.string.xbox_side_cloud, listOf(
            XBOX_SERVER,
        )),
        Section(SettingsTab.DISPLAY, R.string.settings_section_picture, listOf(
            "list_video_scale_mode",
            CameraCutout.KEY,
            "seekbar_resolution_scale_factor",
            "checkbox_auto_orientation",
            "checkbox_auto_invert_video_resolution",
            "checkbox_enable_view_top_center",
            "checkbox_full_range",
            "checkbox_remember_zoom_pan",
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
            PsPrefs.SOUND_ON_DEVICE,
            "checkbox_host_audio",
            PsPrefs.AUDIO_BUFFER,
            PsPrefs.SWAP_CHANNELS,
            PsPrefs.MICROPHONE,
        )),
        Section(SettingsTab.AUDIO, R.string.settings_native_section_interface, listOf(
            "ui_sounds",
        )),
    ) + ControlsPages.ALL.flatMap { page ->
        // Controls is a list of subpages (ControlsPages): their groups in order, then the page's advanced rows
        page.groups.map { Section(SettingsTab.CONTROLS, it.title ?: page.label, it.keys) } +
            listOf(Section(SettingsTab.CONTROLS, R.string.debug_advanced_label, page.advanced)).filter { it.keys.isNotEmpty() }
    } + listOf(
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
        Section(SettingsTab.DEVICES, R.string.settings_native_section_paired_devices, listOf(
            "devices_manage",
            "devices_pair",
            CONSOLE_ADD,
        )),
        Section(SettingsTab.DEVICES, R.string.settings_native_section_startup, listOf(
            "ui_default_pc",
            "ui_skip_start",
        )),
        Section(SettingsTab.ACCOUNT, R.string.settings_native_section_xbox_account, listOf(
            XBOX_PLAN,
            XBOX_HOURS,
            XBOX_PICTURES,
            XBOX_WHO,
            XBOX_SIGN_IN,
            XBOX_SIGN_OUT,
        )),
        Section(SettingsTab.ABOUT, R.string.settings_native_section_delos, listOf(
            "about_version",
            "about_device",
            "list_languages",
            "about_welcome",
            "about_privacy",
        )),
        Section(SettingsTab.ABOUT, R.string.settings_native_section_updates, listOf(
            "about_update_check",
            "about_update_now",
            "about_update_debug_server",
        )),
        Section(SettingsTab.ABOUT, R.string.settings_native_section_diagnostics, listOf(
            "about_diag_logs",
            "diag_report",
            "diag_report_save",
            "diag_share",
            "diag_clear",
            "pref_debug_info",
            "about_ps_remote_play_debug",
            "about_xbox_debug",
            "about_xbox_test_debug",
            "about_xbox_demo_debug",
            "about_network_preview_debug",
            "about_edge_blur_cost_debug",
            "about_hints_reset_debug",
        )),
        Section(SettingsTab.ABOUT, R.string.settings_native_section_game_data, listOf(
            "about_igdb",
            "about_pcgw",
            "about_steam",
            "about_hltb",
        )),
    )

    /** The icon of a section's heading: what the section is about, none of its rows' and not its tab's (`SettingIconsTest`). */
    fun icon(@StringRes title: Int): String = when (title) {
        R.string.settings_section_video -> Symbols.MOVIE
        R.string.settings_section_timing -> Symbols.SCHEDULE
        R.string.settings_section_network -> Symbols.WIFI
        R.string.ps_settings_section_internet -> Symbols.MAP_PIN
        R.string.xbox_side_cloud -> Symbols.CLOUD
        R.string.settings_section_picture -> Symbols.ASPECT_RATIO
        R.string.settings_section_enhancement -> Symbols.SPARKLE
        R.string.settings_section_refresh -> Symbols.REFRESH
        R.string.settings_native_section_displays -> Symbols.DEVICES
        R.string.settings_native_section_statistics -> Symbols.TASK_MANAGER
        R.string.settings_section_stream_audio -> Symbols.VOLUME_HEADPHONES
        R.string.settings_native_section_interface -> Symbols.GRID_VIEW
        R.string.settings_section_colors -> Symbols.STYLE
        R.string.settings_section_backgrounds -> Symbols.LANDSCAPE
        R.string.title_ambient_mode -> Symbols.BRIGHTNESS_MEDIUM
        R.string.settings_native_section_steamgriddb -> Symbols.IMAGE
        R.string.settings_native_section_paired_devices -> Symbols.REMOTE_MONITOR
        R.string.settings_native_section_startup -> Symbols.ROCKET_LAUNCH
        R.string.settings_native_section_xbox_account -> Symbols.BADGE
        R.string.settings_native_section_delos -> Symbols.SAILING
        R.string.settings_native_section_updates -> Symbols.DOWNLOAD
        R.string.settings_native_section_diagnostics -> Symbols.DEBUG
        R.string.settings_native_section_game_data -> Symbols.METADATA
        R.string.settings_section_touchscreen -> Symbols.SWIPE_UP
        R.string.settings_page_mouse -> Symbols.CURSOR
        R.string.title_checkbox_mouse_emulation -> Symbols.JOYSTICK
        R.string.settings_section_onscreen_keyboard -> Symbols.KEYBOARD_FULL
        R.string.settings_section_physical_keyboard -> Symbols.KEY_LAYOUT
        R.string.settings_section_send_keys -> Symbols.SEND
        R.string.settings_section_clipboard -> Symbols.COPY_SUMMARY
        else -> error("A section without an icon") // l10n-ignore: a mistake in the code
    }

    private val byKey = sections.flatMap { section -> section.keys.map { it to section } }.toMap()
    private val positions = sections.flatMap { it.keys }.withIndex().associate { it.value to it.index }

    fun section(key: String): Section? = byKey[key]

    /** The rows of [tab] on [side], in order. */
    fun rows(tab: SettingsTab, side: PlatformSide): List<String> = sections.filter { it.tab == tab }.flatMap { it.keys }.filter { SettingScopes.on(it, side) }

    fun order(key: String): Int = positions[key] ?: Int.MAX_VALUE
}
