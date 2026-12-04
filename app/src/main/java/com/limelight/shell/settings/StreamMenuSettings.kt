package com.limelight.shell.settings

import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.KeyEvent
import com.limelight.R
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.ui.isTvDevice

/**
 * How the Delos stream menu opens besides a tap of Guide/Home or Back (issue #102): the buttons pressed together
 * (Select + Start by default on TV, where Guide/Home belongs to Android; none elsewhere). Until 1.1.0 the default was
 * L3 + R3; recorded combinations are kept. The shortcut and bottom-edge touchscreen swipe are kept with the profile.
 */
object StreamMenuSettings {
    const val KEY_BUTTONS = "ui_stream_menu_buttons"
    const val KEY_SWIPE = "ui_stream_menu_swipe"

    private val TV_BUTTONS = setOf(ShellKeys.KEYCODE_BUTTON_SELECT, ShellKeys.KEYCODE_BUTTON_START)

    /** An absent choice uses the device default; an explicitly empty choice disables the shortcut. */
    fun buttons(prefs: SharedPreferences, tv: Boolean = false): Set<Int> {
        val saved = prefs.getString(KEY_BUTTONS, null) ?: return if (tv) TV_BUTTONS else emptySet()
        return saved.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    }

    fun swipe(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_SWIPE, true)

    fun setButtons(prefs: SharedPreferences, buttons: Set<Int>) {
        prefs.edit().putString(KEY_BUTTONS, buttons.sorted().joinToString(",")).apply()
    }

    /** No buttons open the stream menu any more. */
    fun clearButtons(prefs: SharedPreferences) {
        prefs.edit().putString(KEY_BUTTONS, "").apply()
    }

    /** For the stream window: the current profile's choice. */
    @JvmStatic fun buttons(context: Context): Set<Int> = buttons(ProfileStore.currentSettings(context), isTvDevice(context))

    @JvmStatic fun swipe(context: Context): Boolean = swipe(ProfileStore.currentSettings(context))

    /**
     * The sentence that names the platform's keyboard shortcut for the menu ([StreamMenuKeyboard]: Ctrl+Alt+Shift+M on a desktop), with
     * a space before it, for the end of the texts that say how the menu opens; empty where the platform has none (Android).
     */
    fun keyboardShortcutSentence(res: ShellText, label: String? = StreamMenuKeyboard.label): String =
        label?.let { " " + res.getString(R.string.stream_menu_keyboard_shortcut, it) }.orEmpty()

    /** "L3 + R3", "Start + Select", … (a pad's own legends: the letters, L1/R1/L3/R3 stay as printed, Start/Select/Home are words). */
    fun label(res: ShellText, buttons: Set<Int>): String = buttons.sorted().joinToString(" + ") { buttonName(res, it) }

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
