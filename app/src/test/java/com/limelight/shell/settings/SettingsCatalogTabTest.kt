package com.limelight.shell.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A preference that the settings layout does not place yet (a new upstream key) still lands on the tab its XML category belongs to,
 * never lost on About by accident.
 */
class SettingsCatalogTabTest {
    private fun tab(category: String, key: String = "x_unplaced_key") = SettingsCatalog.tabFor(category, key)

    @Test fun `an unplaced key follows its category`() {
        assertEquals(SettingsTab.AUDIO, tab("category_audio_settings"))
        assertEquals(SettingsTab.STREAM, tab("category_video_settings"))
        assertEquals(SettingsTab.STREAM, tab("category_advanced_settings"))
        assertEquals(SettingsTab.DISPLAY, tab("category_perf_monitor_settings"))
        for (category in listOf("category_gamepad_settings", "category_input_settings", "category_general_settings",
            "category_onscreen_controls", "category_special_key_layout", "category_virtual_trackpad_settings")) {
            assertEquals(category, SettingsTab.CONTROLS, tab(category))
        }
        assertEquals(SettingsTab.APPEARANCE, tab("category_ui_settings"))
        assertEquals(SettingsTab.ABOUT, tab("category_something_new"))
    }

    @Test fun `keys that belong elsewhere than their category`() {
        assertEquals(SettingsTab.AUDIO, tab("category_x", "checkbox_host_audio"))
        assertEquals(SettingsTab.DISPLAY, tab("category_x", "checkbox_use_virtual_display"))
        // Keyboard keys are controls wherever their category is
        assertEquals(SettingsTab.CONTROLS, tab("category_x", "x_keyboard_thing"))
        assertEquals(SettingsTab.CONTROLS, tab("category_x", "list_onscreen_keyboard_align_mode"))
        assertEquals(SettingsTab.CONTROLS, tab("category_x", "import_special_button_file"))
        assertEquals(SettingsTab.CONTROLS, tab("category_x", "option_help_custom_keys"))
    }
}
