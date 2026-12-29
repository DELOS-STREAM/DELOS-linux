package com.limelight.shell.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Two starts in a row that gave up their tunnel make the device calm at once, one alone does not. */
@RunWith(RobolectricTestRunner::class)
class CalmTunnelTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var budget = TunnelBudget()
    private var now = 1_000_000_000L

    @Before fun clean() { CalmTunnel.forget(context); LaunchHandoff.reset() }
    @After fun done() = clean()

    /** One window's flight at [ms] a frame on 60 Hz, told as the scene is told. */
    private fun fly(ms: Int, seconds: Int) {
        budget.begin()
        val end = now + seconds * 1_000_000_000L
        while (now < end && !budget.calm) {
            budget.frame(now, behind = ms > 17)
            now += maxOf(ms, 17) * 1_000_000L
        }
        if (budget.held) CalmTunnel.held(context)
        if (budget.calm) {
            CalmTunnel.gaveUp(context)
            LaunchHandoff.calm = true
        }
    }

    /** A whole start; whether it was calm from its first frame on. */
    private fun start(ms: Int, seconds: Int = 8): Boolean {
        LaunchHandoff.drawTunnel(context)
        return CalmTunnel.shown(context).also { if (!it) fly(ms, seconds) }
    }

    /** What is not on the device is gone. */
    private fun newProcess() { budget = TunnelBudget(); LaunchHandoff.reset() }

    /** Each story in one process, and with a new one before every start. */
    private fun both(story: (between: () -> Unit) -> Unit) = listOf({ }, ::newProcess).forEach {
        clean()
        budget = TunnelBudget()
        story(it)
    }

    @Test fun onceSlowThenFineKeepsTheTunnels() = both { between ->
        assertFalse(start(SLOW)); between()
        assertFalse("tried again", start(FINE)); between()
        assertFalse(start(SLOW)); between()
        assertFalse("the count began anew", start(SLOW))
    }

    @Test fun twiceSlowIsCalmAtOnce() = both { between ->
        assertFalse(start(SLOW)); between()
        assertFalse(CalmTunnel.kept(context))
        assertFalse(start(SLOW)); between()
        assertTrue(CalmTunnel.kept(context))
        repeat(3) { assertTrue(start(SLOW)); between() }
    }

    @Test fun aStartTooShortToBeJudgedChangesNothing() = both { between ->
        assertFalse(start(SLOW)); between()
        assertFalse(start(FINE, seconds = 1)); between()
        assertFalse(start(SLOW)); between()
        assertTrue(start(SLOW))
    }

    @Test fun theStreamsWindowShowsWhatTheShellsEndedWith() {
        start(SLOW)
        assertTrue(CalmTunnel.shown(context))
    }

    /** A device that gets hot on the way: the shell's window holds the pace, the stream's does not. */
    @Test fun theTwoWindowsOfAStartAreOneStart() {
        fun start() { start(FINE); fly(SLOW, seconds = 8) }
        start()
        assertFalse(CalmTunnel.kept(context))
        // Told late, by the window that is gone
        CalmTunnel.held(context)
        start()
        assertTrue(CalmTunnel.kept(context))
    }

    @Test fun bothWindowsGivingUpCountOnce() {
        start(SLOW)
        CalmTunnel.gaveUp(context)
        assertFalse(CalmTunnel.kept(context))
    }

    @Test fun anUpdateOfTheAppAsksAgain() {
        val installed = shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).apply { lastUpdateTime = 1_000L }
        repeat(2) { start(SLOW) }
        assertTrue(CalmTunnel.kept(context))
        installed.lastUpdateTime = 2_000L
        assertFalse(start(SLOW))
        assertFalse("a slow start of the old version does not count", CalmTunnel.kept(context))
    }

    private companion object {
        const val SLOW = 187
        const val FINE = 6
    }
}
