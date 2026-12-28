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

/** Starts the stream of the XBOX console, or the cloud's game, [consoleId], shown as [name] ([product]: the game's product, for its time played); false where this app has no XBOX stream. */
internal fun launchXboxStream(context: Context, consoleId: String, name: String, feedback: Feedback?, product: String? = null): Boolean {
    feedback?.play(Cue.STREAM_START)
    com.limelight.shell.ui.LaunchHandoff.startAlone(context)
    val intent = Intent(context, DelosStreamActivity::class.java)
        .putExtra(XBOX_CONSOLE_EXTRA, consoleId)
        .putExtra(XBOX_PRODUCT_EXTRA, product)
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
