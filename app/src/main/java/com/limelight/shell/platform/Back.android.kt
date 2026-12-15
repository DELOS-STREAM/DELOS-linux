package com.limelight.shell.platform

import androidx.compose.runtime.Composable

/** Back (the system back gesture, B, Escape) while [enabled]; the innermost handler wins. */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)

/** Whether the player has a system Back to press outside the app's own keys: a phone's gesture, a handheld's or a remote's Back key. */
const val SYSTEM_BACK = true
