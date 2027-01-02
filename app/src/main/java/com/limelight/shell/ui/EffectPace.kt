package com.limelight.shell.ui

import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/**
 * The frames in which effects draw (owner, 2026-12-25): what the player moves, and every transition that belongs to it, runs at the display's own
 * rate; what loops for decoration (the game background's tilt, animated backgrounds, pulses, bobbing glyphs) at most about 60 times a second.
 * Only whole frames of the display are skipped, so the steps are even: 60 of 120 Hz, 72 of 144, 55 of 165, 45 of 90, all of 60.
 *
 * At rest all effects share their frames: taking turns, they would still draw the window in every frame. For [BUSY_NANOS] after an input
 * each keeps its own steps instead: with everything in every second frame the GPU's clock followed the light frames and the heavy ones
 * came late while the library's row moved (AYN Thor, 4 lost frames a step instead of 1; docs/gui/PERFORMANCE.md).
 */
internal class EffectPace(
    /** The pace that hears the input, where every window has its own: the interface moves in all of them. */
    private val input: EffectPace? = null,
    val step: Long = STEP_NANOS,
) {
    private var last = Long.MIN_VALUE
    private var drawn = Long.MIN_VALUE
    private var busyUntil = Long.MIN_VALUE

    /** Whether an effect that drew last in the frame of [own] draws in the frame of [frameNanos]. */
    fun draws(frameNanos: Long, own: Long): Boolean = if (moving(frameNanos)) due(frameNanos, own) else together(frameNanos)

    /** Whether the interface moves at [nanos] ([input]). */
    fun moving(nanos: Long): Boolean = nanos < busyUntil || input?.moving(nanos) == true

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
    private fun due(frameNanos: Long, since: Long): Boolean = since == Long.MIN_VALUE || frameNanos < since || frameNanos - since >= step

    companion object {
        /** Between two frames of 72 Hz and of 90 Hz: 144 Hz draws every second frame, 60 Hz every one. */
        const val STEP_NANOS = 13_000_000L

        /** How long the interface counts as moving after an input: a step of the library with its background's fade. */
        const val BUSY_NANOS = 1_000_000_000L

        /** The pace of what is slow and as large as the screen. */
        const val SLOW_NANOS = 31_000_000L

        /** The interface's own. */
        val shared = EffectPace()

        /**
         * About 30 times a second and always in the same frames, for what is soft and slow and as large as the screen (XBOX's wave and the change of the
         * game over it): each of its frames draws the window and blurs every glass again, so taking turns would cost twice.
         */
        val slow = EffectPace(step = SLOW_NANOS)

        /**
         * [slow] at rest, no say (null) while the interface moves: then the GPU's clock would follow the light frames between the slow ones, and
         * the heavy ones come late (the cloud library's fast scroll on the Odin: 2 to 5 frames over 33 ms a run, none without).
         */
        fun slowAtRest(frameNanos: Long, own: Long, moving: Boolean = shared.moving(frameNanos)): Boolean? = if (moving) null else slow.draws(frameNanos, own)
    }
}

/**
 * The display's frames in which one effect draws ([EffectPace]), as a frame clock: an animation or a frame loop on it ([inEffectFrames])
 * runs in no other; [pace]: a slower one of its own ([EffectPace.slow]), null where it has no say; [every]: of these frames only those at least so many
 * nanoseconds apart ([EffectPace.SLOW_NANOS] or 0: all), which are also the only ones it asks for where that matters ([EffectScene.slower]). What a window's effects share, and whether they sleep between their frames, is the platform's [EffectScene].
 */
internal class EffectFrames(private val display: MonotonicFrameClock, private val pace: ((frameNanos: Long, own: Long) -> Boolean?)? = null,
    private val every: () -> Long = { 0L }) : MonotonicFrameClock {
    private val scene = EffectScene.of(display)
    private var own = Long.MIN_VALUE
    private var drawn = Long.MIN_VALUE

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        while (true) {
            val apart = every()
            val scene = if (apart > 0L) this.scene.slower() else this.scene
            scene.sleep()
            var draws = false
            val result = display.withFrameNanos { now ->
                // The scene hears of every frame, or its sleep would lose the count
                val shared = scene.draws(now, own)
                if (!(pace?.invoke(now, own) ?: shared)) null
                else {
                    own = now
                    // A slower scene's frames are that far apart already
                    if (apart > 0L && scene === this.scene && drawn != Long.MIN_VALUE && now - drawn in 0 until apart) null
                    else {
                        draws = true
                        drawn = now
                        onFrame(now)
                    }
                }
            }
            @Suppress("UNCHECKED_CAST")
            if (draws) return result as R
        }
    }
}

/** Runs [block]'s animations and frame loops in an effect's own frames ([EffectFrames]). */
internal suspend fun <T> inEffectFrames(pace: ((frameNanos: Long, own: Long) -> Boolean?)? = null, every: () -> Long = { 0L }, block: suspend CoroutineScope.() -> T): T =
    withContext(EffectFrames(checkNotNull(currentCoroutineContext()[MonotonicFrameClock]), pace, every), block)

/** An effect's endless animation from [from] to [to], in the frames effects draw in ([EffectPace]); [slow]: with the page's slow ones ([EffectPace.slowAtRest]). */
@Composable
internal fun rememberEffectLoop(from: Float, to: Float, spec: InfiniteRepeatableSpec<Float>, slow: Boolean = false): State<Float> {
    val shown = remember { mutableFloatStateOf(from) }
    LaunchedEffect(slow) {
        inEffectFrames(if (slow) { now, own -> EffectPace.slowAtRest(now, own) } else null) { animate(from, to, animationSpec = spec) { value, _ -> shown.floatValue = value } }
    }
    return shown
}
