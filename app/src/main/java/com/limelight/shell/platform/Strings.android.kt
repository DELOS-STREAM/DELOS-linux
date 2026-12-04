package com.limelight.shell.platform

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

/*
 * The shell's text lookups in composition. On Android they are Compose's own (androidx.compose.ui.res); DELOS for
 * Linux has functions with the same names and parameters that read ShellText (shell-desktop/, DELOS-linux#3).
 */

@Composable
@ReadOnlyComposable
fun stringResource(@StringRes id: Int): String = androidx.compose.ui.res.stringResource(id)

@Composable
@ReadOnlyComposable
fun stringResource(@StringRes id: Int, vararg formatArgs: Any): String = androidx.compose.ui.res.stringResource(id, *formatArgs)

@Composable
@ReadOnlyComposable
fun pluralStringResource(@PluralsRes id: Int, count: Int): String = androidx.compose.ui.res.pluralStringResource(id, count)

@Composable
@ReadOnlyComposable
fun pluralStringResource(@PluralsRes id: Int, count: Int, vararg formatArgs: Any): String =
    androidx.compose.ui.res.pluralStringResource(id, count, *formatArgs)
