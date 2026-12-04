package com.limelight.shell

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent

/**
 * What a link, another app or a shortcut asks the Delos UI to do: art:// links (as the classic
 * AddComputerManually parsed them) and PC shortcuts (ShortcutTrampoline).
 */
sealed interface ShellLink {
    /** `art://host[:port]?pin=…&passphrase=…[&name=…]`: add the PC and pair it (with the one-time code, if given). */
    data class Pair(val address: String, val name: String?, val otp: Otp?) : ShellLink

    /**
     * `art://launch?host_uuid=…&app_id=…`, or a PC another app asks to open: start a game (or open the PC, which may
     * wake it) once the user agreed. [intent] is for ShortcutTrampoline and signed (LaunchAuth), so it starts without asking again.
     */
    data class Launch(val intent: Intent, val appName: String?, val hostName: String?) : ShellLink

    /** A PC shortcut Delos made itself: open that PC's games. */
    data class OpenPc(val uuid: String) : ShellLink

    companion object {
        /** The link an intent asks for, or null (parsing: ShellLinkIntent.android.kt on Android). */
        @JvmStatic
        fun from(context: Context, intent: Intent?): ShellLink? = parseShellLink(context, intent)
    }
}
