package com.limelight.shell.settings

import androidx.annotation.StringRes
import com.limelight.R
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ps.PsPrefs
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.Symbols

/**
 * A subpage of a settings tab: the tab lists it as an entry ([label], [icon], a line of its main values and [help]) that opens its rows,
 * the usual ones in [groups] and those most players never need under [advanced].
 */
internal class SettingsPage(
    val id: String, @StringRes val label: Int, val icon: String, @StringRes val help: Int, val groups: List<Group>, val advanced: List<String> = emptyList(),
) {
    /** Rows under a heading; without a [title] they are what the page is named after. */
    class Group(@StringRes val title: Int?, vararg keys: String) {
        val keys: List<String> = keys.toList()
    }

    val keys: List<String> = groups.flatMap { it.keys } + advanced

    /** The key of the entry that opens it. */
    val entry: String = ENTRY + id

    /** The heading the row [key] stands under; null: none. */
    @StringRes
    fun heading(key: String): Int? = groups.firstOrNull { key in it.keys }?.title

    /** The page as [side] has it; null when none of its rows is there. */
    fun on(side: PlatformSide, @StringRes help: Int = this.help): SettingsPage? {
        fun List<String>.there() = filter { SettingScopes.on(it, side) }
        return SettingsPage(id, label, icon, help, groups.map { Group(it.title, *it.keys.there().toTypedArray()) }.filter { it.keys.isNotEmpty() }, advanced.there())
            .takeIf { it.keys.isNotEmpty() }
    }

    companion object {
        private const val ENTRY = "page:"

        fun isEntry(key: String): Boolean = key.startsWith(ENTRY)

        /** The row that shows and hides a page's [advanced] rows. */
        const val ADVANCED = "page_advanced"
    }
}

/** The subpages of Controls (owner, 2026-12-31), the same on every side ([on]). */
internal object ControlsPages {
    const val GAMEPAD = "gamepad"
    const val RUMBLE = "rumble"
    const val GYROSCOPE = "gyroscope"
    const val GERANOS = "geranos"
    const val MOUSE = "mouse"
    const val KEYBOARD = "keyboard"
    const val MENU = "menu"

