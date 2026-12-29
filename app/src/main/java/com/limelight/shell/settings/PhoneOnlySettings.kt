package com.limelight.shell.settings

import com.limelight.preferences.PreferenceConfiguration

/**
 * Settings hidden from the settings list and search: those that exist only for the key-layout overlay
 * (`KeyBoardController`, the custom special-key layout that the stream menu no longer offers). The touch-mouse
 * settings that issue #65 hid are visible again: handhelds have touchscreens. Only the UI hides
 * them: the XML entries, stored values, defaults and everything that reads them (`PreferenceConfiguration`,
 * `DelosStreamActivity`, profiles, the stream menu) are untouched. [SettingsCatalog.all] still lists every key;
 * [SettingsCatalog.visible] is what the settings screens show.
 *
 * To bring the items back, set [HIDDEN] to `false` (or delete single keys from [KEYS]). Section headings
 * are derived from the visible items, so a heading disappears when all of its items are hidden.
 */
object PhoneOnlySettings {
    const val HIDDEN = true

    val KEYS: Set<String> = setOf(
        // Key-layout overlay (KeyBoardController) only. Kept visible because other code reads them: checkbox_vibrate_keyboard (full keyboard),
        // seekbar_keyboard_axi_opacity (full keyboard), sticky modifiers, and import_special_button_file /
        // checkbox_enable_clear_default_special_button / option_help_custom_keys (stream menu Send keys).
        "checkbox_enable_keyboard",
        "keyboard_axi_list",
        "checkbox_enable_keyboard_square",
        PreferenceConfiguration.KEY_GRID_OPACITY,
        PreferenceConfiguration.KEY_GRID_FREE_STICK,
        "option_reset_osc",
        "import_keyboard_file",
        "export_keyboard_file",
    )

    fun isHidden(key: String): Boolean = HIDDEN && key in KEYS
}
