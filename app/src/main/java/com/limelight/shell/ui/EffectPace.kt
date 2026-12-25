package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos

/**
 * The frames in which effects draw (owner, 2026-12-25): what the player moves, and every transition that belongs to it, runs at the display's own
 * rate; what loops for decoration (the game background's tilt, animated backgrounds, pulses, bobbing glyphs) at most about 60 times a second.
 * Only whole frames of the display are skipped, so the steps are even: 60 of 120 Hz, 72 of 144, 55 of 165, 45 of 90, all of 60.
 *
 * At rest all effects share their frames: taking turns, they would still draw the window in every frame. For [BUSY_NANOS] after an input
 * each keeps its own steps instead: with everything in every second frame the GPU's clock followed the light frames and the heavy ones
 * came late while the library's row moved (AYN Thor, 4 lost frames a step instead of 1; docs/gui/PERFORMANCE.md).
 */
internal class EffectPace {
    private var last = Long.MIN_VALUE
    private var drawn = Long.MIN_VALUE
    private var busyUntil = Long.MIN_VALUE

    /** Whether an effect that drew last in the frame of [own] draws in the frame of [frameNanos]. */
    fun draws(frameNanos: Long, own: Long): Boolean = if (frameNanos < busyUntil) due(frameNanos, own) else together(frameNanos)

    /** A key, a button or a finger at [uptimeMs]: the interface moves for a moment. */
    fun input(uptimeMs: Long) { busyUntil = uptimeMs * 1_000_000L + BUSY_NANOS }

    /** The frames shared at rest: the same answer for every effect that asks about one frame. */
    private fun together(frameNanos: Long): Boolean {
        if (frameNanos != last) {
            last = frameNanos
            if (due(frameNanos, drawn)) drawn = frameNanos
        }
        return drawn == frameNanos
    }

    /** Never drawn, a clock that went back, or a whole step later. */
    private fun due(frameNanos: Long, since: Long): Boolean = since == Long.MIN_VALUE || frameNanos < since || frameNanos - since >= STEP_NANOS

    companion object {
        /** Between two frames of 72 Hz and of 90 Hz: 144 Hz draws every second frame, 60 Hz every one. */
        const val STEP_NANOS = 13_000_000L

        /** How long the interface counts as moving after an input: a step of the library with its background's fade. */
        const val BUSY_NANOS = 1_000_000_000L

        /** The interface's own: every window's frames come from the main thread's one clock. */
        val shared = EffectPace()
    }
}

/** This endless animation's value as an effect draws it ([EffectPace]). */
@Composable
internal fun State<Float>.atEffectPace(): State<Float> {
    val source = this
    val shown = remember(source) { mutableFloatStateOf(source.value) }
    LaunchedEffect(source) {
        var drawn = Long.MIN_VALUE
        while (true) withFrameNanos { now ->
            if (EffectPace.shared.draws(now, drawn)) {
                drawn = now
                shown.floatValue = source.value
            }
        }
    }
    return shown
}
