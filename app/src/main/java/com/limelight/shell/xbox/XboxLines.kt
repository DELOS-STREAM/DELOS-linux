package com.limelight.shell.xbox

import com.limelight.R
import com.limelight.shell.ui.Symbols
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxConsole
import com.limelight.xbox.XboxEntry
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxStatus
import com.limelight.xbox.XboxWarning

/** The line under a console: its [text] and glyph; [warns]: in the warning colour, [online]: with the green dot in place of a glyph. */
internal enum class XboxLine(val text: Int, val icon: String? = null, val warns: Boolean = false, val online: Boolean = false) {
    AWAY(R.string.xbox_warning_away, Symbols.HOME, warns = true),
    WIRELESS(R.string.xbox_warning_wifi, Symbols.WIFI, warns = true),
    ON(R.string.xbox_status_on, online = true),
    ASLEEP(R.string.xbox_status_asleep, Symbols.DARK_MODE),
    OFF(R.string.xbox_status_off, Symbols.POWER_SETTINGS_NEW),
    UNREACHABLE(R.string.xbox_status_unreachable, Symbols.WIFI_OFF),
    SIGNED_OUT(R.string.xbox_status_signed_out, Symbols.WARNING, warns = true),
    CHECKING(R.string.xbox_status_checking),
    UNKNOWN(R.string.xbox_status_unknown);

    companion object {
        /** What the service warns about first (it changes how a stream will be), else the console's state. */
        fun of(console: XboxEntry, account: XboxAccountState): XboxLine {
            val playable = console.status == XboxStatus.ON || console.status == XboxStatus.ASLEEP
            if (playable && XboxWarning.AWAY in console.warnings) return AWAY
            if (playable && XboxWarning.WIRELESS in console.warnings) return WIRELESS
            return when (console.status) {
                XboxStatus.ON -> ON
                XboxStatus.ASLEEP -> ASLEEP
                XboxStatus.OFF -> OFF
                XboxStatus.UNREACHABLE -> UNREACHABLE
                XboxStatus.UNKNOWN -> when {
                    account.failure == XboxFailure.SIGNED_OUT -> SIGNED_OUT
                    account.loading || account.failure == null -> CHECKING
                    else -> UNKNOWN
                }
            }
        }
    }
}

/** What the page with the account's consoles shows. */
internal sealed interface XboxListPage {
    data object Searching : XboxListPage
    data object None : XboxListPage
    class Consoles(val consoles: List<XboxConsole>) : XboxListPage
    class Failed(val problem: XboxProblem) : XboxListPage

    companion object {
        /** A list that is there stays while a new one is asked for; an empty one is only believed once the answer is in. */
        fun of(account: XboxAccountState): XboxListPage {
            val listed = account.listed
            return when {
                listed != null && listed.isNotEmpty() -> Consoles(listed)
                listed != null && !account.loading -> None
                account.failure != null -> Failed(if (account.failure == XboxFailure.SIGNED_OUT) XboxProblem.SIGN_IN else XboxProblem.SERVICE)
                else -> Searching
            }
        }
    }
}

/** What the account's settings and the side menu say of the [player]: only what the service gave and the app offers ([cloud]). */
internal class XboxAccountFacts(player: XboxPlayer?, cloud: Boolean) {
    /** Whether the row of the subscription says that there is none. */
    val withoutPlan: Boolean = cloud && player?.subscribed == false
    val plan: String? = player?.plan?.takeIf { cloud && !withoutPlan }
    val playtime: XboxPlaytime? = player?.playtime?.takeIf { cloud && !withoutPlan }
}

/** The sign-in code in two halves, as the player types it: without its dash, the first half longer when they differ. */
internal fun codeHalves(code: String): List<String> = code.filter(Char::isLetterOrDigit).run { if (isEmpty()) emptyList() else chunked((length + 1) / 2) }

/** The time a code is still good for: "14:05". */
internal fun codeTime(seconds: Int): String = "%d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)
