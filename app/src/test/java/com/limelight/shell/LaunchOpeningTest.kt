package com.limelight.shell

import com.limelight.binding.audio.LaunchSound
import com.limelight.binding.video.LaunchArrival
import com.limelight.binding.video.LaunchSource
import com.limelight.binding.video.LaunchVideo
import com.limelight.shell.ui.HyperspaceConfig
import com.limelight.shell.ui.HyperspaceTimeline
import com.limelight.shell.ui.HyperspaceTravel
import com.limelight.shell.ui.LaunchHandoff
import com.limelight.shell.ui.TunnelRun
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tunnel opens into a stream that runs, in one go (owner, 2026-12-29: some stood for seconds at their end). */
class LaunchOpeningTest {
    /** A stream on a clock of its own: [pictures] are shown then, the effect's pass is ready [warm] ms after it was asked for. */
    private class Door(val pictures: (Long) -> Int, val warm: Long = 60, val source: LaunchSource = LaunchSource.PC, val end: Long = Long.MAX_VALUE,
                       override val quiet: Boolean = false, val error: String? = null, val restart: Long = Long.MAX_VALUE) : LaunchDoor {
        var time = 0L
        var openedAt: Long? = null
        var asked: Long? = null
        var failed: String? = null
        val waitsInside = ArrayList<Long>()
        val steps = ArrayList<Pair<Long, Float>>()
        val arrivals = ArrayList<Float>()
        private var inside = false
        val sound = LaunchSound.hold()
        val heard = ArrayList<Pair<Float, Float>>()
        fun gain() = LaunchSound.gain(time * 1_000_000)
        override fun now() = time
        override val finishing get() = time >= end
        override fun video() = pictures(time).let { LaunchVideo(it > 0, it, source, starts = if (time < restart) 1 else 2) }
        override val arrivalReady get() = asked?.let { time - (if (time < restart) it else maxOf(it, restart)) >= warm } == true
        override val arrivalComplete get() = arrivals.lastOrNull() == 1f && !inside
        override val arrivalError get() = error
        override fun arrival(progress: Float) { if (asked == null) asked = time; arrivals += progress }
        override fun arrivalFailed(error: String) { failed = error }
        override suspend fun pause() { if (inside) waitsInside += time; time += 8 }
        override suspend fun open(step: (Float) -> Unit) {
            openedAt = time
            inside = true
            val from = time
            while (time - from < HyperspaceConfig.OPENING_MS) {
                time += 16
                val value = ((time - from).toFloat() / HyperspaceConfig.OPENING_MS).coerceAtMost(1f)
                steps += time to value
                step(value)
                heard += value to gain()
            }
            inside = false
        }
    }

    private fun Door.run(effect: Boolean = true, inputOnly: Boolean = false, from: Float = HyperspaceConfig.OPENS_AT): String {
        assertEquals("silent behind the loader", 0f, gain())
        val opening = LaunchOpening(this, effect, sound, { from })
        runBlocking { opening.run(inputOnly) {} }
        return opening.line(4000)
    }

    private fun at60(from: Long, to: Long = Long.MAX_VALUE) = { now: Long -> if (now < from) 0 else ((minOf(now, to) - from) * 60 / 1000).toInt() + 1 }

    @Test fun theOpeningIsOneRunWithoutAHold() {
        val door = Door(at60(0))
        val line = door.run()
        assertTrue("$line", door.openedAt!! in 60L..72L)
        assertEquals(emptyList<Long>(), door.waitsInside)
        assertEquals(HyperspaceConfig.OPENING_MS / 16 + 1, door.steps.size)
        door.steps.zipWithNext { a, b -> assertEquals(16L, b.first - a.first); assertTrue(b.second > a.second) }
        assertNull(door.failed)
        val done = 64 + (HyperspaceConfig.OPENING_MS + 15) / 16 * 16
        assertEquals("Start: connected after 4000 ms, first picture +0, running +40, effect ready +64, opened +64, done +$done, full sound +$done, effect shown", line)
    }

    @Test fun picturesThatStopInsideDoNotStopIt() {
        val whole = Door(at60(0)).also { it.run() }
        val broken = Door(at60(0, to = 300)).also { it.run() }
        assertEquals(whole.steps, broken.steps)
        assertEquals(1f, broken.arrivals.last())
        assertEquals(emptyList<Long>(), broken.waitsInside)
    }

    @Test fun thePassIsReadyBeforeItOpensOrIsLeftOut() {
        val slow = Door(at60(0), warm = 5000).also { it.run() }
        assertTrue("${slow.openedAt}", slow.openedAt!! in LaunchArrival.READY_WAIT_MS..LaunchArrival.READY_WAIT_MS + 50)
        assertEquals("Arrival preparation timed out", slow.failed)
        assertEquals("only asked for, never moved", listOf(0f), slow.arrivals)
        assertTrue(Door(at60(0), warm = 5000).run().endsWith("effect left out: Arrival preparation timed out"))
        val broken = Door(at60(0), error = "gpu").also { it.run() }
        assertTrue(broken.openedAt!! < 50)
        assertEquals("gpu", broken.failed)
        val calm = Door(at60(0)).also { it.run(effect = false) }
        assertTrue(calm.openedAt!! < 50)
        assertEquals(emptyList<Float>(), calm.arrivals)
    }

