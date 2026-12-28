package com.limelight.shell.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

/** Which tunnel a start gets, and that both of its windows fly through the same one without a jump. */
@RunWith(RobolectricTestRunner::class)
class LaunchTunnelTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before fun clean() { context.getSharedPreferences("launch_tunnel", Context.MODE_PRIVATE).edit().clear().commit(); LaunchHandoff.reset() }
    @After fun done() = LaunchHandoff.reset()

    @Test fun allSixComeAndNeverTheSameTwiceInARow() {
        val random = Random(7)
        // Nothing but the record on the device stands between two takes: a restart changes nothing
        val taken = List(400) { LaunchTunnels.take(context, random) }
        assertEquals(LaunchTunnel.entries.toSet(), taken.toSet())
        assertTrue(taken.zipWithNext().none { (a, b) -> a == b })
    }

    @Test fun theOneMadeReadyIsTheOneThatComes() {
        repeat(50) {
            val next = LaunchTunnels.next(context)
            assertEquals(next, LaunchTunnels.next(context))
            assertEquals(next, LaunchTunnels.take(context))
            assertNotEquals(next, LaunchTunnels.next(context))
        }
    }

    @Test fun anUnknownNameOfAnotherVersionIsNoTunnel() {
        context.getSharedPreferences("launch_tunnel", Context.MODE_PRIVATE).edit().putString("last", "WORMHOLE").putString("next", "WORMHOLE").commit()
        assertTrue(LaunchTunnels.take(context) in LaunchTunnel.entries)
    }

    @Test fun bothWindowsOfAStartHaveTheSameTunnelAndTheNextStartAnother() {
        val shell = LaunchHandoff.drawTunnel(context)
        assertSame("the stream's window", shell, LaunchHandoff.tunnel(context))
        // Cancelled before the stream's window came: nothing reset it
        val again = LaunchHandoff.drawTunnel(context)
        assertNotEquals(shell, again)
        LaunchHandoff.reset()
        assertNotEquals("a start without the shell", again, LaunchHandoff.tunnel(context))
    }

    @Test fun theStreamsWindowFliesOnWhereTheShellsLeft() {
        val shell = TunnelRun(0f, 0f)
        var last = shell.step(0f, 0f, 0f)
        for (i in 1..60) last = shell.step(i / 60f, .3f, 0f)
        val stream = TunnelRun(LaunchHandoff.travel, LaunchHandoff.speedProgress)
        val first = stream.step(1f, .3f, 0f)
        assertEquals(last.travel, first.travel, 0f)
        assertEquals(last.progress, first.progress, 0f)
        val step = stream.step(61f / 60f, .3f, 0f).travel - first.travel
        assertEquals("the same pace", HyperspaceTravel.speed(first.progress) / 60f, step, .002f)
    }

    @Test fun theTravelGoesOnWithoutAJumpWhenTheExitBegins() {
        val run = TunnelRun(0f, 1f)
        var time = 0f
        var before = run.step(time, 1f, 0f)
        repeat(30) { time += 1f / 60; before = run.step(time, 1f, 0f) }
        fun travel(frame: TunnelFrame) = frame.travel + HyperspaceTravel.exit(frame.progress, frame.opening)
        val pace = HyperspaceTravel.speed(1f) / 60f
        var last = travel(before)
        for (i in 1..132) {
            time += 1f / 60
            val now = travel(run.step(time, 1f, i / 132f))
            val step = now - last
            assertTrue("$i: $step", step >= pace * .99f && step < pace * 4f)
            if (i == 1) assertEquals("the exit begins at the tunnel's own speed", pace, step, pace * .1f)
            last = now
        }
        assertEquals(0f, HyperspaceTravel.exit(1f, 0f), 0f)
    }
}
