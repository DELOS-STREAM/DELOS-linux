package com.limelight.shell.screens

import android.net.Uri
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent

/**
 * Opens [url] in the app that views it (the browser): an ACTION_VIEW intent, in a new task when [newTask]. Throws when nothing can
 * open it; callers catch that.
 */
internal fun openUrl(context: Context, url: String, newTask: Boolean = false) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    if (newTask) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}
