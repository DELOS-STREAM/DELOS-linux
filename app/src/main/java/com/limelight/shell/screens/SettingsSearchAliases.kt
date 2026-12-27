package com.limelight.shell.screens

import com.limelight.shell.platform.ShellText
import com.limelight.R

/**
 * The extra words a settings row can be found by besides its own texts: synonyms and the earlier names of renamed rows.
 *
 * Two kinds, both always searched: the **English** words ([ENGLISH]: the earlier English names and the terms gamers search
 * for in any language; data, not interface text) and the **localized** synonyms of the current language
 * (`settings_search_alias_*`, space-separated words that are never shown). A language therefore finds a row by its own words
 * and by the English ones.
 */
internal object SearchAliases {
    private val ENGLISH = mapOf(
        "checkbox_gamepad_motion_sensors" to "allow use of gamepad motion sensors motion sensor",
        "checkbox_gamepad_motion_other_pads" to "gyro xbox steam deck controller playstation motion sensors",
        "checkbox_gamepad_motion_fallback" to "emulate gamepad motion sensor support motion sensors",
        "checkbox_force_device_motion" to "always use device's motion sensors motion sensors always use built-in device gyroscope",
        "seekbar_gyro_smoothing" to "gyroscope stabilisation stabilization motion sensors",
        // Camera cutout: the words a punch hole, notch or Dynamic Island goes by (DELOS for Apple SettingsSearch.swift)
        com.limelight.shell.settings.CameraCutout.KEY to "notch punch hole dynamic island display cutout safe area",
        "list_vrr" to "vrr arr adaptive refresh rate freesync g-sync variable",
        // Titled by its product name (DELOS Tide): what it is stays searchable
        "list_frame_generation" to "frame generation fg interpolation extrapolation",
        // Ambient mode: the words TV lighting goes by (DELOS for Apple SettingsSearch.swift)
        "checkbox_ambient_mode" to AMBIENT_TERMS,
        "list_ambient_style" to AMBIENT_TERMS,
        "seekbar_ambient_opacity" to AMBIENT_TERMS,
        "seekbar_ambient_blur" to AMBIENT_TERMS,
        // Remove letterboxing: the words a film-like cutscene's bars go by
        "checkbox_ambient_remove_letterbox" to "ambilight letterbox pillarbox black bars crop cinematic cutscene widescreen 21:9 4:3",
        // Theme: the row's own texts hold only the chosen theme's help
        "ui_dark" to "auto automatic system dark light night mode",
        // Rows renamed from "game" to "app": the old word stays searchable.
        "ui_match_game_colors" to "game",
        "ui_hero_background" to "game",
        "ui_hero_blur" to "game",
        "ui_hero_opacity" to "game",
        "covers_sgdb_choose" to "game",
        // Edge blur: what a fading, blurring scroll edge goes by
        "ui_edge_blur" to "edge fade dissolve scroll blur",
        LINK_TEST_ROW to "bandwidth probe measure speed network wifi",
        LINK_USE_ROW to "recommended bitrate link",
        // Earlier English titles of the rows renamed in the settings text review (2026-11-29), so old names still find them.
        "custom_refresh_rate" to "custom refresh rate",
        "seekbar_metered_bitrate_kbps" to "video bitrate on metered networks",
        "frame_pacing" to "video frame pacing",
        "pref_low_latency_frame_balance" to "lfr",
        "checkbox_ultra_low_latency" to "ultra low latency",
        "list_video_scale_mode" to "video scale mode",
        "seekbar_resolution_scale_factor" to "resolution scale factor",
        "checkbox_auto_orientation" to "auto orientation",
        "checkbox_auto_invert_video_resolution" to "auto invert resolution",
        "checkbox_enable_view_top_center" to "display in top center",
        "checkbox_enable_hdr" to "enable hdr",
        "checkbox_sgsr" to "upscaler upscaling super resolution",
        "checkbox_enforce_display_mode" to "enforce display mode",
        "checkbox_use_virtual_display" to "use virtual display",
        "checkbox_enable_fullexdisplay" to "fully external display mode",
        "list_audio_config" to "surround sound configuration",
        "checkbox_enable_audiofx" to "enable system equalizer support",
        "checkbox_low_latency_audio" to "hdmi tv box audio delay sync aaudio",
        "checkbox_sound_on_device" to "keep the sound on the device",
        "checkbox_multi_controller" to "automatic gamepad presence detection",
        "seekbar_deadzone" to "adjust analog stick deadzone",
        "checkbox_flip_face_buttons" to "flip face buttons",
        "checkbox_usb_driver" to "xbox 360/one/nintendopro usb gamepad driver",
        "checkbox_usb_bind_all" to "override native xbox gamepad support",
        "checkbox_enable_joyconfix" to "compatible with switch joycon",
        "checkbox_gamepad_enable_battery_report" to "enable battery status report for gamepad",
        "checkbox_enable_rumble" to "enable rumble",
        "controller_rumble_intensity" to "controller rumble intensity",
        "checkbox_vibrate_fallback" to "emulate rumble support with vibration",
        "checkbox_enable_device_rumble" to "force vibration on device",
        "seekbar_vibrate_fallback_strength" to "adjust emulated rumble intensity",
        "checkbox_mouse_emulation" to "mouse emulation via gamepad",
        "analog_scrolling" to "use an analog stick to scroll",
        "checkbox_gamepad_touchpad_as_mouse" to "always control mouse with touchpad",
        "checkbox_mouse_local_cursor" to "use local mouse cursor",
        "checkbox_multi_touch_gestures" to "enable multi-touch gestures",
        "checkbox_mouse_nav_buttons" to "enable forward/back mouse buttons",
        "checkbox_absolute_mouse_mode" to "remote desktop mouse mode",
        "seekbar_trackpad_sensitivity_x" to "trackpad sensitivity x",
        "seekbar_trackpad_sensitivity_y" to "trackpad sensitivity y",
        "checkbox_trackpad_drag_drop_vibration" to "enable vibration for drag-and-drop on trackpad",
        "seekbar_trackpad_drag_drop_threshold" to "hold duration for drag-and-drop activation on trackpad",
        "checkbox_trackpad_swap_axis" to "swap x and y axis of the trackpad input",
        "checkbox_force_qwerty" to "force qwerty layout",
        "checkbox_ignore_synth_events" to "ignore synthetic events",
        "checkbox_enable_commit_text" to "enable commit-text input (swipe/voice)",
        "checkbox_host_audio" to "play audio on pc",
        "checkbox_smart_clipboard_sync" to "smart clipboard sync",
        "checkbox_smart_clipboard_sync_toast" to "clipboard sync toast",
        "checkbox_hide_clipboard_content" to "hide clipboard content",
        "checkbox_enable_pip" to "enable picture-in-picture observer mode",
        "onscreen_keyboard_autofit" to "virtual full keyboard disable autofit",
        "seekbar_onscreen_keyboard_height" to "virtual full keyboard height",
        "seekbar_onscreen_keyboard_width" to "virtual full keyboard width",
        "list_onscreen_keyboard_align_mode" to "virtual full keyboard align mode",
        "seekbar_keyboard_axi_opacity" to "virtual full keyboard opacity",
        "checkbox_disable_warnings" to "disable warning messages",
        "checkbox_hide_osc_when_has_gamepad" to "hide osc when using controller",
        "checkbox_vibrate_osc" to "enable vibration",
        "checkbox_only_show_L3R3" to "only show l3 and r3",
        "checkbox_show_guide_button" to "show guide button",
        "checkbox_enable_analog_stick_new" to "free analog stick",
        "seekbar_osc_free_analog_stick_opacity" to "free analog stick background opacity",
        "option_reset_osc_preference" to "clear saved on-screen controls layout",
        "checkbox_enable_clear_default_special_button" to "disable default special keys",
        "checkbox_vibrate_keyboard" to "enable vibration",
        "checkbox_enable_touch_sensitivity" to "touch screen sensitivity",
        "checkbox_enable_global_touch_sensitivity" to "touch screen sensitivity global effect",
        "checkbox_enable_touch_sensitivity_rotation_auto" to "automatically return to screen center when touch coordinates exceed boundary",
        "seekbar_touch_sensitivity_opacity_x" to "screen sensitivity adjustment x axis",
        "seekbar_touch_sensitivity_opacity_y" to "screen sensitivity adjustment y axis",
        "seekbar_touchpad_sensitivity_opacity" to "touchpad sensitivity x axis",
        "seekbar_touchpad_sensitivity_y_opacity" to "touchpad sensitivity y axis",
        "checkbox_enable_perf_overlay" to "show performance stats while streaming",
        "checkbox_enable_perf_overlay_lite" to "compact mode",
        "seekbar_stats_size" to "statistics overlay size",
        "list_pyrowave_chroma" to "pyrowave chroma",
        "checkbox_unlock_fps" to "unlock all possible frame rates",
        "checkbox_reduce_refresh_rate" to "allow refresh rate reduction",
        "checkbox_full_range" to "force full range video",
        "option_help_custom_keys" to "custom keys help",
    )

