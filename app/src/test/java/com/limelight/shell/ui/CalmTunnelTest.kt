package com.limelight.shell.ui

import android.content.Context
import android.os.PowerManager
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
    private var pixels = PANEL
    private var clock = 1_800_000_000_000L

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
        if (budget.held) CalmTunnel.held(context, pixels)
        if (budget.calm) {
            CalmTunnel.gaveUp(context, pixels, clock)
            LaunchHandoff.calm = true
        }
    }

    /** A whole start; whether it was calm from its first frame on. */
    private fun start(ms: Int, seconds: Int = 8): Boolean {
        LaunchHandoff.drawTunnel(context)
        return CalmTunnel.shown(context, pixels, clock).also { if (!it) fly(ms, seconds) }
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
        assertFalse(CalmTunnel.kept(context, pixels, clock))
        assertFalse(start(SLOW)); between()
        assertTrue(CalmTunnel.kept(context, pixels, clock))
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
        assertTrue(CalmTunnel.shown(context, pixels, clock))
    }

    /** The start proved the device fast: what is slow later in the same long wait is the first slow one, not the second. */
    @Test fun aStartThatHeldThePaceBeginsTheCountAnew() {
        start(SLOW)
        start(FINE)
        fly(SLOW, seconds = 8)
        assertFalse(CalmTunnel.kept(context, pixels, clock))
        // Told late, by the window that is gone
        CalmTunnel.held(context, pixels)
        start(SLOW)
        assertTrue("two in a row", CalmTunnel.kept(context, pixels, clock))
    }

    /** A weak device sees one try every three days, a fast one has its tunnels back with it. */
    @Test fun afterThreeDaysOneStartTriesAgain() = both { between ->
        repeat(2) { start(SLOW); between() }
        clock += 3 * DAY - 1
        assertTrue(start(SLOW)); between()
        clock += 1
        assertFalse(start(SLOW)); between()
        assertTrue("one slow start is enough then", start(SLOW)); between()
        clock += 3 * DAY
        assertFalse(start(FINE)); between()
        assertFalse(start(SLOW)); between()
        assertFalse("the count began anew", CalmTunnel.kept(context, pixels, clock))
    }

    /** A weak device's one try in three days counts as done, whatever kept it from being judged. */
    @Test fun aTryThatWasNotJudgedIsNotRepeatedAtEveryStart() = both { between ->
        val power = shadowOf(context.getSystemService(PowerManager::class.java))
        repeat(2) { start(SLOW); between() }
        clock += 3 * DAY
        assertFalse(start(SLOW, seconds = 1)); between()
        assertTrue("too short", start(SLOW)); between()
        clock += 3 * DAY
        power.setIsPowerSaveMode(true)
        assertFalse(start(SLOW)); between()
        assertTrue("saved power", start(SLOW)); between()
        power.setIsPowerSaveMode(false)
        clock += 3 * DAY
        assertFalse("and it has its next one", start(FINE)); between()
        assertFalse(start(SLOW)); between()
        assertFalse(CalmTunnel.kept(context, pixels, clock))
    }

    @Test fun aClockSetBackDoesNotKeepItCalm() {
        repeat(2) { start(SLOW) }
        clock -= 400 * DAY
        assertFalse(start(FINE))
    }

    @Test fun aLargeDisplaySaysNothingAboutTheDevicesOwn() = both { between ->
        pixels = 4 * PANEL
        repeat(2) { start(SLOW); between() }
        assertTrue(CalmTunnel.kept(context, pixels, clock))
        pixels = PANEL
        assertFalse(CalmTunnel.kept(context, pixels, clock))
        assertFalse(start(FINE)); between()
        pixels = 4 * PANEL
        assertTrue("held on the panel, not here", start(SLOW))
        pixels = PANEL
    }

    @Test fun aHotDeviceOrOneThatSavesPowerIsNotCounted() {
        val power = shadowOf(context.getSystemService(PowerManager::class.java))
        power.setIsPowerSaveMode(true)
        repeat(3) { assertFalse(start(SLOW)) }
        power.setIsPowerSaveMode(false)
        power.setCurrentThermalStatus(PowerManager.THERMAL_STATUS_SEVERE)
        repeat(3) { assertFalse(start(SLOW)) }
        power.setCurrentThermalStatus(PowerManager.THERMAL_STATUS_MODERATE)
        repeat(2) { assertFalse(start(SLOW)) }
        assertTrue(CalmTunnel.kept(context, pixels, clock))
    }

    @Test fun bothWindowsGivingUpCountOnce() {
        start(SLOW)
        CalmTunnel.gaveUp(context, pixels, clock)
        assertFalse(CalmTunnel.kept(context, pixels, clock))
    }

    @Test fun anUpdateOfTheAppAsksAgain() {
        val installed = shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).apply { lastUpdateTime = 1_000L }
        repeat(2) { start(SLOW) }
        assertTrue(CalmTunnel.kept(context, pixels, clock))
        installed.lastUpdateTime = 2_000L
        assertFalse(start(SLOW))
        assertFalse("a slow start of the old version does not count", CalmTunnel.kept(context, pixels, clock))
    }

    private companion object {
        const val SLOW = 187
        const val FINE = 6
        const val PANEL = 1920 * 1080
        const val DAY = 24 * 3_600_000L
    }
}
