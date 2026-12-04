package com.limelight.shell.settings

import com.limelight.shell.platform.ShellKeys

/**
 * The keyboard shortcut that opens the stream menu on a desktop, where no system Back key does (Android's twin has none): Ctrl+Alt+Shift+M,
 * next to StreamKeyHandler's Ctrl+Alt+Shift Z, Q and C (DELOS for Linux's StreamKeyCombos; DELOS-STREAM/DELOS-linux#8).
 */
object StreamMenuKeyboard {
    /** The combination's key (Android's key code), pressed while Ctrl, Alt and Shift are held. */
    const val KEY = ShellKeys.KEYCODE_M

    /** How settings and the tutorial name the shortcut. */
    val label: String? = "Ctrl+Alt+Shift+M" // l10n-ignore: key names
}
