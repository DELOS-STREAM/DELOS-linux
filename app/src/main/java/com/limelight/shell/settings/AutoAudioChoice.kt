package com.limelight.shell.settings

import com.limelight.R
import com.limelight.binding.audio.AudioReading
import com.limelight.shell.platform.ShellText

/** The surround setting whose Auto choice shows what it gives now. */
const val AUDIO_CONFIG_KEY = "list_audio_config"

/** The surround choices with Auto's label followed by what it gives now ("Auto (7.1 · spatial audio)"); others unchanged. */
fun List<SettingChoice>.withAutoAudio(res: ShellText, key: String, reading: AudioReading?): List<SettingChoice> {
    if (key != AUDIO_CONFIG_KEY || reading == null) return this
    val now = reading.preview(res.getString(R.string.audioconf_spatial_audio), res.getString(R.string.audioconf_auto_stereo))
    return map { if (it.value == "auto") it.copy(label = res.getString(R.string.audioconf_auto_preview, it.label, now)) else it }
}
