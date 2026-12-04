package com.limelight.shell.screens

import com.limelight.shell.platform.Context
import java.awt.Desktop
import java.net.URI

/**
 * Opens [url] in the desktop's browser: through java.awt.Desktop where it can browse, else with `xdg-open` (the Linux default).
 * Throws when neither can; callers catch that. [newTask] means nothing on the desktop.
 */
internal fun openUrl(@Suppress("UNUSED_PARAMETER") context: Context, url: String, @Suppress("UNUSED_PARAMETER") newTask: Boolean = false) {
    val uri = URI(url)
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) Desktop.getDesktop().browse(uri)
    else ProcessBuilder("xdg-open", uri.toString()).start()
}
