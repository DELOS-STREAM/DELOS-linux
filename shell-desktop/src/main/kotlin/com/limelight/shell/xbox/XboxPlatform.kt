package com.limelight.shell.xbox

import com.limelight.shell.platform.Context
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LaunchHandoff

/** The desktop stream host's part: a build with the XBOX transport installs [launch] (the console's id on the account or the cloud's game, its name, the
 * game's product). */
object XboxDesktopStreams {
    @Volatile var launch: ((String, String, String?) -> Unit)? = null
}

/** Starts the stream of the XBOX console, or the cloud's game, [consoleId], shown as [name] ([product]: the game's product, for its time played); false where this app has no XBOX stream. */
internal fun launchXboxStream(context: Context, consoleId: String, name: String, feedback: Feedback?, product: String? = null): Boolean {
    val launch = XboxDesktopStreams.launch ?: return false
    feedback?.play(Cue.STREAM_START)
    LaunchHandoff.startAlone(context)
    launch(consoleId, name, product)
    return true
}
