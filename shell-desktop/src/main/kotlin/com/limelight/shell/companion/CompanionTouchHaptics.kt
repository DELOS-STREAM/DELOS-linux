package com.limelight.shell.companion

import androidx.compose.runtime.Composable

/** A desktop has no motor to feel the touchpad with. */
@Composable
internal fun rememberTouchHaptics(): TouchHaptics = NoTouchHaptics

/** The desktop hands over every place of the pointer as it comes. */
@Composable
internal fun DirectTouch() = Unit
