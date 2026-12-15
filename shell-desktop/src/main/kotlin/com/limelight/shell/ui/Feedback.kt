package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.Executors
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.LineEvent

/**
 * The game controllers a desktop app can pulse for the interface haptics (DELOS for Linux: SDL's rumble and a wired Razer Kishi's
 * haptics interface). The app installs them in [DesktopCuePads]; the bare desktop shell has none.
 */
interface CuePads {
    /** Whether a connected controller can vibrate; the Haptics rows show only then. */
    val vibrating: StateFlow<Boolean>

    /** Plays a cue's feel ([CueHaptic]) on every connected controller that can vibrate, each in its own way. */
    fun play(haptic: CueHaptic)
}

/** Where the desktop app puts its [CuePads], once at its start. */
object DesktopCuePads {
    @Volatile var pads: CuePads? = null
}

/**
 * Whether the "Haptics" rows show (Android: always): a desktop has no motor of its own, so only while a connected controller can
 * vibrate ([CuePads.vibrating]); a row that does nothing is not shown (DELOS-STREAM/DELOS-linux#33).
 */
@Composable
internal fun uiHapticsAvailable(): Boolean {
    val pads = DesktopCuePads.pads ?: return false
    return pads.vibrating.collectAsState().value
}

/**
 * DELOS for Linux's [Feedback] (Android: Feedback.android.kt): the same UI sounds (res/raw/ui_<cue>.wav and its takes,
 * bundled as /delos/raw/), a random take that is never the one just played, the same repeat guard, and the intro's sound
 * track as the intro's clock. The haptics go through the same [CueHaptics] to the app's [CuePads]; a desktop has no motor of
 * its own, so without a controller that can vibrate a cue buzzes nothing.
 *
 * The takes are decoded once to 16-bit PCM (the files are 24-bit WAVs, which Java Sound's mixers on macOS and on Linux's
 * PulseAudio/PipeWire do not open). A clip is opened per play and closed when it ends: the mixers have few lines, and
 * keeping one open clip per take (about 80) used them all up, so nothing played.
 */
class Feedback {
    var soundsEnabled = true
    var hapticsEnabled: Boolean
        get() = haptics.enabled
        set(value) { haptics.enabled = value }

    private val haptics = CueHaptics(device = {}, controllers = {
        val pads = DesktopCuePads.pads?.takeIf { it.vibrating.value }
        if (pads == null) emptyList() else listOf(Rumbler { haptic -> pads.play(haptic) })
    })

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

    private var focusQuietUntil = 0L

    /** Every focus change for the next [ms] is not announced (Android's Feedback: a screen's first focus settling). */
    fun silenceFocusFor(ms: Long) { focusQuietUntil = System.nanoTime() / 1_000_000 + ms }

    fun focusMoved() {
        if (System.nanoTime() / 1_000_000 < focusQuietUntil) { focusSilenced = false; return }
        if (focusSilenced) focusSilenced = false else play(Cue.MOVE)
    }

    fun play(cue: Cue) {
        val now = System.nanoTime() / 1_000_000
        if (now - lastPlayed[cue.ordinal] < REPEAT_GUARD_MS) return
        lastPlayed[cue.ordinal] = now
        if (soundsEnabled) runCatching {
            player.execute {
                val pcm = takes[cue] ?: return@execute
                val take = if (pcm.size < 2) 0 else (lastTake[cue.ordinal] + 1 + kotlin.random.Random.nextInt(pcm.size - 1)) % pcm.size
                lastTake[cue.ordinal] = take
                open(pcm[take], closeAtEnd = true)?.start()
            }
        }
        haptics.play(cue)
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
