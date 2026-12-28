package com.limelight.shell.xbox

import com.limelight.shell.platform.Context
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LaunchHandoff

/** The desktop stream host's part: a build with the XBOX transport installs [launch] (the console's id on the account, its name). */
object XboxDesktopStreams {
    @Volatile var launch: ((String, String) -> Unit)? = null
}

/** Starts the stream of the XBOX console [consoleId], shown as [name]; false where this app has no XBOX stream. */
internal fun launchXboxStream(context: Context, consoleId: String, name: String, feedback: Feedback?): Boolean {
    val launch = XboxDesktopStreams.launch ?: return false
    feedback?.play(Cue.STREAM_START)
    LaunchHandoff.drawTunnel(context)
    launch(consoleId, name)
    return true
}
