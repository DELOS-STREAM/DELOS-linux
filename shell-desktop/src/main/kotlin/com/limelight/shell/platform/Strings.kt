package com.limelight.shell.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

/** The text of the app language; DELOS for Linux provides it at the root and replaces it when the language changes. */
val LocalShellText = staticCompositionLocalOf { ShellText("en") }

@Composable
@ReadOnlyComposable
fun stringResource(id: Int): String = LocalShellText.current.getString(id)

@Composable
@ReadOnlyComposable
fun stringResource(id: Int, vararg formatArgs: Any): String = LocalShellText.current.getString(id, *formatArgs)

@Composable
@ReadOnlyComposable
fun pluralStringResource(id: Int, count: Int): String = LocalShellText.current.getQuantityString(id, count)

@Composable
@ReadOnlyComposable
fun pluralStringResource(id: Int, count: Int, vararg formatArgs: Any): String =
    LocalShellText.current.getQuantityString(id, count, *formatArgs)