    /** Every row of every side. */
    val ALL: List<SettingsPage> = listOf(
        SettingsPage(GAMEPAD, R.string.settings_page_gamepad, Symbols.SPORTS_ESPORTS, R.string.settings_page_gamepad_help, listOf(
            SettingsPage.Group(null,
                "seekbar_deadzone",
                "checkbox_flip_face_buttons",
                "checkbox_usb_driver",
                "checkbox_dualsense_usb",
                PsPrefs.DUALSENSE_USB,
                PsPrefs.TOUCHSCREEN_TOUCHPAD,
            )), advanced = listOf(
            "checkbox_multi_controller",
            "checkbox_gamepad_enable_battery_report",
            "checkbox_usb_bind_all",
            "checkbox_enable_joyconfix",
        )),
        SettingsPage(RUMBLE, R.string.settings_section_rumble, Symbols.VIBRATION, R.string.settings_page_rumble_help, listOf(
            SettingsPage.Group(null,
                "checkbox_enable_rumble",
                "list_rumble_feel",
                "controller_rumble_intensity",
                PreferenceConfiguration.DEVICE_VIBRATION_PREF_STRING,
                "seekbar_vibrate_fallback_strength",
                "ui_haptics",
            ))),
        SettingsPage(GYROSCOPE, R.string.settings_page_gyroscope, Symbols.MOTION_SENSORS, R.string.settings_page_gyroscope_help, listOf(
            SettingsPage.Group(null,
                "checkbox_gamepad_motion_sensors",
                PsPrefs.GYRO_AIM,
                PsPrefs.GYRO_AIM_H,
                PsPrefs.GYRO_AIM_V,
                PreferenceConfiguration.DEVICE_MOTION_PREF_STRING,
                "seekbar_gyro_smoothing",
            )), advanced = listOf(
            "checkbox_gamepad_motion_other_pads",
        )),
        SettingsPage(GERANOS, R.string.title_checkbox_geranos, Symbols.DELOS_GERANOS, R.string.settings_page_geranos_help, listOf(
            SettingsPage.Group(null,
                "checkbox_geranos",
                "checkbox_geranos_only_without_controller",
                "list_geranos_layout",
                "list_geranos_pins",
                "list_geranos_main",
                "list_geranos_camera",
                "seekbar_geranos_sensitivity",
                "checkbox_geranos_invert",
                "seekbar_geranos_scale",
                "seekbar_geranos_opacity",
                "checkbox_geranos_toggle",
                "checkbox_geranos_haptics",
                "checkbox_geranos_rumble",
            )), advanced = listOf(
            "seekbar_geranos_dead_zone",
            // Rumble feel and the device's strength of the Rumble page once more (GeranosPrefs.PLACES)
            "geranos_rumble_feel",
            "geranos_vibrate_strength",
        )),
        SettingsPage(MOUSE, R.string.settings_page_mouse, Symbols.MOUSE, R.string.settings_page_mouse_help, listOf(
            SettingsPage.Group(R.string.settings_section_touchscreen,
                "mouse_mode_list",
                "seekbar_touchpad_sensitivity_opacity",
                "checkbox_enable_touch_sensitivity",
                "seekbar_touch_sensitivity_opacity_x",
                "checkbox_multi_touch_gestures",
            ),
            SettingsPage.Group(R.string.settings_page_mouse,
                "checkbox_absolute_mouse_mode",
                "seekbar_trackpad_sensitivity_x",
            ),
            SettingsPage.Group(R.string.title_checkbox_mouse_emulation,
                "checkbox_mouse_emulation",
                "analog_scrolling",
                "checkbox_gamepad_touchpad_as_mouse",
            )), advanced = listOf(
            "checkbox_enable_global_touch_sensitivity",
            "checkbox_enable_touch_sensitivity_rotation_auto",
            "checkbox_mouse_local_cursor",
            "checkbox_mouse_nav_buttons",
            "checkbox_trackpad_swap_axis",
            "checkbox_trackpad_drag_drop_vibration",
            "seekbar_trackpad_drag_drop_threshold",
        )),
        SettingsPage(KEYBOARD, R.string.settings_page_keyboard, Symbols.KEYBOARD, R.string.settings_page_keyboard_help, listOf(
            SettingsPage.Group(R.string.settings_section_onscreen_keyboard,
                "checkbox_system_text_keyboard",
                "seekbar_keyboard_axi_opacity",
                "checkbox_vibrate_keyboard",
                "checkbox_enable_sticky_modifier_key_virtual_keyboard",
            ),
            SettingsPage.Group(R.string.settings_section_physical_keyboard,
                "checkbox_right_alt_as_meta",
            ),
            SettingsPage.Group(R.string.settings_section_send_keys,
                "import_special_button_file",
                "option_help_custom_keys",
            ),
            SettingsPage.Group(R.string.settings_section_clipboard,
                "checkbox_smart_clipboard_sync",
            )), advanced = listOf(
            "checkbox_enable_commit_text",
            "checkbox_force_qwerty",
            "checkbox_ignore_synth_events",
            "checkbox_enable_clear_default_special_button",
            "checkbox_smart_clipboard_sync_toast",
            "checkbox_hide_clipboard_content",
        )),
        SettingsPage(MENU, R.string.settings_native_section_stream_menu, Symbols.STREAM_MENU_BUTTONS, R.string.settings_page_menu_help, listOf(
            SettingsPage.Group(null,
                "ui_stream_menu_buttons",
                "ui_stream_menu_swipe",
            ))),
    )

    private val onSide: Map<PlatformSide, List<SettingsPage>> = PlatformSide.entries.associateWith { side ->
        ALL.mapNotNull { page -> page.on(side, if (page.id == KEYBOARD && side != PlatformSide.PC) R.string.settings_page_keyboard_console_help else page.help) }
    }

    /** The subpages with a row on [side], with its rows ([SettingScopes]). */
    fun on(side: PlatformSide): List<SettingsPage> = onSide.getValue(side)
}
