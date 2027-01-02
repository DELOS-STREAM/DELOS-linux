package com.limelight.shell.ui

import androidx.compose.runtime.MonotonicFrameClock

/**
 * What the effects of a window share ([EffectFrames]). On Android the frames of every window come from the main thread's one clock, so all
 * share [EffectPace.shared]; and a frame in which nothing changes draws nothing, so an effect waits for its next one awake.
 */
internal object EffectScene {
    @Suppress("UNUSED_PARAMETER")
    fun of(display: MonotonicFrameClock) = this

    /** Whether an effect that drew last in the frame of [own] draws in the frame of [frameNanos]. */
    fun draws(frameNanos: Long, own: Long): Boolean = EffectPace.shared.draws(frameNanos, own)

    /** The scene of an effect that draws in few of these frames: this one, since the others cost nothing. */
    fun slower() = this

    /** Before an effect asks for a frame. */
    suspend fun sleep() = Unit
}
