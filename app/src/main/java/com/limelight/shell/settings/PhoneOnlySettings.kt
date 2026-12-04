package com.limelight.shell.settings

/**
 * Settings hidden from the settings list and search: those that exist only for the key-layout overlay
 * (`KeyBoardController`, the custom special-key layout that the stream menu no longer offers), and the catalog's
 * on-screen controls opacity, which Controls shows as its own native row (`OscOpacity`). The touch-mouse and
 * on-screen gamepad settings that issue #65 hid are visible again: handhelds have touchscreens. Only the UI hides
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
        // Shown by the native Controls row (OscOpacity) instead
        "seekbar_osc_opacity",
        // Key-layout overlay (KeyBoardController) only. option_reset_osc resets that layout, not the
        // gamepad. Kept visible because other code reads them: checkbox_vibrate_keyboard (full keyboard),
        // seekbar_keyboard_axi_opacity (full keyboard), sticky modifiers, and import_special_button_file /
        // checkbox_enable_clear_default_special_button / option_help_custom_keys (stream menu Send keys).
        "checkbox_enable_keyboard",
        "keyboard_axi_list",
        "checkbox_enable_keyboard_square",
        "option_reset_osc",
        "import_keyboard_file",
        "export_keyboard_file",
    )

    fun isHidden(key: String): Boolean = HIDDEN && key in KEYS
}
