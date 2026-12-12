package com.limelight.shell.settings

import androidx.compose.runtime.Composable
import com.limelight.binding.audio.AudioReading

/** DELOS for Linux plays the stream through its own audio stack, which has no Android output route to preview: Auto shows no bracket. */
@Composable
fun rememberAutoAudio(): AudioReading? = null
