package com.limelight.shell.settings

import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.binding.video.AmbientSettings
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ps.PsPrefs
import com.limelight.shell.StatsPosition
import com.limelight.shell.StatsSize
import com.limelight.shell.companion.CompanionDim
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.PlatformSide.PC
import com.limelight.shell.side.PlatformSide.PLAYSTATION
import com.limelight.shell.side.PlatformSide.XBOX
import com.limelight.utils.RumblePreferences
import com.limelight.xbox.XboxPrefs

/**
 * Whose value every row of the settings holds, on each side ([PlatformSide]): the player's one value for all of them ([Scope.GLOBAL]), the
 * side's own ([Scope.OWN]), or no such row there (null). The settings screen, its search, the badges, the help's sentence, "Use for ... too"
 * and the storage ([ConsoleStorage]) all read this one table; a new row without an entry fails `SettingScopesTest`.
 *
 * Global is what belongs to the device or to the player's habits; own is what shapes a platform's picture, sound and game. A row a side
 * leaves out makes no sense there. A row some sides keep under another key is one row with [twins].
 */
internal object SettingScopes {
    enum class Scope { GLOBAL, OWN }

    /** The scope of the row [key] on [side]; null: the side has no such row. */
    fun of(key: String, side: PlatformSide): Scope? = when (key) {
        in GLOBAL -> Scope.GLOBAL
        else -> Scope.OWN.takeIf { side in OWN[key].orEmpty() }
    }

    /** Whether the settings of [side] have the row [key] (a device may hide it still). */
    fun on(key: String, side: PlatformSide): Boolean = of(key, side) != null

    /** Whether [key] is one value for every side. */
    fun global(key: String): Boolean = key in GLOBAL

    /** Whether the table knows the row [key]. */
    fun known(key: String): Boolean = key in GLOBAL || key in OWN

    /** The key [side] keeps the row [key] of another side under; null: it has no such row, or the row is global. */
    fun keyOn(key: String, side: PlatformSide): String? {
        if (global(key)) return null
        return (twins.firstOrNull { key in it } ?: setOf(key)).firstOrNull { side in OWN[it].orEmpty() }
    }

    /** The other sides that have a value of their own for the row [key]. */
    fun others(key: String, side: PlatformSide): List<PlatformSide> = PlatformSide.entries.filter { it != side && keyOn(key, it) != null }

    /** Rows of one meaning under a key of their own: a PC's and the consoles', or an XBOX's. */
    private val twins: List<Set<String>> = listOf(
        setOf("list_resolution", XboxPrefs.SIZE),
        setOf("video_format", XBOX_FORMAT),
        setOf("seekbar_metered_bitrate_kbps", PsPrefs.METERED_BITRATE),
        setOf("checkbox_sound_on_device", PsPrefs.SOUND_ON_DEVICE),
        setOf("checkbox_dualsense_usb", PsPrefs.DUALSENSE_USB),
    )

    private val GLOBAL: Set<String> = setOf(
        // The device's screen, chip and pads
        CameraCutout.KEY, "gpu_benchmark_run", IGNORE_LIMITS_KEY, SettingsCapabilities.WINDOW_FULLSCREEN_KEY,
        "display_second_role", "display_main_screen", CompanionDim.KEY_ENABLED, CompanionDim.KEY_MINUTES,
        "checkbox_usb_driver", "checkbox_usb_bind_all", "checkbox_multi_controller", "checkbox_enable_joyconfix",
        // The player's habits
        StatsSize.KEY, StatsPosition.KEY, "ui_sounds", "ui_haptics", "checkbox_system_text_keyboard",
        StreamMenuSettings.KEY_BUTTONS, StreamMenuSettings.KEY_SWIPE,
        "ui_dark", "ui_interface_size", "ui_reduced_motion", "ui_edge_blur", "ui_clock", DISCORD_PRESENCE_KEY,
        // The app
        "about_version", "about_device", "list_languages", "about_welcome", "about_privacy", "about_update_check", "about_update_now", "about_update_debug_server",
        "about_diag_logs", "diag_report", "diag_report_save", "diag_share", "diag_clear", "pref_debug_info",
        "about_ps_remote_play_debug", "about_xbox_debug", "about_xbox_test_debug", "about_xbox_demo_debug", "about_network_preview_debug",
        "about_edge_blur_cost_debug", "about_hints_reset_debug",
        "about_igdb", "about_pcgw", "about_steam", "about_hltb",
    )

