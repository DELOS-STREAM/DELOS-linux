package com.limelight.shell.settings

/**
 * Rows that act only through the device's own touchscreen: the touchscreen mode, trackpad and touch sensitivity, drag and
 * drop, touch gestures, zoom memory, the touch controls, and the vibration and default combinations of the on-screen keys. A device
 * without a touchscreen (Android TV) does not list them in Settings, its search or App settings; their stored values and
 * readers stay. Absolute mouse mode also steers a physical mouse, so it stays.
 */
object TouchOnlySettings {
    val KEYS: Set<String> = setOf(
        "mouse_mode_list",
        "seekbar_trackpad_sensitivity_x",
        "checkbox_trackpad_swap_axis",
        "checkbox_trackpad_drag_drop_vibration",
        "seekbar_trackpad_drag_drop_threshold",
        "checkbox_enable_touch_sensitivity",
        "checkbox_enable_global_touch_sensitivity",
        "checkbox_enable_touch_sensitivity_rotation_auto",
        "seekbar_touch_sensitivity_opacity_x",
        "seekbar_touchpad_sensitivity_opacity",
        "checkbox_remember_zoom_pan",
        "checkbox_multi_touch_gestures",
        "checkbox_vibrate_keyboard",
        "checkbox_enable_clear_default_special_button",
    )

    /** Catalog categories whose every row is touch-only: the touch controls. */
    val CATEGORIES: Set<String> = setOf("category_onscreen_controls")

    /** Whether [spec] is listed on a device with ([touchscreen]) or without a touchscreen. */
    fun shown(spec: SettingSpec, touchscreen: Boolean): Boolean =
        touchscreen || (spec.key !in KEYS && spec.category !in CATEGORIES)
}
