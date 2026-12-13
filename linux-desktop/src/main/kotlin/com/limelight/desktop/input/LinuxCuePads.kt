// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.binding.input.razer.RazerHaptics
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
 * [refresh] looks at the pads again (at the start and whenever one comes or goes, on SDL's thread). [pulse] plays a cue's waveform:
 * each "on" step as SDL rumble of that length (SDL stops it by itself) and as Kishi levels, the Kishi silenced at the end; a newer
 * pulse cancels the steps of one still playing.
 */
internal class LinuxCuePads(
    private val pads: () -> List<SdlController.CuePad> = SdlController::cuePads,
    private val rumble: (low: Int, high: Int, milliseconds: Int) -> Unit = { low, high, ms -> SdlController.cueRumble(low, high, ms) },
    private val kishiWritable: () -> Boolean = { RazerHapticsHidraw.writable() },
    private val kishi: (level: Int) -> Unit = defaultKishi(),
    private val schedule: (delayMs: Long, action: () -> Unit) -> Unit = ::scheduleOnTimer,
) : CuePads {
    override val vibrating = MutableStateFlow(false)
    @Volatile private var rumblePads = false
    @Volatile private var kishiPad = false
    @Volatile private var generation = 0

    /** Looks at the connected pads again: which can rumble through SDL, and whether a Kishi DELOS can open is there. */
    fun refresh() {
        val connected = pads()
        rumblePads = connected.any { it.rumble && !isKishi(it.ids) }
        kishiPad = connected.any { isKishi(it.ids) } && kishiWritable()
        vibrating.value = rumblePads || kishiPad
    }

    override fun pulse(timings: LongArray, amplitudes: IntArray) {
        val sdl = rumblePads
        val razer = kishiPad
        if (!sdl && !razer) return
        val current = ++generation
        var at = 0L
        for (i in timings.indices) {
            val level = amplitudes.getOrElse(i) { 0 }
            val length = timings[i]
            if (level > 0 && length > 0) schedule(at) {
                if (generation == current) {
                    if (sdl) rumble(level * 257, level * 257, length.toInt())
                    if (razer) kishi(level)
                }
            } else if (razer && at > 0) schedule(at) { if (generation == current) kishi(0) }
            at += length
        }
        if (razer) schedule(at) { if (generation == current) kishi(0) }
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
        fun defaultKishi(): (Int) -> Unit {
            val output by lazy { RazerHapticsHidraw(onDead = {}) }
            return { level -> output.levels(level, level) }
        }
    }
}
