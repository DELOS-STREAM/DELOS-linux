package com.limelight.shell.ui

import java.util.concurrent.Executors
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.FloatControl

/**
 * DELOS for Linux's [Feedback] (Android: Feedback.android.kt): the same UI sounds (res/raw/ui_<cue>.wav and its takes,
 * bundled as /delos/raw/), a random take that is never the one just played, the same repeat guard, and the intro's sound
 * track as the intro's clock. No haptics yet (desktop pads rumble through the stream engine only).
 */
class Feedback {
    var soundsEnabled = true
    var hapticsEnabled = true

    private val player = Executors.newSingleThreadExecutor { Thread(it, "delos-ui-sounds").apply { isDaemon = true } }
    private val takes: Map<Cue, List<Clip>> by lazy {
        Cue.entries.mapNotNull { cue ->
            val base = "ui_" + cue.name.lowercase()
            val clips = (1..MAX_TAKES).mapNotNull { n -> open(if (n == 1) base else "${base}_v$n") }
            if (clips.isEmpty()) null else cue to clips
        }.toMap()
    }
    private val lastTake = IntArray(Cue.entries.size)
    private val lastPlayed = LongArray(Cue.entries.size)
    private var focusSilenced = true
    private var intro: Clip? = null

    init { player.execute { takes } }

    fun playIntro(): Boolean {
        stopIntro()
        if (!soundsEnabled) return false
        intro = open("intro_fx")?.apply { start() }
        return intro != null
    }

    /** Where the intro's sound is, in milliseconds of what has played, or null once it has ended or when it does not play. */
    fun introPositionMs(): Float? {
        val clip = intro ?: return null
        if (!clip.isRunning && clip.framePosition >= clip.frameLength) return null
        return clip.microsecondPosition / 1000f
    }

    fun stopIntro() {
        intro?.close()
        intro = null
    }

    fun silenceNextFocus() { focusSilenced = true }

    fun focusMoved() { if (focusSilenced) focusSilenced = false else play(Cue.MOVE) }

    fun play(cue: Cue) {
        val now = System.nanoTime() / 1_000_000
        if (now - lastPlayed[cue.ordinal] < REPEAT_GUARD_MS) return
        lastPlayed[cue.ordinal] = now
        if (!soundsEnabled) return
        runCatching {
            player.execute {
                val clips = takes[cue] ?: return@execute
                val take = if (clips.size < 2) 0 else (lastTake[cue.ordinal] + 1 + kotlin.random.Random.nextInt(clips.size - 1)) % clips.size
                lastTake[cue.ordinal] = take
                clips[take].apply { stop(); framePosition = 0; start() }
            }
        }
    }

    /** Android keeps its output open between cues; the desktop mixer needs nothing. */
    @Suppress("UNUSED_PARAMETER")
    fun holdOutput(on: Boolean) {}

    fun reroute() {}

    fun release() {
        stopIntro()
        player.shutdownNow()
        runCatching { takes.values.flatten().forEach(Clip::close) }
    }

    /**
     * The sound [name] as a ready clip. The sounds are 24-bit WAVs, which Java Sound's mixers (macOS, PulseAudio/PipeWire through
     * ALSA) do not open: they are decoded to 16-bit PCM first. A sound that cannot play is logged, not silently dropped.
     */
    private fun open(name: String): Clip? = runCatching {
        val stream = Feedback::class.java.getResourceAsStream("/delos/raw/$name.wav") ?: return null
        AudioSystem.getAudioInputStream(stream.buffered()).use { source ->
            val format = source.format
            val audio = if (format.encoding == AudioFormat.Encoding.PCM_SIGNED && format.sampleSizeInBits == 16) source
            else AudioSystem.getAudioInputStream(AudioFormat(AudioFormat.Encoding.PCM_SIGNED, format.sampleRate, 16, format.channels,
                format.channels * 2, format.sampleRate, false), source)
            AudioSystem.getClip().apply {
                open(audio)
                (getControl(FloatControl.Type.MASTER_GAIN) as? FloatControl)?.let { it.value = 0f }
            }
        }
    }.onFailure { com.limelight.diag.DiagLog.w("Feedback", "UI sound $name cannot play: $it") }.getOrNull() // l10n-ignore

    companion object {
        const val REPEAT_GUARD_MS = 35L
        const val MAX_TAKES = 4
    }
}
