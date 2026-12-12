package com.limelight.shell.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.limelight.binding.audio.AudioReading
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What Auto gives on the desktop's output now, set by the platform that knows it (DELOS for Linux: the default sink's channels, with
 * the stream start's rule); null while no output is known, and Auto shows no bracket.
 */
object DesktopAutoAudio {
    val reading = MutableStateFlow<AudioReading?>(null)
}

/** What Auto gives on the current output, kept current while the settings are open (Android: AutoAudioWatch). */
@Composable
fun rememberAutoAudio(): AudioReading? {
    val reading by DesktopAutoAudio.reading.collectAsState()
    return reading
}