    private val OWN: Map<String, Set<PlatformSide>> = buildMap {
        fun rows(vararg sides: PlatformSide, keys: Collection<String>) { val on = sides.toSet(); keys.forEach { check(put(it, on) == null) { it } } }
        rows(PC, PLAYSTATION, XBOX, keys = listOf(
            "list_fps", "seekbar_bitrate_kbps",
            "frame_pacing", "pref_low_latency_frame_balance", "checkbox_ultra_low_latency", "checkbox_async_decode", "checkbox_prevent_packet_loss",
            "list_video_scale_mode", "checkbox_auto_orientation", "checkbox_enable_view_top_center", "checkbox_remember_zoom_pan",
            "checkbox_sgsr", "list_sgsr_quality", "list_sgsr_supersampling_level", "list_pearl_net", "seekbar_sgsr_sharpness", "list_frame_generation",
            "list_vrr", "checkbox_reduce_refresh_rate", "checkbox_enforce_display_mode", "checkbox_enable_pip",
            "checkbox_enable_perf_overlay", "checkbox_enable_perf_overlay_lite", "checkbox_enable_audiofx",
            "seekbar_deadzone", "checkbox_flip_face_buttons",
            "checkbox_enable_rumble", RumblePreferences.FEEL, RumblePreferences.INTENSITY, PreferenceConfiguration.DEVICE_VIBRATION_PREF_STRING,
            "seekbar_vibrate_fallback_strength",
            "checkbox_gamepad_motion_sensors", PreferenceConfiguration.DEVICE_MOTION_PREF_STRING, "seekbar_gyro_smoothing", "checkbox_gamepad_motion_other_pads",
            GeranosPrefs.ENABLED, GeranosPrefs.ONLY_WITHOUT, GeranosPrefs.LAYOUT, GeranosPrefs.PINS, GeranosPrefs.MAIN, GeranosPrefs.SENSITIVITY, GeranosPrefs.INVERT, GeranosPrefs.DEAD_ZONE,
            GeranosPrefs.SIZE, GeranosPrefs.OPACITY, GeranosPrefs.TOGGLES, GeranosPrefs.HAPTICS, GeranosPrefs.RUMBLE,
            "checkbox_disable_warnings",
        ) + GeranosPrefs.PLACES.keys + AmbientSettings.KEYS)
        rows(PC, PLAYSTATION, keys = listOf("list_resolution", "video_format", "checkbox_enable_hdr"))
        rows(PLAYSTATION, XBOX, keys = listOf(
            PsPrefs.AUTO_BITRATE, PsPrefs.METERED_BITRATE, PsPrefs.METERED_AUTO_BITRATE, PsPrefs.KEYFRAME_ON_LOSS, PsPrefs.VISIBLE_LOSS, PsPrefs.VIDEO_QUEUE,
            PsPrefs.SOUND_ON_DEVICE, PsPrefs.AUDIO_BUFFER, PsPrefs.SWAP_CHANNELS, PsPrefs.MICROPHONE,
            PsPrefs.GYRO_AIM, PsPrefs.GYRO_AIM_H, PsPrefs.GYRO_AIM_V, CONSOLE_ADD,
        ))
        rows(PLAYSTATION, keys = listOf(PsPrefs.UNLOCK_BITRATE, PsPrefs.INTERNET_PLAY, PsPrefs.INTERNET_HANDOVER, PsPrefs.PSN_SIGN_OUT, PsPrefs.DUALSENSE_USB,
            PsPrefs.TOUCHSCREEN_TOUCHPAD))
        rows(XBOX, keys = listOf(XboxPrefs.SIZE, XBOX_FORMAT, XBOX_SERVER, XBOX_PLAN, XBOX_HOURS, XBOX_PICTURES, XBOX_WHO, XBOX_SIGN_IN, XBOX_SIGN_OUT))
        rows(PC, keys = listOf(
            AspectRatios.KEY, "list_pyrowave_chroma", "link_test", "link_use_recommended", "edit_diy_w_h", "custom_refresh_rate", "edit_diy_bitrate",
            "seekbar_metered_bitrate_kbps", "checkbox_unlock_fps",
            "seekbar_resolution_scale_factor", "checkbox_auto_invert_video_resolution", "checkbox_full_range", "checkbox_use_virtual_display",
            // A console's stream cannot open on an external display yet; once it can, the row is global
            "checkbox_enable_fullexdisplay",
            "list_audio_config", "checkbox_low_latency_audio", "checkbox_sound_on_device", "checkbox_host_audio",
            // A console takes no battery report, no mouse, no keys and no clipboard
            "checkbox_dualsense_usb", "checkbox_gamepad_enable_battery_report", GeranosPrefs.CAMERA,
            "mouse_mode_list", "seekbar_touchpad_sensitivity_opacity", "checkbox_enable_touch_sensitivity", "seekbar_touch_sensitivity_opacity_x",
            "checkbox_multi_touch_gestures", "checkbox_absolute_mouse_mode", "seekbar_trackpad_sensitivity_x", "checkbox_mouse_emulation", "analog_scrolling",
            "checkbox_gamepad_touchpad_as_mouse", "checkbox_enable_global_touch_sensitivity", "checkbox_enable_touch_sensitivity_rotation_auto",
            "checkbox_mouse_local_cursor", "checkbox_mouse_nav_buttons", "checkbox_trackpad_swap_axis", "checkbox_trackpad_drag_drop_vibration",
            "seekbar_trackpad_drag_drop_threshold",
            "seekbar_keyboard_axi_opacity", "checkbox_vibrate_keyboard", "checkbox_enable_sticky_modifier_key_virtual_keyboard", "checkbox_right_alt_as_meta",
            "import_special_button_file", "option_help_custom_keys", "checkbox_smart_clipboard_sync", "checkbox_enable_commit_text", "checkbox_force_qwerty",
            "checkbox_ignore_synth_events", "checkbox_enable_clear_default_special_button", "checkbox_smart_clipboard_sync_toast", "checkbox_hide_clipboard_content",
            // A console's side has its own colours and background
            "ui_material_you", "ui_palette", "ui_match_game_colors", "ui_background", "ui_hero_background", "ui_hero_blur", "ui_hero_opacity",
            "covers_sgdb_key", "covers_sgdb_phone", "covers_sgdb_auto", "covers_sgdb_missing", "covers_sgdb_refresh", "covers_sgdb_choose",
            "devices_manage", "devices_pair", "ui_default_pc", "ui_skip_start",
        ))
    }
}

/** Adds a console: the screens the start screen's own tile opens. */
internal const val CONSOLE_ADD = "console_add"

/** The rows only an XBOX has that are no setting of its file: the picture's format, the cloud's server and the account. */
internal const val XBOX_FORMAT = "xbox_format"
/** Not a setting of the file: the choice is kept for each account ([com.limelight.xbox.XboxPrefs.server]). */
internal const val XBOX_SERVER = "xbox_server"
internal const val XBOX_PLAN = "xbox_plan"
internal const val XBOX_HOURS = "xbox_hours"
internal const val XBOX_PICTURES = "xbox_pictures"
internal const val XBOX_WHO = "xbox_who"
internal const val XBOX_SIGN_IN = "xbox_sign_in"
internal const val XBOX_SIGN_OUT = "xbox_sign_out"