    private val LOCALIZED = mapOf(
        "checkbox_gamepad_motion_sensors" to R.string.settings_search_alias_motion_sensors,
        "checkbox_gamepad_motion_other_pads" to R.string.settings_search_alias_motion_sensors,
        "checkbox_gamepad_motion_fallback" to R.string.settings_search_alias_motion_sensors,
        "checkbox_force_device_motion" to R.string.settings_search_alias_motion_sensors,
        "seekbar_gyro_smoothing" to R.string.settings_search_alias_gyro_smoothing,
        "ui_dark" to R.string.settings_native_help_theme_auto,
        "ui_match_game_colors" to R.string.settings_search_alias_game,
        "ui_hero_background" to R.string.settings_search_alias_game,
        "ui_hero_blur" to R.string.settings_search_alias_game,
        "ui_hero_opacity" to R.string.settings_search_alias_game,
        "covers_sgdb_choose" to R.string.settings_search_alias_game,
        LINK_TEST_ROW to R.string.settings_search_alias_link_test,
        LINK_USE_ROW to R.string.settings_search_alias_link_use,
        "list_frame_generation" to R.string.subtitle_frame_generation,
        "checkbox_sgsr" to R.string.subtitle_sgsr,
    )

    /** The English and the localized alias words of the row [key], empty when it has none. */
    fun terms(res: ShellText, key: String): String =
        listOfNotNull(ENGLISH[key], LOCALIZED[key]?.let { res.getString(it) }).joinToString(" ")

    private const val AMBIENT_TERMS = "ambilight bias lighting letterbox black bars background glow blur"
}
