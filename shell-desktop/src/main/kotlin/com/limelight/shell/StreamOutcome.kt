package com.limelight.shell

import com.limelight.DelosStreamActivity
import com.limelight.diag.DiagLog
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Intent
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.streamConsole
import com.limelight.shell.side.streamSide

/**
 * Where a stream that ended on its own goes: the shell (Home of the PC) with the [StreamResult], where a failure shows the result
 * overlay and a closed stream a toast. DELOS for Linux's counterpart of Android's StreamOutcome.android.kt: the same results and
 * extras, handed to the host through [Activity.startActivity] (it shows the shell, which takes the result from the intent), and the
 * stream's session ends. The desktop has one window on one display, so there are no launch options to choose.
 */
object StreamOutcome {
    /** The stream (or the shortcut that wanted to start one) failed: Delos shows [kind] with [text]. */
    @JvmStatic
    @JvmOverloads
    fun failed(activity: Activity, kind: StreamResultKind, text: ResultText, pcUuid: String?, pcName: String?, appId: Int, appName: String?, consoleId: String? = null,
               side: PlatformSide = if (consoleId.isNullOrEmpty()) PlatformSide.PC else PlatformSide.PLAYSTATION, problem: String? = null, product: String? = null) {
        show(activity, StreamResult(kind, text.title, text.sentence, text.details, pcUuid ?: "", pcName ?: activity.getString(defaultHostName(side)), appId, appName ?: "", consoleId ?: "", side, problem, product))
    }

    /** The PC or console ended the session normally. */
    @JvmStatic
    fun hostClosed(game: StreamSession) {
        val intent = game.intent
        val hostName = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME) ?: game.getString(defaultHostName(intent.streamSide()))
        show(
            game,
            StreamResult(
                StreamResultKind.HOST_CLOSED, hostClosedToast(game.resources, hostName), "", null,
                intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID) ?: "", hostName,
                intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, -1), intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME) ?: "",
                intent.streamConsole() ?: "", intent.streamSide(),
            ),
        )
    }

    /** The stream failed or was terminated; its own intent says which game on which PC, or which console. */
    @JvmStatic
    fun failed(game: StreamSession, kind: StreamResultKind, text: ResultText) {
        val intent = game.intent
        failed(
            game, kind, text, intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID), intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME),
            intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, -1), intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME),
            game.console?.again ?: intent.streamConsole(), intent.streamSide(), game.console?.problem,
            intent.getStringExtra(com.limelight.shell.xbox.XBOX_PRODUCT_EXTRA),
        )
    }

    /** The player cancelled the loader: back to the shell (the library) without a result; the stream's session ends. */
    @JvmStatic
    fun cancelled(activity: StreamSession) {
        DiagLog.i("Stream", "Stream start cancelled by the player") // l10n-ignore
        activity.startActivity(homeIntent(activity))
        activity.finish()
    }

    /** The shell, brought to the front (Android's flags, so the host reads the request the same way). */
    internal fun homeIntent(activity: Activity): Intent = Intent().setClassName(activity, "com.limelight.shell.ShellActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** For the diagnostic log. The title of an XBOX stream's end may name the console or the game, which the scrubber of the log does not know. */
    internal fun endedLine(result: StreamResult): String =
        "Stream ended: ${result.kind}${if (result.side == PlatformSide.XBOX) "" else " \"${result.title}\""}${result.details?.let { " ($it)" }.orEmpty()}" // l10n-ignore

    /** Brings the shell to the front with [result] and ends the stream's session when [activity] is one. */
    private fun show(activity: Activity, result: StreamResult) {
        val summary = endedLine(result)
        if (result.kind == StreamResultKind.HOST_CLOSED) DiagLog.i("Stream", summary) else DiagLog.e("Stream", summary)
        val home = homeIntent(activity)
        result.putInto(home)
        activity.startActivity(home)
        (activity as? StreamSession)?.finish()
    }
}
