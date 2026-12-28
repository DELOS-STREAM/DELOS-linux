package com.limelight.shell.settings

import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.KeyEvent
import com.limelight.R
import com.limelight.shell.data.ProfileStore

/**
 * How a controller opens the DELOS stream menu: Select + Start pressed together, always, on every stream and every controller (owner,
 * 2026-12-28), and beside it a button or a combination of the player's own ([additionalButtons]; none until one is recorded). Back is the
 * stream's own button then (checkbox_back_game_bar, ConsoleConnection), Guide/Home always is (DELOS-android#320). The player's own buttons
 * and the bottom-edge touchscreen swipe are kept with the profile.
 */
object StreamMenuSettings {
    const val KEY_BUTTONS = "ui_stream_menu_buttons"
    const val KEY_SWIPE = "ui_stream_menu_swipe"

    /** What opens the menu for every player. */
    val DEFAULT_BUTTONS = setOf(ShellKeys.KEYCODE_BUTTON_SELECT, ShellKeys.KEYCODE_BUTTON_START)

    /** The player's own buttons beside [DEFAULT_BUTTONS]: none when nothing was recorded, when they were cleared, or when they are the same. */
    fun additionalButtons(prefs: SharedPreferences): Set<Int> =
        prefs.getString(KEY_BUTTONS, null).orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.toSet().takeIf { it != DEFAULT_BUTTONS }.orEmpty()

    fun swipe(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_SWIPE, true)

    fun setButtons(prefs: SharedPreferences, buttons: Set<Int>) {
        prefs.edit().putString(KEY_BUTTONS, buttons.sorted().joinToString(",")).apply()
    }

    /** No buttons of the player's own any more. */
    fun clearButtons(prefs: SharedPreferences) {
        prefs.edit().putString(KEY_BUTTONS, "").apply()
    }

    /** For the stream window: the current profile's choice. */
    @JvmStatic fun additionalButtons(context: Context): Set<Int> = additionalButtons(ProfileStore.currentSettings(context))

    @JvmStatic fun swipe(context: Context): Boolean = swipe(ProfileStore.currentSettings(context))

    /**
     * The sentence that names the keyboard shortcut for the menu ([StreamMenuKeyboard]: Ctrl+Shift+M, in the platform's key names), with
     * a space before it, for the end of the texts that say how the menu opens.
     */
    fun keyboardShortcutSentence(res: ShellText, label: String = StreamMenuKeyboard.label()): String =
        " " + res.getString(R.string.stream_menu_keyboard_shortcut, label)

    /** "L3 + R3", "Select + Start", … (a pad's own legends: the letters, L1/R1/L3/R3 stay as printed, Start/Select/Home are words). */
    fun label(res: ShellText, buttons: Set<Int>): String =
        // By key code, but Select before Start, as every text names them
        buttons.sortedBy { if (it == ShellKeys.KEYCODE_BUTTON_SELECT) 2 * ShellKeys.KEYCODE_BUTTON_START - 1 else 2 * it }.joinToString(" + ") { buttonName(res, it) }

    fun buttonName(res: ShellText, code: Int): String = when (code) {
        ShellKeys.KEYCODE_BUTTON_THUMBL -> "L3"
        ShellKeys.KEYCODE_BUTTON_THUMBR -> "R3"
        ShellKeys.KEYCODE_BUTTON_L1 -> "L1"
        ShellKeys.KEYCODE_BUTTON_R1 -> "R1"
        ShellKeys.KEYCODE_BUTTON_L2 -> "L2"
        ShellKeys.KEYCODE_BUTTON_R2 -> "R2"
        ShellKeys.KEYCODE_BUTTON_START -> res.getString(R.string.stream_menu_button_start)
        ShellKeys.KEYCODE_BUTTON_SELECT -> res.getString(R.string.stream_menu_button_select)
        ShellKeys.KEYCODE_BUTTON_MODE -> res.getString(R.string.stream_menu_button_home)
        ShellKeys.KEYCODE_BUTTON_A -> "A"
        ShellKeys.KEYCODE_BUTTON_B -> "B"
        ShellKeys.KEYCODE_BUTTON_X -> "X"
        ShellKeys.KEYCODE_BUTTON_Y -> "Y"
        // A button with no legend of its own: the platform's constant name (a technical readout)
        else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").removePrefix("BUTTON_").replace('_', ' ')
            .lowercase().replaceFirstChar { it.uppercase() }
    }

    /** Keys that can be part of the shortcut: anything but system keys and the D-pad. */
    fun usable(code: Int): Boolean = code !in setOf(
        ShellKeys.KEYCODE_VOLUME_UP, ShellKeys.KEYCODE_VOLUME_DOWN, ShellKeys.KEYCODE_VOLUME_MUTE, ShellKeys.KEYCODE_POWER,
        ShellKeys.KEYCODE_HOME, ShellKeys.KEYCODE_APP_SWITCH, ShellKeys.KEYCODE_BACK, ShellKeys.KEYCODE_UNKNOWN,
        ShellKeys.KEYCODE_DPAD_UP, ShellKeys.KEYCODE_DPAD_DOWN, ShellKeys.KEYCODE_DPAD_LEFT, ShellKeys.KEYCODE_DPAD_RIGHT, ShellKeys.KEYCODE_DPAD_CENTER,
    )
}
