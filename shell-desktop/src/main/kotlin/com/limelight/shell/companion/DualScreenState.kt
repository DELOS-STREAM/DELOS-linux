package com.limelight.shell.companion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.limelight.display.PanelPair

/** Desktop windows do not have a dedicated built-in companion display. */
@Composable
fun rememberDualScreenPlan(): State<PanelPair?> = remember { mutableStateOf(null) }

internal object CompanionSession {
    const val showsHelp = false
}
