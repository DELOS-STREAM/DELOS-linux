package com.limelight.shell.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The on-screen controls: nothing on DELOS for Linux, which has no on-screen controls (Android's are views of the stream's touch layer). */
@Composable
internal fun OscPreviewControls(@Suppress("UNUSED_PARAMETER") modifier: Modifier) = Unit
