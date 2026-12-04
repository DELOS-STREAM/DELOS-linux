package com.limelight.shell.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchOnlySettingsTest {
    private fun spec(key: String, category: String = "category_input_settings") =
        SettingSpec(key, key, "", category, "", SettingsTab.CONTROLS, SettingKind.TOGGLE, false)

    @Test fun touchRowsAreHiddenOnlyWithoutATouchscreen() {
        for (key in listOf("mouse_mode_list", "seekbar_trackpad_sensitivity_x", "checkbox_trackpad_drag_drop_vibration",
            "checkbox_enable_touch_sensitivity", "checkbox_remember_zoom_pan")) {
            assertFalse(key, TouchOnlySettings.shown(spec(key), touchscreen = false))
            assertTrue(key, TouchOnlySettings.shown(spec(key), touchscreen = true))
        }
        // Every row of the on-screen controls goes by its category
        assertFalse(TouchOnlySettings.shown(spec("checkbox_show_onscreen_controls", "category_onscreen_controls"), touchscreen = false))
    }

    @Test fun rowsThatAlsoServeAMouseOrAControllerStay() {
        for (key in listOf("checkbox_absolute_mouse_mode", "checkbox_mouse_local_cursor", "checkbox_mouse_nav_buttons",
            "checkbox_gamepad_touchpad_as_mouse", "checkbox_mouse_emulation")) assertTrue(key, TouchOnlySettings.shown(spec(key), touchscreen = false))
    }

    @Test fun everyTouchOnlyKeyIsARowOfControls() {
        val controls = SettingsLayout.sections.filter { it.tab == SettingsTab.CONTROLS }.flatMap { it.keys }
        TouchOnlySettings.KEYS.forEach { assertTrue(it, it in controls) }
    }
}
