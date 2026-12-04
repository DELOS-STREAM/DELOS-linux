package com.limelight.shell

import com.limelight.shell.platform.Context
import com.limelight.shell.screens.DebugToolRow

/**
 * The screen shape simulator is a tool of Android debug builds (it redraws the app as another device's panel); DELOS for
 * Linux's window can be resized to any shape, so Debug info has no simulator rows, as in Android's release build.
 */
internal object ShapeSimulatorMenu {
    const val SECTION_TITLE = ""

    @Suppress("UNUSED_PARAMETER")
    fun rows(shell: ShellState, tracker: FocusTracker, context: Context): List<DebugToolRow> = emptyList()
}
