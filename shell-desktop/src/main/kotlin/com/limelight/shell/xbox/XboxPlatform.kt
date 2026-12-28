package com.limelight.shell.xbox

import com.limelight.shell.platform.Context
import com.limelight.shell.ui.Feedback

/** The desktop app has no XBOX stream: its transport is built for Android alone. */
@Suppress("UNUSED_PARAMETER")
internal fun launchXboxStream(context: Context, consoleId: String, name: String, feedback: Feedback?): Boolean = false
