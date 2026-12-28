package com.limelight.shell.xbox

import android.app.ActivityOptions
import android.content.ContextWrapper
import com.limelight.DelosStreamActivity
import com.limelight.display.DualScreen
import com.limelight.shell.companion.FlowLoader
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback

/** Starts the stream of the XBOX console [consoleId], shown as [name]; false where this app has no XBOX stream. */
internal fun launchXboxStream(context: Context, consoleId: String, name: String, feedback: Feedback?): Boolean {
    feedback?.play(Cue.STREAM_START)
    com.limelight.shell.ui.LaunchHandoff.drawTunnel(context)
    val intent = Intent(context, DelosStreamActivity::class.java)
        .putExtra(XBOX_CONSOLE_EXTRA, consoleId)
        .putExtra(DelosStreamActivity.EXTRA_PC_NAME, name)
        .putExtra(DelosStreamActivity.EXTRA_APP_NAME, FlowLoader.XBOX_APP)
    var base: Context? = context
    while (base is ContextWrapper && base !is Activity) base = base.baseContext
    val options = (base as? Activity)?.window?.decorView?.let {
        DualScreen.placeOnMain(it.context, ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height)).toBundle()
    }
    context.startActivity(intent, options)
    return true
}
