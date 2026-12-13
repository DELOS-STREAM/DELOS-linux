// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.binding.input.razer.RazerHaptics
import com.limelight.shell.ui.CueHaptic
import com.limelight.shell.ui.CueHaptics
import com.limelight.shell.ui.CuePads
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The controllers of DELOS for Linux that play the interface haptics (Android: Feedback.android.kt's controller rumblers and
 * `kishiPulses`): every pad SDL can rumble, and a wired Razer Kishi V3 Pro (XL) through its haptics interface (its SDL rumble does
 * nothing) when the udev rule lets DELOS open it. A desktop has no motor of its own, so the Haptics rows show only while one of
 * them is connected ([vibrating]).
 *
 * [refresh] looks at the pads again (at the start and whenever one comes or goes, on SDL's thread). [play] plays a cue's feel, the
 * same on both grips: on SDL pads its motor pulses ([CueHaptics.buzzFor]; each "on" step as SDL rumble of that length, which SDL
 * stops by itself, both motors alike), on a Kishi its clicks ([CueHaptics.kishiClicks], the frames of each back to back and the silent frame); a
 * newer cue cancels the steps of one still playing.
 */
internal class LinuxCuePads(
    private val pads: () -> List<SdlController.CuePad> = SdlController::cuePads,
    private val rumble: (low: Int, high: Int, milliseconds: Int) -> Unit = { low, high, ms -> SdlController.cueRumble(low, high, ms) },
    private val kishiWritable: () -> Boolean = { RazerHapticsHidraw.writable() },
    private val kishiSensa: () -> Boolean = { RazerHapticsHidraw.sensaConnected() },
    private val kishi: (frames: Array<ByteArray>) -> Unit = defaultKishi(),
    private val schedule: (delayMs: Long, action: () -> Unit) -> Unit = ::scheduleOnTimer,
) : CuePads {
    override val vibrating = MutableStateFlow(false)
    @Volatile private var rumblePads = false
    @Volatile private var kishiPad = false
    @Volatile private var sensa = false
    @Volatile private var generation = 0

    /** Looks at the connected pads again: which can rumble through SDL, and whether a Kishi DELOS can open is there. */
    fun refresh() {
        val connected = pads()
        rumblePads = connected.any { it.rumble && !isKishi(it.ids) }
        kishiPad = connected.any { isKishi(it.ids) } && kishiWritable()
        sensa = kishiPad && kishiSensa()
        vibrating.value = rumblePads || kishiPad
    }

    override fun play(haptic: CueHaptic) {
        val sdl = rumblePads
        val razer = kishiPad
        if (!sdl && !razer) return
        val current = ++generation
        if (sdl) {
            val buzz = CueHaptics.buzzFor(haptic)
            var at = 0L
            for (i in buzz.timings.indices) {
                val level = buzz.amplitudes.getOrElse(i) { 0 }
                val length = buzz.timings[i]
                if (level > 0 && length > 0) schedule(at) {
                    if (generation == current) rumble(level * 257, level * 257, length.toInt())
                }
                at += length
            }
        }
        if (razer) {
            for (click in CueHaptics.kishiClicks(haptic, sensa)) schedule(click.milliseconds) {
                if (generation == current) kishi(click.frames)
            }
        }
    }

    private companion object {
        private val TIMER = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "DELOS interface haptics").apply { isDaemon = true }
        }

        fun scheduleOnTimer(delayMs: Long, action: () -> Unit) {
            if (delayMs <= 0) TIMER.execute(action) else TIMER.schedule(action, delayMs, TimeUnit.MILLISECONDS)
        }

        fun isKishi(ids: Int) = RazerHaptics.isKishi(ids ushr 16, ids and 0xFFFF)

        /** The Kishi output of the interface haptics, opened on the first cue and kept for the app's lifetime. */
        fun defaultKishi(): (Array<ByteArray>) -> Unit {
            val output by lazy { RazerHapticsHidraw(onDead = {}) }
            return { frames -> output.playOnce(frames) }
        }
    }
}
