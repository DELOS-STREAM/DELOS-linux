package com.limelight.shell

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent

/** DELOS for Linux has no art:// links or PC shortcuts yet: no intent asks for a [ShellLink]. */
@Suppress("UNUSED_PARAMETER")
internal fun parseShellLink(context: Context, intent: Intent?): ShellLink? = null
