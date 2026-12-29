package com.limelight.shell

import android.app.ActivityOptions
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Intent
import android.os.Build
import com.limelight.DelosStreamActivity
import com.limelight.diag.DiagLog
import com.limelight.display.DualScreen
import com.limelight.console.ConsoleConnection
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.streamConsole
import com.limelight.shell.side.streamSide

/**
 * Where a stream that ended on its own goes: the shell (Home of the PC) with the [StreamResult], where a
 * failure shows the result overlay and a closed stream a toast.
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
    fun hostClosed(game: DelosStreamActivity) {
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
    fun failed(game: DelosStreamActivity, kind: StreamResultKind, text: ResultText) {
        val intent = game.intent
        failed(
            game, kind, text, intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID), intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME),
            intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, -1), intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME),
            (game.conn as? ConsoleConnection)?.again ?: intent.streamConsole(), intent.streamSide(), (game.conn as? ConsoleConnection)?.problem,
            intent.getStringExtra(com.limelight.shell.xbox.XBOX_PRODUCT_EXTRA),
        )
    }

    /** The player cancelled the loader: back to the shell (the library) without a result; the stream activity ends. */
    @JvmStatic
    fun cancelled(activity: DelosStreamActivity) {
        DiagLog.i("Stream", "Stream start cancelled by the player") // l10n-ignore
        activity.startActivity(homeIntent(activity), homeOptions(activity).toBundle())
        activity.finish()
    }

    /**
     * The shell, brought to the front. After a stream on an external display it starts in another task on another display,
     * where Android ignores custom animations and side-slides it in; the shell's own arrival scene is the transition instead
     * (as for the nested stream task, see ExternalDisplayControlActivity).
     */
    internal fun homeIntent(activity: Activity): Intent = Intent().setClassName(activity, "com.limelight.shell.ShellActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .apply { if (activity is DelosStreamActivity && activity.isOnExternalDisplay) addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION) }

    /**
     * From the whole screen a scale-up only fades the shell in over the stream (like the portal exit); after a stream on
     * an external display the shell opens on the main display, where it was. In the Odin's TV mode that display is the one the
     * TV shows at 1920 × 1080; the stream's own display is the TV's native 4K output (owner, 2026-11-27: the shell opened
     * there came back at 4K, slow, laid out differently and too contrasty after an HDR stream).
     */
    internal fun homeOptions(activity: Activity): ActivityOptions =
        if (activity is DelosStreamActivity && activity.isOnExternalDisplay && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ActivityOptions.makeBasic().setLaunchDisplayId(DualScreen.mainDisplayId(activity))
        } else {
            val root = activity.window.decorView
            DualScreen.placeOnMain(activity, ActivityOptions.makeScaleUpAnimation(root, 0, 0, root.width, root.height))
        }

    /** For the diagnostic log. The title of an XBOX stream's end may name the console or the game, which the scrubber of the log does not know. */
    internal fun endedLine(result: StreamResult): String =
        "Stream ended: ${result.kind}${if (result.side == PlatformSide.XBOX) "" else " \"${result.title}\""}${result.details?.let { " ($it)" }.orEmpty()}" // l10n-ignore

    /** Brings the shell to the front with [result] and ends [activity]. */
    private fun show(activity: Activity, result: StreamResult) {
        val summary = endedLine(result)
        if (result.kind == StreamResultKind.HOST_CLOSED) DiagLog.i("Stream", summary) else DiagLog.e("Stream", summary)
        val home = homeIntent(activity)
        result.putInto(home)
        val options = homeOptions(activity)
        activity.startActivity(home, options.toBundle())
        activity.finish()
    }
}
