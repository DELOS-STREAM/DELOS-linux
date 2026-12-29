package com.limelight.shell.ui

import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToLong

/** Effects draw at most about 60 times a second and in even steps of the display's own frames (owner, 2026-12-25). */
class EffectPaceTest {
    private val start = 5_000_000_000L

    /** The frames of one second at [hz] in which an effect whose first frame is [from] draws. */
    private fun frames(pace: EffectPace, hz: Double, from: Int = 0): List<Int> {
        var own = Long.MIN_VALUE
        return (from until hz.toInt()).filter { i ->
            val now = start + (i * 1e9 / hz).roundToLong()
            pace.draws(now, own).also { if (it) own = now }
        }
    }

    @Test fun everyDisplayGetsEvenStepsOfAboutSixtyAtRestAndInMotion() {
        for (busy in listOf(false, true)) for ((hz, step) in listOf(48.0 to 1, 60.0 to 1, 59.94 to 1, 72.0 to 1, 90.0 to 2, 120.0 to 2, 119.88 to 2, 144.0 to 2, 165.0 to 3, 240.0 to 4)) {
            val pace = EffectPace()
            if (busy) pace.input(start / 1_000_000)
            val drawn = frames(pace, hz)
            assertEquals("$hz Hz, busy $busy", setOf(step), drawn.zipWithNext { a, b -> b - a }.toSet())
            assertTrue(hz / step <= 72.0)
        }
    }

    /** At rest every second frame is free; while the interface moves each effect keeps its own steps, so no frame has to carry them all. */
    @Test fun effectsShareTheirFramesOnlyAtRest() {
        for (busy in listOf(false, true)) {
            val pace = EffectPace()
            if (busy) pace.input(start / 1_000_000)
            val own = longArrayOf(Long.MIN_VALUE, Long.MIN_VALUE)
            val drawn = List(2) { mutableSetOf<Int>() }
            for (i in 0 until 100) for (effect in 0..1) {
                if (effect == 1 && i == 0) continue   // begins one frame later
                val now = start + i * 8_333_333L
                if (pace.draws(now, own[effect])) { own[effect] = now; drawn[effect] += i }
            }
            assertEquals("busy $busy", if (busy) 0 else drawn[1].size, (drawn[0] intersect drawn[1]).size)
        }
    }

    /** The wave and the game background under it: together also while the interface moves, about 30 times a second on every display. */
    @Test fun whatIsSlowAndWholeScreenAlwaysSharesItsFrames() {
        for ((hz, step) in listOf(60.0 to 2, 90.0 to 3, 120.0 to 4, 144.0 to 5)) {
            val pace = EffectPace(step = EffectPace.SLOW_NANOS)
            val drawn = List(2) { mutableListOf<Int>() }
            val own = longArrayOf(Long.MIN_VALUE, Long.MIN_VALUE)
            for (i in 0 until 200) for (effect in 0..1) {
                if (effect == 1 && i < 3) continue   // begins later
                val now = start + (i * 1e9 / hz).roundToLong()
                if (pace.draws(now, own[effect])) { own[effect] = now; drawn[effect] += i }
            }
            assertEquals("$hz Hz", setOf(step), drawn[0].zipWithNext { a, b -> b - a }.toSet())
            assertEquals("$hz Hz", drawn[0].filter { it >= 3 }, drawn[1])
        }
    }

    /** At rest the game background moves in the wave's frames alone; while the interface moves the shared pace decides, as without the wave. */
    @Test fun theSlowPaceHasNoSayWhileTheInterfaceMoves() {
        val now = start + 40_000_000_000L
        val wave = EffectPace.slow.draws(now, Long.MIN_VALUE)
        assertEquals(wave, EffectPace.slowAtRest(now, Long.MIN_VALUE, moving = false))
        assertEquals(false, EffectPace.slowAtRest(now + 16_000_000L, now, moving = false))
        assertEquals(null, EffectPace.slowAtRest(now + 16_000_000L, now, moving = true))
    }

    /** As the cloud's page has them at rest: the wave, and the game background under it, which began a frame later. */
    @Test fun atRestTheWaveAndTheGameBackgroundDrawInOneFrame() = kotlinx.coroutines.runBlocking {
        val display = androidx.compose.runtime.BroadcastFrameClock()
        val drawn = List(2) { mutableListOf<Long>() }
        val effects = listOf(EffectPace.slow::draws, { now: Long, own: Long -> EffectPace.slowAtRest(now, own) })
        val jobs = effects.mapIndexed { i, pace ->
            launch(display + Dispatchers.Unconfined) { inEffectFrames(pace) { while (true) withFrameNanos { drawn[i] += it } } }
        }
        val from = start + 90_000_000_000L
        for (i in 0 until 120) display.sendFrame(from + i * 8_333_333L)
        jobs.forEach { it.cancel() }
        assertEquals(30, drawn[0].size)
        assertEquals(drawn[0], drawn[1])
    }

    @Test fun theMotionEndsASecondAfterTheLastInputAndAClockThatGoesBackStopsNothing() {
        val pace = EffectPace()
        pace.input(start / 1_000_000)
        assertTrue(pace.draws(start + EffectPace.BUSY_NANOS - 1, start))
        assertTrue(pace.draws(start + EffectPace.BUSY_NANOS, start))
        assertTrue(pace.draws(1L, start))
    }
}