    @Test fun anXboxThatStartsAgainIsFlownThroughAndThenOpensInOneGo() {
        val door = Door({ now -> minOf((now * 60 / 1000).toInt() + 1, 4) + if (now < 3500) 0 else ((now - 3500) * 60 / 1000).toInt() + 1 }, source = LaunchSource.XBOX)
        val line = door.run()
        assertTrue(line, door.openedAt!! in 3800L..3860L)
        assertTrue("the effect takes the picture over only then", door.asked!! >= 3700)
        assertEquals(emptyList<Long>(), door.waitsInside)
    }

    /** The effect was nearly ready when the decoder started again: it is waited for anew, as long as for the first one and no longer. */
    @Test fun aDecoderThatStartsAgainKeepsTheEffect() {
        val door = Door(at60(0), warm = 400, restart = 350)
        val line = door.run()
        assertTrue(line, door.openedAt!! in 750L..766L)
        assertNull(door.failed)
        assertTrue(line, line.endsWith("effect shown"))
        val slow = Door(at60(0), warm = 5000, restart = 350).also { it.run() }
        assertTrue("${slow.openedAt}", slow.openedAt!! in 850L..870L)
    }

    @Test fun aStreamThatEndsOrHasNoPictureNeverOpens() {
        val none = Door({ 0 }, end = 10_000)
        assertEquals("Start: connected after 4000 ms, first picture never, running never, effect ready never, opened never, done never, full sound never, effect never shown", none.run())
        assertNull(none.openedAt)
        val cancelled = Door(at60(9_000), end = 500).also { it.run() }
        assertNull(cancelled.openedAt)
        assertEquals("the wait ends with the stream", 504L, cancelled.time)
    }

    @Test fun aReturnGoesWithItsFirstPictureAndInputOnlyWithTheConnection() {
        val back = Door(at60(200), quiet = true).also { it.run(effect = false) }
        assertNull(back.openedAt)
        assertTrue(back.time in 200L..208L)
        assertEquals(0L, Door({ error("looked for a picture") }).also { it.run(effect = false, inputOnly = true) }.openedAt)
    }

    /** The calm scene and the one before Android 13 let the picture through from the start: it must move, not rest as behind a tunnel. */
    @Test fun thePictureMovesWhereverItIsSeen() {
        val seen = Door(at60(0)).also { it.run(from = 0f) }
        assertEquals("only asked for before the opening", 0f, seen.arrivals.first())
        assertTrue(seen.arrivals.drop(1).all { it >= LaunchArrival.DRAWN_FROM })
        val hidden = Door(at60(0)).also { it.run() }
        assertTrue("behind a tunnel it rests", hidden.arrivals[1] < LaunchArrival.DRAWN_FROM)
    }

    @Test fun theGameIsHeardFromWhereItsPictureIsSeen() {
        val door = Door(at60(0)).also { it.run() }
        door.heard.forEach { (opening, gain) -> assertEquals("$opening", opening > HyperspaceConfig.OPENS_AT, gain > 0f) }
        door.heard.zipWithNext { a, b -> assertTrue(b.second >= a.second) }
        assertEquals(1f, door.gain())
    }

    @Test fun everyEndOfTheLoaderGivesTheFullSound() {
        fun full(name: String, door: Door, effect: Boolean = true, inputOnly: Boolean = false, from: Float = HyperspaceConfig.OPENS_AT) {
            door.run(effect, inputOnly, from)
            assertEquals(name, 1f, door.gain())
        }
        full("the pass is late", Door(at60(0), warm = 5000))
        full("the effect fails", Door(at60(0), error = "gpu"))
        full("input only", Door({ 0 }), effect = false, inputOnly = true)
        full("reduced motion, a TV's loader", Door(at60(0)), effect = false, from = 0f)
        full("the pictures stop inside", Door(at60(0, to = 300)))
        full("one picture and no more, 10 s", Door(at60(0, to = 1), source = LaunchSource.CONSOLE))
        full("a quiet return", Door(at60(200), quiet = true), effect = false)
    }

    @Test fun aStreamThatEndsIsNotHeardAnyMore() {
        val door = Door(at60(9_000), end = 500).also { it.run() }
        assertEquals(0f, door.gain())
    }

    @Test fun theLineFillsWithTheOpeningAndTheFlightNeverJumps() {
        assertEquals(.92f, HyperspaceTimeline.line(.92f, 0f), 0f)
        assertEquals(1f, HyperspaceTimeline.line(.3f, HyperspaceConfig.LINE_FULL_AT), 1e-6f)
        assertTrue("full before it has faded", HyperspaceConfig.LINE_FULL_AT < HyperspaceConfig.INFO_FADE_END)
        for (left in listOf(.3f, .92f)) {
            LaunchHandoff.reset()
            val run = TunnelRun(0f, 0f)
            val dt = 1f / 60
            var before = 0f
            var speed = 0f
            for (i in 0..600) {
                val opening = ((i - 300) * dt * 1000 / HyperspaceConfig.OPENING_MS).coerceIn(0f, 1f)
                val frame = run.step(i * dt, HyperspaceTimeline.line(left, opening), opening)
                val travel = frame.travel + HyperspaceTravel.exit(frame.progress, frame.opening)
                val now = (travel - before) / dt
                if (i > 1 && opening < 1f) {
                    assertTrue("$left at $opening: stands or turns back", now > .8f)
                    assertTrue("$left at $opening: jumps from $speed to $now", kotlin.math.abs(now - speed) < .3f)
                }
                before = travel
                speed = now
            }
            LaunchHandoff.reset()
        }
    }
}
