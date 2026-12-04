package com.limelight.shell.platform

import androidx.compose.runtime.Composable

/** Back (the system back gesture, B, Escape) while [enabled]; the innermost handler wins. */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)
