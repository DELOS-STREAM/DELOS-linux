package com.limelight.binding.audio

/** What the stream's sound is: its channel count and whether the system spatializes it. Shown by the statistics overlay. */
data class AudioReading(val channels: Int, val spatial: Boolean) {
    /** "2.0", "5.1", "7.1" (other counts as a plain number), and the spatial word after it when the system spatializes the sound. */
    fun text(spatialWord: String): String = if (spatial) "$layout $spatialWord" else layout

    private val layout: String
        get() = when (channels) { 2 -> "2.0"; 6 -> "5.1"; 8 -> "7.1"; else -> channels.toString() } // l10n-ignore: channel layouts

    /** The Auto setting's preview in brackets: "7.1 · spatial audio", "5.1", "stereo". */
    fun preview(spatialAudio: String, stereo: String): String = when {
        channels <= 2 -> stereo
        spatial -> "$layout · $spatialAudio" // l10n-ignore: layout and separator
        else -> layout
    }
}
