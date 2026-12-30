package com.limelight.shell.ui

import android.content.Context
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import org.robolectric.annotation.Config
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

    @Config(sdk = [33])
    @Test fun aStartInTheCalmSceneShowsAndSoundsFromTheOpeningsStart() {
        LaunchHandoff.drawTunnel(context)
        assertEquals(HyperspaceConfig.OPENS_AT, launchPictureFrom(tunnel = true), 0f)
        LaunchHandoff.calm = true
        LaunchHandoff.tunnel(context)
        assertEquals("also in the stream's window", 0f, launchPictureFrom(tunnel = true), 0f)
        LaunchHandoff.drawTunnel(context)
        assertEquals("the next start is judged anew", HyperspaceConfig.OPENS_AT, launchPictureFrom(tunnel = true), 0f)
    }

    @Config(sdk = [33])
    @Test fun aCalmSceneThatStandsInForALateOrFailedTunnelSoundsFromTheStart() {
        LaunchHandoff.drawTunnel(context)
        LaunchHandoff.standsIn(0f, tunnelSeen = false)
        assertEquals("not opening yet: the tunnel may still come", HyperspaceConfig.OPENS_AT, launchPictureFrom(tunnel = true), 0f)
        LaunchHandoff.standsIn(.01f, tunnelSeen = true)
        assertEquals(HyperspaceConfig.OPENS_AT, launchPictureFrom(tunnel = true), 0f)
        LaunchHandoff.standsIn(.01f, tunnelSeen = false)
        assertEquals(0f, launchPictureFrom(tunnel = true), 0f)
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
        val frames = HyperspaceConfig.OPENING_MS * 60 / 1000
        for (i in 1..frames) {
            time += 1f / 60
            val now = travel(run.step(time, 1f, i / frames.toFloat()))
            val step = now - last
            assertTrue("$i: $step", step >= pace * .99f && step < pace * 4f)
            if (i == 1) assertEquals("the exit begins at the tunnel's own speed", pace, step, pace * .1f)
            last = now
        }
        assertEquals(0f, HyperspaceTravel.exit(1f, 0f), 0f)
    }

    @Test fun theTunnelStepsBackWhereTheInformationIs() {
        assertEquals("not measured yet", TunnelText.Usual, TunnelText.of(Rect.Zero, 1920f, 1080f))
        val phone = TunnelText.of(Rect(328f, 260f, 628f, 370f), 956f, 440f)
        assertEquals(0f, phone.x, 1e-4f)
        assertEquals("as wide as the widest line", 150f / 440 + .015f, phone.halfWidth, 1e-4f)
        assertEquals("a short one", .2f, TunnelText.of(Rect(450f, 260f, 506f, 370f), 956f, 440f).halfWidth, 1e-4f)
        assertEquals(315f / 440 - .5f, phone.y, 1e-4f)
        assertEquals(55f / 440 + .015f, phone.halfHeight, 1e-4f)
    }

    private val blocks = listOf(TunnelText.Usual, TunnelText(0f, .3f, .2f, .09f), TunnelText(0f, .28f, .48f, .16f), TunnelText(.1f, .3f, .36f, .2f))

    @Test fun theLinesLieWhereTheTunnelStepsBackWholly() {
        for (text in blocks) for (sx in listOf(-1f, -.5f, 0f, 1f)) for (sy in listOf(0f, .5f, .8f))
            assertEquals("$text", 1f, text.behind(text.x + sx * text.halfWidth, text.y + sy * text.halfHeight), 1e-3f)
    }

    /** One line of title leaves the hole alone (its rim lies .11 from the middle); two lines leave its middle alone. */
    @Test fun theTunnelsHoleStaysOutOfIt() {
        for (px in listOf(-.1f, 0f, .1f)) assertEquals(0f, TunnelText(0f, .312f, .34f, .11f).behind(px, .11f), 1e-3f)
        for (px in listOf(-.1f, 0f, .1f)) assertEquals(0f, TunnelText(0f, .274f, .43f, .148f).behind(px, .04f), 1e-3f)
    }

    /** On every upright line from the text's ends to the picture's border the whole change takes .18 of the height, or bright walls end in a level line. */
    @Test fun besideTheTextTheShadeFallsSlowly() {
        for (text in blocks) for (i in 0..15) {
            val px = text.x + text.halfWidth + i * .02f
            val column = (0..500).map { text.behind(px, text.y - it * .001f) }
            val whole = column.max()
            if (whole < .01f) continue
            val height = (column.indexOfFirst { it <= .01f * whole } - column.indexOfLast { it >= .99f * whole }) * .001f
            assertTrue("$text, $i: $height", height >= .18f)
        }
    }

    /** Out from the middle in every direction: it only falls, ends at exactly nothing inside its bounds, and has no corner where an edge would show. */
    @Test fun theShadeEndsAtNothingWithoutAnEdge() {
        val step = .001f
        for (text in blocks) for (degrees in 0 until 360 step 5) {
            val dx = kotlin.math.cos(Math.toRadians(degrees.toDouble())).toFloat() * step
            val dy = kotlin.math.sin(Math.toRadians(degrees.toDouble())).toFloat() * step
            val values = (0..1400).map { text.behind(text.x + it * dx, text.y + it * dy) }
            val at = "$text, $degrees"
            assertEquals(at, 1f, values.first(), 0f)
            assertEquals("$at: exactly nothing at the bounds", 0f, values.last(), 0f)
            val slopes = values.zipWithNext { a, b -> b - a }
            assertTrue("$at: never back up", slopes.all { it <= 1e-5f })
            assertTrue("$at: no steep rim", slopes.all { it > -.02f })
            // A bend in the slope is what the eye takes for a line: none at the two ends either
            assertTrue("$at: no bend", slopes.zipWithNext { a, b -> kotlin.math.abs(b - a) }.all { it < 6e-4f })
            val end = values.indexOfFirst { it == 0f }
            assertTrue("$at: it ends softly", values[end - 5] < .001f)
        }
    }

    @Test fun theBrightestSceneAndItsParticlesLeaveTheDimmestLineReadable() {
        for (side in com.limelight.shell.side.PlatformSide.entries) {
            val ink = side.passageColors(com.limelight.shell.settings.Appearance(), null, tunnel = true).text2
            // A white scene ends at the ceiling at most; the particles then add their share of white
            val shown = Math.pow(TunnelText.ceiling(ink).toDouble(), 1 / 2.2) + .026
            assertTrue("$side", (ink.luminance() + .05) / (Math.pow(shown, 2.2) + .05) >= TunnelText.CONTRAST - .01)
        }
        assertTrue("never quite black", TunnelText.ceiling(Color(0xFF202020)) > 0f)
    }

    /** A line that grows the block moves the place softly, never in one step, and the stream's window goes on from where the shell's was. */
    @Test fun thePlaceFollowsTheInformationSoftly() {
        val first = TunnelText(0f, .3f, .46f, .1f)
        val second = TunnelText(0f, .2f, .46f, .2f)
        val shell = TunnelRun(0f, 0f)
        assertEquals(TunnelText.Usual, shell.step(0f, 0f, 0f).text)
        assertEquals("the first measure counts at once", first, shell.step(.01f, 0f, 0f, first).text)
        val next = shell.step(.01f + 1f / 60, 0f, 0f, second).text
        assertTrue("$next", next.y < .3f && next.y > .28f)
        assertEquals(next, TunnelRun(0f, 0f).step(1f, 0f, 0f).text)
        for (i in 2..90) shell.step(.01f + i / 60f, 0f, 0f, second)
        assertEquals(.2f, shell.step(1.6f, 0f, 0f, second).text.y, .001f)
    }
}
