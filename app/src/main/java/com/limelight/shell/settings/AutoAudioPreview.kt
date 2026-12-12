package com.limelight.shell.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.limelight.binding.audio.AudioReading
import com.limelight.binding.audio.AutoAudioWatch
import com.limelight.binding.audio.SurroundAuto

/**
 * What Auto gives on the current output, kept current while the settings are open: a device plugged in or out and spatial audio
 * switched on or off recompute it with the same rule the stream start uses ([SurroundAuto.current]).
 */
@Composable
fun rememberAutoAudio(): AudioReading? {
    val context = LocalContext.current.applicationContext
    var reading by remember { mutableStateOf<AudioReading?>(null) }
    DisposableEffect(context) {
        val watch = AutoAudioWatch(context) { reading = it }
        onDispose { watch.close() }
    }
    return reading
}
