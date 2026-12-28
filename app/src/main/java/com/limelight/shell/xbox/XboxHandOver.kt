package com.limelight.shell.xbox

import com.limelight.R
import com.limelight.shell.StreamResult
import com.limelight.shell.platform.Context
import com.limelight.shell.ui.Feedback
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.ui.Symbols
import com.limelight.xbox.CloudGame
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxEntry
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxStatus

/**
 * Where the XBOX side hands over to what is built after it. Everything that starts a console goes through [play], everything that opens the
 * cloud's library through [openLibrary].
 */
internal object XboxHandOver {
    /** Plays [console]: the stream activity starts here ([launchXboxStream]). What cannot start says why; the demo's invented consoles have no stream. */
    fun play(shell: ShellState, context: Context, feedback: Feedback?, console: XboxEntry, account: XboxAccountState) {
        val problem = problem(console.status, account)
        when {
            problem != null -> shell.navigate(Screen.Xbox(XboxStep.Problem(problem, console.name), back = Screen.Start))
            XboxWorld.preview != null -> shell.showToast("The demo has no consoles to play from: turn it off in Settings, About", Symbols.INFO) // l10n-ignore
            launchXboxStream(context, console.id, console.name, feedback) -> Unit
            else -> shell.showToast("This app does not play from an XBOX yet", Symbols.INFO) // l10n-ignore
        }
    }

    /** Shows [result] on the XBOX side's own page when it has one; false: the result overlay shows it. */
    fun showProblem(shell: ShellState, result: StreamResult): Boolean {
        val problem = XboxProblem.entries.firstOrNull { it.name == result.problem } ?: return false
        shell.navigate(Screen.Xbox(XboxStep.Problem(problem, result.pcName, result.details), back = Screen.Start))
        return true
    }

    /** Opens the Game Pass library. Pressing the account does nothing where there is none (owner, 2026-12-28): no message, no loader. */
    fun openLibrary(shell: ShellState, context: Context) {
        if (XboxWorld.library(context) != null) shell.navigate(Screen.XboxCloud)
    }

    /** Starts [game] from the cloud. */
    fun start(shell: ShellState, context: Context, feedback: Feedback?, game: CloudGame) {
        if (XboxWorld.preview != null) shell.showToast("The demo has no games to play: turn it off in Settings, About", Symbols.INFO) // l10n-ignore
        else launchXboxStream(context, game.target.text, game.name, feedback, product = game.id)
    }

    /** Why a console with this [status] cannot be started at all; null: it can be tried. */
    fun problem(status: XboxStatus, account: XboxAccountState): XboxProblem? = when {
        account.failure == XboxFailure.SIGNED_OUT -> XboxProblem.SIGN_IN
        status == XboxStatus.OFF -> XboxProblem.OFF
        status == XboxStatus.UNREACHABLE -> XboxProblem.UNREACHABLE
        status == XboxStatus.UNKNOWN && account.failure != null -> XboxProblem.SERVICE
        else -> null
    }
}

/** What a failed start or an ended stream says ([XboxStep.Problem]); [cloud]: it can only happen to a game from the cloud. */
enum class XboxProblem(
    val title: Int, val text: Int, val action: Int = R.string.stream_result_try_again, val actionIcon: String = Symbols.REFRESH,
    val face: String = Symbols.SENTIMENT_DISSATISFIED, val cloud: Boolean = false,
) {
    OFF(R.string.xbox_problem_off_title, R.string.xbox_problem_off),
    UNREACHABLE(R.string.xbox_problem_unreachable_title, R.string.xbox_problem_unreachable),
    SERVICE(R.string.xbox_problem_service_title, R.string.xbox_problem_service),
    SIGN_IN(R.string.xbox_problem_sign_in_title, R.string.xbox_problem_sign_in, R.string.xbox_problem_sign_in_action, Symbols.ACCOUNT_CIRCLE),
    OTHER_DEVICE(R.string.xbox_problem_other_title, R.string.xbox_problem_other, R.string.xbox_problem_other_action, Symbols.PLAY_ARROW, Symbols.DESKTOP_WINDOWS),
    CLOUD(R.string.xbox_problem_cloud_title, R.string.xbox_problem_cloud, cloud = true),
    IDLE(R.string.xbox_problem_idle_title, R.string.xbox_problem_idle, R.string.xbox_problem_idle_action, Symbols.PLAY_ARROW, Symbols.DARK_MODE, cloud = true),
    PLAYTIME(R.string.xbox_problem_playtime_title, R.string.xbox_problem_playtime, R.string.xbox_problem_playtime_action, Symbols.CONSOLE_XBOX, Symbols.TIMER, cloud = true),
}
