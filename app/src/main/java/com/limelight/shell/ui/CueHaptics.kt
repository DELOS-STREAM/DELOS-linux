package com.limelight.shell.ui

import com.limelight.binding.input.razer.RazerClick
import com.limelight.binding.input.razer.RazerClickKind
import com.limelight.binding.input.razer.RazerHaptics

/**
 * The five feels of the interface haptics (owner, 2026-12-13), one vocabulary every haptic output renders in its own way and
 * always the same on both grips: a tick (short and crisp), a click (fuller), a soft click (softer and deeper), a double (two
 * taps) and a swipe (a short soft sweep). DELOS for Apple has the same `CueHaptic`.
 */
enum class CueHaptic { TICK, CLICK, SOFT, DOUBLE, SWIPE }

/** A feel as rumble motor pulses: a waveform of on/off timings (ms) and their strength (0 off, 255 full). */
internal class Buzz(val timings: LongArray, val amplitudes: IntArray)

/** Something that can play a cue's feel in its own way: the device's vibrator or one game controller's haptics. */
internal fun interface Rumbler {
    fun play(haptic: CueHaptic)
}

/**
 * Where the interface haptics of a cue go: every connected game controller that can vibrate ([controllers], asked on each
 * cue: input devices with a vibrator, a wired DualSense's voice coils and a wired Razer Kishi's haptics), and the device
 * itself ([device]) only when no such controller is there (owner, 2026-11-29: with a controller in hand the player feels
 * the controller, not the handheld). Cues in [NO_HAPTICS] and the haptics switch off play nothing anywhere.
 */
internal class CueHaptics(
    private val device: (CueHaptic) -> Unit,
    private val controllers: () -> List<Rumbler>,
) {
    var enabled = true

    fun play(cue: Cue) {
        val haptic = hapticFor(cue)
        if (!enabled || haptic == null) return
        val pads = controllers()
        if (pads.isEmpty()) { device(haptic); return }
        pads.forEach { it.play(haptic) }
    }

    companion object {
        /**
         * Cues without a feel: undo (the toast's action), and what the app announces on its own (toasts, a controller coming
         * or going, the end of a stream): a vibration there would feel like a press that did not happen.
         */
        val NO_HAPTICS = setOf(Cue.UNDO, Cue.TOAST_INFO, Cue.TOAST_WARNING, Cue.TOAST_SUCCESS, Cue.PAD_CONNECT, Cue.PAD_DISCONNECT, Cue.STREAM_END)

        /** The time between the two taps of a double (an error), on every output. */
        const val DOUBLE_GAP_MS = 140

        /**
         * A cue's feel: a move, a step and a menu opening or closing tick, going back is soft, switching tabs a swipe, an
         * error a double, everything else that buzzes a click. Null for [NO_HAPTICS].
         */
        fun hapticFor(cue: Cue): CueHaptic? = when (cue) {
            in NO_HAPTICS -> null
            Cue.MOVE, Cue.STEP, Cue.MENU_OPEN, Cue.MENU_CLOSE -> CueHaptic.TICK
            Cue.BACK -> CueHaptic.SOFT
            Cue.TAB -> CueHaptic.SWIPE
            Cue.ERROR -> CueHaptic.DOUBLE
            else -> CueHaptic.CLICK
        }

        /**
         * A feel as rumble motor pulses, the same on every motor. Long enough for a motor to spin up, tested on the Odin: 40 ms
         * at 70 % cannot be felt, 60 ms at 86 % barely, 80 ms at full strength clearly; 70 / 100 ms at full strength felt too
         * strong. A soft click lets a full start fall to a weak tail, a swipe swells and fades.
         */
        fun buzzFor(haptic: CueHaptic): Buzz = when (haptic) {
            CueHaptic.TICK -> Buzz(longArrayOf(0, 50), intArrayOf(0, FULL))
            CueHaptic.CLICK -> Buzz(longArrayOf(0, 70), intArrayOf(0, FULL))
            CueHaptic.SOFT -> Buzz(longArrayOf(0, 40, 40), intArrayOf(0, FULL, 96))
            CueHaptic.DOUBLE -> Buzz(longArrayOf(0, 60, DOUBLE_GAP_MS - 60L, 60), intArrayOf(0, FULL, 0, FULL))
            CueHaptic.SWIPE -> Buzz(longArrayOf(0, 25, 25, 25), intArrayOf(0, 96, 176, 96))
        }

        /**
         * A feel as a wired Razer Kishi's clicks ([RazerHaptics.clickReport]; [sensa]: a V3 Pro XL): a tick, a firm click, a
         * soft click, two ticks [DOUBLE_GAP_MS] apart, or a swipe.
         */
        fun kishiClicks(haptic: CueHaptic, sensa: Boolean): List<RazerClick> {
            fun click(kind: RazerClickKind, at: Long = 0) = RazerClick(at, RazerHaptics.clickReport(kind, sensa))
            return when (haptic) {
                CueHaptic.TICK -> listOf(click(RazerClickKind.TICK))
                CueHaptic.CLICK -> listOf(click(RazerClickKind.FIRM))
                CueHaptic.SOFT -> listOf(click(RazerClickKind.SOFT))
                CueHaptic.DOUBLE -> listOf(click(RazerClickKind.TICK), click(RazerClickKind.TICK, DOUBLE_GAP_MS.toLong()))
                CueHaptic.SWIPE -> listOf(click(RazerClickKind.SWIPE))
            }
        }

        const val FULL = 255
    }
}

