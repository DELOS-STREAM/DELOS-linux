// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.audio

import com.limelight.desktop.nativeapi.SystemVolume
import com.limelight.diag.DiagLog
import com.limelight.nvstream.jni.MoonBridge

/**
 * The **Auto** surround setting of a PC stream on Linux (`list_audio_config` = `auto`; Android: SurroundAuto.kt): at stream start it
 * asks the PC for as many channels as the output plays, 7.1 for at least eight, 5.1 for six, stereo otherwise. The output is the
 * sound server's default sink, which [SystemVolume] follows. Linux has no system spatializer to ask (Android's Spatializer): a
 * virtual surround sink (PipeWire's spatializer filter) lists its own channels like any sink, so it counts as a multichannel output,
 * and the reading is never spatial.
 */
internal object SurroundAuto {
    /** What Auto gives (Android SurroundAuto.decide, the same rule and numbers): [routeChannels] the output's channels, 0 unknown. */
    fun decide(routeChannels: Int, spatializes71: Boolean, spatializes51: Boolean): AudioReading = when {
        routeChannels >= 8 || spatializes71 -> AudioReading(8, spatializes71)
        routeChannels >= 6 || spatializes51 -> AudioReading(6, spatializes51)
        else -> AudioReading(2, false)
    }

    /** What Auto gives on the default sink now ([routeChannels], 0 while the sound server is not known): used at stream start. */
    fun current(routeChannels: Int = SystemVolume.outputChannels): AudioReading =
        decide(routeChannels, spatializes71 = false, spatializes51 = false).also {
            DiagLog.i("Stream", "Auto surround: output channels $routeChannels -> $it") // l10n-ignore
        }

    fun configuration(routeChannels: Int = SystemVolume.outputChannels): MoonBridge.AudioConfiguration =
        when (current(routeChannels).channels) {
            8 -> MoonBridge.AUDIO_CONFIGURATION_71_SURROUND
            6 -> MoonBridge.AUDIO_CONFIGURATION_51_SURROUND
            else -> MoonBridge.AUDIO_CONFIGURATION_STEREO
        }

    /** The stream's live sound for the statistics overlay (Android: SurroundAuto.reading): its [channels] while it plays, else null. */
    fun reading(channels: Int): AudioReading? = if (channels > 0) AudioReading(channels, false) else null

    /** What Auto gives on a default sink of [routeChannels] for the Settings preview (Android: AutoAudioWatch); null while none is known. */
    fun preview(routeChannels: Int): AudioReading? = if (routeChannels > 0) decide(routeChannels, spatializes71 = false, spatializes51 = false) else null
}
