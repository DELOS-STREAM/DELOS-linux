package com.limelight.shell.ui

import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.roundToLong

/** Android's frames of an effect that draws about 30 times a second; DELOS for Linux sleeps between them (its EffectSceneCountTest). */
class SlowEffectFramesTest {
    /** The animated background under a game: the first of the effects' frames at least 31 ms after its last one, as on each display before. */
    @Test fun aSlowEffectTakesTheSameFramesOfTheOthersOnEveryDisplay() = kotlinx.coroutines.runBlocking {
        for ((n, rate) in listOf(60.0 to 2, 72.0 to 3, 90.0 to 4, 120.0 to 4, 144.0 to 6, 165.0 to 6).withIndex()) {
            val (hz, step) = rate
            val display = androidx.compose.runtime.BroadcastFrameClock()
            val drawn = mutableListOf<Int>()
            var frame = 0
            val job = launch(display + Dispatchers.Unconfined) { inEffectFrames(every = { EffectPace.SLOW_NANOS }) { while (true) withFrameNanos { drawn += frame } } }
            val from = 5_000_000_000L + (200L + n * 10L) * 1_000_000_000L
            while (frame < 130) { display.sendFrame(from + (frame * 1e9 / hz).roundToLong()); frame++ }
            job.cancel()
            assertEquals("$hz Hz", setOf(step), drawn.zipWithNext { a, b -> b - a }.toSet())
        }
    }
}