/** One tone of a voice-coil feel: [ms] long from [startMs], its pitch gliding from [fromHz] to [toHz], at [gain] (0..1). */
internal class VoiceCoilTone(val startMs: Int, val ms: Int, val fromHz: Double, val toHz: Double, val gain: Double, val fadeMs: Int)

/**
 * A feel on a DualSense's voice coils: a tick is a short high tone, a click a fuller 150 Hz tone, a soft click a weak low
 * one, a double two ticks [CueHaptics.DOUBLE_GAP_MS] apart, a swipe a gentle tone gliding up.
 */
internal fun voiceCoilTones(haptic: CueHaptic): List<VoiceCoilTone> = when (haptic) {
    CueHaptic.TICK -> listOf(VoiceCoilTone(0, 12, 220.0, 220.0, 1.0, 3))
    CueHaptic.CLICK -> listOf(VoiceCoilTone(0, 25, 150.0, 150.0, 1.0, 4))
    CueHaptic.SOFT -> listOf(VoiceCoilTone(0, 35, 80.0, 80.0, 0.6, 8))
    CueHaptic.DOUBLE -> listOf(VoiceCoilTone(0, 20, 170.0, 170.0, 1.0, 4), VoiceCoilTone(CueHaptics.DOUBLE_GAP_MS, 20, 170.0, 170.0, 1.0, 4))
    CueHaptic.SWIPE -> listOf(VoiceCoilTone(0, 60, 90.0, 260.0, 0.45, 25))
}

/**
 * A feel ([voiceCoilTones]) as four-channel 48 kHz PCM for a DualSense's voice coils
 * ([com.limelight.binding.audio.DualSenseHaptics]): each tone on both actuators (channels 3-4) with fades, so it lands as a
 * crisp tap and not a pop; the speaker channels (1-2) and the time between tones are silent.
 */
internal fun voiceCoilBurst(haptic: CueHaptic): ShortArray {
    val rate = 48_000
    val tones = voiceCoilTones(haptic)
    val totalFrames = tones.maxOf { it.startMs + it.ms } * rate / 1000
    val out = ShortArray(totalFrames * 4)
    for (tone in tones) {
        val start = tone.startMs * rate / 1000
        val frames = tone.ms * rate / 1000
        val fade = minOf(rate * tone.fadeMs / 1000, frames / 2).coerceAtLeast(1)
        var phase = 0.0
        for (f in 0 until frames) {
            val hz = tone.fromHz + (tone.toHz - tone.fromHz) * f / frames
            phase += 2 * Math.PI * hz / rate
            val envelope = minOf(1f, minOf(f, frames - 1 - f) / fade.toFloat())
            val sample = (kotlin.math.sin(phase) * 0.8 * 32767 * tone.gain * envelope).toInt().toShort()
            val base = (start + f) * 4
            out[base + 2] = sample
            out[base + 3] = sample
        }
    }
    return out
}
