package com.limelight.shell

import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.zoomed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * The stream menu's Overlay page (owner, 2026-12-19): its rows switch the statistics through the one cycle every host has
 * (Full → Compact → Off), and its Size row draws the overlay 80–120 % on a zoomed stage.
 */
class StatsOverlayPageTest {
    private enum class State(val on: Boolean, val compact: Boolean) { OFF(false, false), OFF_AFTER_COMPACT(false, true), FULL(true, false), COMPACT(true, true) }

    /** A host whose statistics follow the cycle exactly as DelosStreamActivity.toggleHUD does; counts the presses. */
    private class CyclingHost(var on: Boolean, var compact: Boolean) {
        var presses = 0
        val host: StreamMenuHost = Proxy.newProxyInstance(StreamMenuHost::class.java.classLoader, arrayOf(StreamMenuHost::class.java)) { _, method, _ ->
            when (method.name) {
                "getOverlayOn" -> on
                "getOverlayCompact" -> compact
                "toggleOverlay" -> {
                    presses++
                    if (!on) { on = true; compact = false } else if (!compact) compact = true else on = false
                    null
                }
                else -> error("Not used: ${method.name}")
            }
        } as StreamMenuHost
    }

    @Test
    fun everyRowChoiceReachesItsStateFromEveryStateInAtMostTwoPresses() {
        val targets = listOf(false to false, true to false, true to true)
        for (from in State.entries) for ((wantOn, wantCompact) in targets) {
            val stats = CyclingHost(from.on, from.compact)
            stats.host.setOverlay(wantOn, wantCompact)
            assertEquals("$from → $wantOn/$wantCompact", wantOn, stats.on)
            if (wantOn) assertEquals("$from → compact $wantCompact", wantCompact, stats.compact)
            assertEquals("$from presses", overlayPresses(from.on, from.compact, wantOn, wantCompact), stats.presses)
            assertEquals(true, stats.presses <= 2)
        }
    }

    @Test
    fun choosingTheStateItAlreadyHasPressesNothing() {
        assertEquals(0, overlayPresses(on = true, compact = true, wantOn = true, wantCompact = true))
        assertEquals(0, overlayPresses(on = true, compact = false, wantOn = true, wantCompact = false))
        // Off is one state whatever Compact was before
        assertEquals(0, overlayPresses(on = false, compact = true, wantOn = false, wantCompact = false))
        // Compact back on from Off goes through Full
        assertEquals(2, overlayPresses(on = false, compact = true, wantOn = true, wantCompact = true))
    }

    @Test
    fun aStoredSizeIsKeptInsideTheSlidersRangeOnItsSteps() {
        assertEquals(100, StatsSize.clamp(StatsSize.DEFAULT))
        assertEquals(80, StatsSize.clamp(0))
        assertEquals(120, StatsSize.clamp(500))
        assertEquals(80, StatsSize.clamp(82))
        assertEquals(85, StatsSize.clamp(83))
        assertEquals(115, StatsSize.clamp(117))
        assertEquals(120, StatsSize.clamp(118))
        for (step in StatsSize.MIN..StatsSize.MAX step StatsSize.STEP) assertEquals(step, StatsSize.clamp(step))
        assertEquals(1.2f, StatsSize.scale(120), 0f)
        assertEquals(.8f, StatsSize.scale(60), 0f)
    }

    @Test
    fun aZoomedStageDrawsLargerAndStillFillsTheWindow() {
        val stage = StageMetrics(dpPerPx = .5f, stageWidth = 1920f, stageHeight = 1080f, safe = StageInsets(top = 60f, left = 30f))
        val big = stage.zoomed(1.2f)
        // One stage pixel is 1.2 times as many dp: the overlay grows
        assertEquals(.6f, big.dpPerPx, 1e-6f)
        // The window is as large as before, and the cutout keeps its physical size
        assertEquals(stage.stageWidth * stage.dpPerPx, big.stageWidth * big.dpPerPx, .01f)
        assertEquals(stage.stageHeight * stage.dpPerPx, big.stageHeight * big.dpPerPx, .01f)
        assertEquals(stage.safe.top * stage.dpPerPx, big.safe.top * big.dpPerPx, .01f)
        assertEquals(stage.safe.left * stage.dpPerPx, big.safe.left * big.dpPerPx, .01f)
        assertSame(stage, stage.zoomed(1f))
    }
}
