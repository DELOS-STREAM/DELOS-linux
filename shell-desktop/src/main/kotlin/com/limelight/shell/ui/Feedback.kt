package com.limelight.shell.ui

import java.util.concurrent.Executors
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.LineEvent

/**
 * Whether the platform plays UI haptics: DELOS for Linux has none (a desktop pad rumbles through the stream engine only), so the
 * "Haptics" row is not shown rather than shown doing nothing (DELOS-STREAM/DELOS-linux#8).
 */
internal const val UI_HAPTICS = false

/**
 * DELOS for Linux's [Feedback] (Android: Feedback.android.kt): the same UI sounds (res/raw/ui_<cue>.wav and its takes,
 * bundled as /delos/raw/), a random take that is never the one just played, the same repeat guard, and the intro's sound
 * track as the intro's clock. No haptics yet (desktop pads rumble through the stream engine only).
 *
 * The takes are decoded once to 16-bit PCM (the files are 24-bit WAVs, which Java Sound's mixers on macOS and on Linux's
 * PulseAudio/PipeWire do not open). A clip is opened per play and closed when it ends: the mixers have few lines, and
 * keeping one open clip per take (about 80) used them all up, so nothing played.
 */
class Feedback {
    var soundsEnabled = true
    var hapticsEnabled = true

    private class Pcm(val format: AudioFormat, val bytes: ByteArray)

    private val player = Executors.newSingleThreadExecutor { Thread(it, "delos-ui-sounds").apply { isDaemon = true } }
    private val takes: Map<Cue, List<Pcm>> by lazy {
        Cue.entries.mapNotNull { cue ->
            val base = "ui_" + cue.name.lowercase()
            val pcm = (1..MAX_TAKES).mapNotNull { n -> decode(if (n == 1) base else "${base}_v$n") }
            if (pcm.isEmpty()) null else cue to pcm
        }.toMap()
    }
    private val lastTake = IntArray(Cue.entries.size)
    private val lastPlayed = LongArray(Cue.entries.size)
    private var focusSilenced = true
    @Volatile private var intro: Clip? = null

    init { player.execute { takes } }

    fun playIntro(): Boolean {
        stopIntro()
        if (!soundsEnabled) return false
        intro = decode("intro_fx")?.let { open(it, closeAtEnd = false) }?.apply { start() }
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
                val pcm = takes[cue] ?: return@execute
                val take = if (pcm.size < 2) 0 else (lastTake[cue.ordinal] + 1 + kotlin.random.Random.nextInt(pcm.size - 1)) % pcm.size
                lastTake[cue.ordinal] = take
                open(pcm[take], closeAtEnd = true)?.start()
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
    }

    /** A clip of [pcm]; with [closeAtEnd] it frees its line once it has played. */
    private fun open(pcm: Pcm, closeAtEnd: Boolean): Clip? = runCatching {
        AudioSystem.getClip().apply {
            if (closeAtEnd) addLineListener { if (it.type == LineEvent.Type.STOP) close() }
            open(pcm.format, pcm.bytes, 0, pcm.bytes.size)
        }
    }.onFailure { com.limelight.diag.DiagLog.w("Feedback", "UI sound cannot play: $it") }.getOrNull() // l10n-ignore

    /** The sound [name] as 16-bit PCM, or null when it is missing or cannot be decoded (logged). */
    private fun decode(name: String): Pcm? = runCatching {
        val stream = Feedback::class.java.getResourceAsStream("/delos/raw/$name.wav") ?: return null
        AudioSystem.getAudioInputStream(stream.buffered()).use { source ->
            val format = source.format
            val target = AudioFormat(AudioFormat.Encoding.PCM_SIGNED, format.sampleRate, 16, format.channels, format.channels * 2, format.sampleRate, false)
            val audio = if (format.encoding == AudioFormat.Encoding.PCM_SIGNED && format.sampleSizeInBits == 16) source
                else AudioSystem.getAudioInputStream(target, source)
            Pcm(audio.format, audio.readAllBytes())
        }
    }.onFailure { com.limelight.diag.DiagLog.w("Feedback", "UI sound $name cannot be decoded: $it") }.getOrNull() // l10n-ignore

    companion object {
        const val REPEAT_GUARD_MS = 35L
        const val MAX_TAKES = 4
    }
}
