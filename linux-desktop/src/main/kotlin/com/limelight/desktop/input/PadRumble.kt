// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.utils.RumbleTranslator

/**
 * The PC's rumble for each controller number through the rumble feel, as Android's RumblePlayback MotorOutput does for a pad with
 * motors: the low, high and two trigger motors each through [RumbleTranslator.motor] (the "Rumble feel" preset, or the original
 * mapping with the translator off), the PULSE technique's on and off phases, then the rumble intensity; the kick and the slew are
 * timed with [schedule]. [motors] gets the amplitudes as SDL's 16-bit values. Thread safe (the host's callbacks and the timer).
 */
internal class PadRumble(
    private val profile: () -> RumbleTranslator.Profile,
    private val intensity: () -> Int,
    private val clock: () -> Long,
    private val schedule: (delayMs: Long, action: () -> Unit) -> Unit,
    private val motors: (number: Int, low: Int, high: Int, left: Int, right: Int) -> Unit,
) {
    private class Output(var profile: RumbleTranslator.Profile) {
        val raw = IntArray(4)
        val amplitudes = IntArray(4)
        val states = Array(4) { RumbleTranslator.State() }
        var active = false
        var pulseEpoch = 0L
        /** Counts the timed updates so a superseded one does nothing. */
        var generation = 0
    }

    private val outputs = HashMap<Int, Output>()

    /** The stream ended ([stop]): the rumble its closing connection still brings moves nothing (ControllerHandler's stopped). */
    private var stopped = false

    /** The host's rumble for controller [number] (ControllerHandler.handleRumble). */
    @Synchronized fun rumble(number: Int, low: Int, high: Int) {
        if (stopped) return
        val out = output(number)
        out.raw[0] = low
        out.raw[1] = high
        update(number, out, hostEvent = true)
    }

    /** The host's trigger rumble for controller [number] (ControllerHandler.handleRumbleTriggers). */
    @Synchronized fun triggers(number: Int, left: Int, right: Int) {
        if (stopped) return
        val out = output(number)
        out.raw[2] = left
        out.raw[3] = right
        update(number, out, hostEvent = true)
    }

    /** The stream ends: every motor stops, for good. */
    @Synchronized fun stop() {
        stopped = true
        for ((number, out) in outputs) {
            out.generation++
            if (out.active) motors(number, 0, 0, 0, 0)
        }
        outputs.clear()
    }

    /** A changed preset starts the channels afresh (ControllerHandler.resyncRumblePlayback). */
    private fun output(number: Int): Output {
        val current = profile()
        val out = outputs.getOrPut(number) { Output(current) }
        if (out.profile != current) {
            out.profile = current
            out.states.forEach { it.reset() }
        }
        return out
    }

    private fun update(number: Int, out: Output, hostEvent: Boolean) {
        val now = clock()
        val profile = out.profile
        val nonzero = out.raw.any { it != 0 }
        if (nonzero && !out.active) out.pulseEpoch = now
        out.active = nonzero
        val pulseOff = profile.technique.isPulse && out.active && (now - out.pulseEpoch) % pulsePeriod(profile) >= maxOf(1, profile.pulseOnMs)
        val percent = intensity()
        var changed = hostEvent
        for (i in 0 until 4) {
            val level = RumbleTranslator.motor(out.raw[i], profile, out.states[i], now)
            val amplitude = if (pulseOff) 0 else RumbleTranslator.intensity(level, percent)
            changed = changed || out.amplitudes[i] != amplitude
            out.amplitudes[i] = amplitude
        }
        if (changed) motors(number, out.amplitudes[0] * 257, out.amplitudes[1] * 257, out.amplitudes[2] * 257, out.amplitudes[3] * 257)
        val delay = delay(out, now)
        if (delay == Long.MAX_VALUE) return
        val generation = ++out.generation
        schedule(delay) {
            synchronized(this) {
                if (outputs[number] === out && out.generation == generation) update(number, out, hostEvent = false)
            }
        }
    }

    private fun pulsePeriod(profile: RumbleTranslator.Profile) = maxOf(1, profile.pulseOnMs) + maxOf(1, profile.pulseOffMs)

    /** RumblePlayback.MotorOutput.delay: the next kick or slew step, or the next pulse phase. */
    private fun delay(out: Output, now: Long): Long {
        var delay = out.states.minOf { it.nextUpdateDelay(now) }
        val profile = out.profile
        if (out.active && profile.technique.isPulse) {
            val on = maxOf(1, profile.pulseOnMs)
            val phase = (now - out.pulseEpoch) % pulsePeriod(profile)
            delay = minOf(delay, if (phase < on) on - phase else pulsePeriod(profile) - phase)
        }
        return delay
    }
}
