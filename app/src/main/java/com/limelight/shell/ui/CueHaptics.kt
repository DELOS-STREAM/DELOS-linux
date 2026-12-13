package com.limelight.shell.ui

/** One cue's buzz: a waveform of on/off timings (ms) and their strength (0 off, 255 full). */
internal class Buzz(val timings: LongArray, val amplitudes: IntArray)

/** Something that can play a [Buzz]: the device's vibrator or one game controller's. */
internal fun interface Rumbler {
    fun play(buzz: Buzz)
}

/**
 * Where the interface haptics of a cue go: every connected game controller that can vibrate ([controllers], asked on each
 * cue: input devices with a vibrator, a wired DualSense's voice coils and a wired Razer Kishi's haptics), and the device
 * itself ([device]) only when no such controller is there (owner, 2026-11-29: with a controller in hand the player feels
 * the controller, not the handheld). Cues in [NO_HAPTICS] and the haptics switch off play nothing anywhere.
 */
internal class CueHaptics(
    private val device: (Cue) -> Unit,
    private val controllers: () -> List<Rumbler>,
) {
    var enabled = true

    fun play(cue: Cue) {
        if (!enabled || cue in NO_HAPTICS) return
        val pads = controllers()
        if (pads.isEmpty()) { device(cue); return }
        val buzz = buzzFor(cue) ?: return
        pads.forEach { it.play(buzz) }
    }

    companion object {
        /**
         * Cues without a buzz: undo (the toast's action), and what the app announces on its own (toasts, a controller coming
         * or going, the end of a stream): a vibration there would feel like a press that did not happen.
         */
        val NO_HAPTICS = setOf(Cue.UNDO, Cue.TOAST_INFO, Cue.TOAST_WARNING, Cue.TOAST_SUCCESS, Cue.PAD_CONNECT, Cue.PAD_DISCONNECT, Cue.STREAM_END)

        /**
         * Rumble motor pulses long enough for a motor to spin up. Tested on the Odin: 40 ms at 70 % cannot be felt, 60 ms at
         * 86 % barely, 80 ms at full strength clearly; 70 / 100 ms at full strength felt too strong, 60 / 80 ms still a bit
         * too much. Controllers have rumble motors too and get the same pulses.
         */
        fun buzzFor(cue: Cue): Buzz? = when (cue) {
            Cue.MOVE, Cue.BACK, Cue.STEP, Cue.TAB, Cue.MENU_OPEN, Cue.MENU_CLOSE -> Buzz(longArrayOf(0, 50), intArrayOf(0, FULL))
            Cue.SELECT, Cue.OPEN, Cue.TOGGLE, Cue.COMPLETE, Cue.SCREENSHOT, Cue.STREAM_START -> Buzz(longArrayOf(0, 70), intArrayOf(0, FULL))
            Cue.ERROR -> Buzz(longArrayOf(0, 60, 80, 60), intArrayOf(0, FULL, 0, FULL))
            else -> null
        }

        const val FULL = 255
    }
}

/**
 * A [Buzz] as four-channel 48 kHz PCM for a DualSense's voice coils ([com.limelight.binding.audio.DualSenseHaptics]): each
 * "on" segment is a 150 Hz sine on both actuators (channels 3-4) with 4 ms fades, so it lands as a crisp click and not a
 * pop; "off" segments and the speaker channels (1-2) are silent.
 */
internal fun voiceCoilBurst(buzz: Buzz): ShortArray {
    val rate = 48_000
    val totalFrames = buzz.timings.sumOf { it }.toInt() * rate / 1000
    val out = ShortArray(totalFrames * 4)
    var frame = 0
    for (i in buzz.timings.indices) {
        val frames = (buzz.timings[i] * rate / 1000).toInt()
        val amplitude = buzz.amplitudes.getOrElse(i) { 0 }
        if (amplitude > 0) {
            val fade = minOf(rate * 4 / 1000, frames / 2)
            for (f in 0 until frames) {
                val envelope = minOf(1f, minOf(f, frames - 1 - f) / fade.toFloat().coerceAtLeast(1f))
                val sample = (kotlin.math.sin(2 * Math.PI * 150 * f / rate) * 0.8 * 32767 * amplitude / 255 * envelope).toInt().toShort()
                val base = (frame + f) * 4
                out[base + 2] = sample
                out[base + 3] = sample
            }
        }
        frame += frames
    }
    return out
}
