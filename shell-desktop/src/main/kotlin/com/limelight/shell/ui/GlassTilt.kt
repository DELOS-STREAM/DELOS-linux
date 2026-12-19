package com.limelight.shell.ui

import androidx.compose.runtime.Composable

/** DELOS for Linux has no tilt sensor to follow: the glass light rests where it is ([GlassLight]), as on an iPad lying flat. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun rememberGlassLight(moves: Boolean): GlassLight = StaticGlassLight
