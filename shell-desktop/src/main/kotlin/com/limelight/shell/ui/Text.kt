package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import com.limelight.shell.platform.LocalShellText
import com.limelight.shell.platform.ShellText

/** Desktop twin of Android's ui/Text.kt: the text of the current app language for code outside composition. */
@Composable
@ReadOnlyComposable
fun textResources(): ShellText = LocalShellText.current
