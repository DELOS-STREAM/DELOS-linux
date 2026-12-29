package com.limelight.binding.video

import com.limelight.binding.video.LaunchFlow.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a stream that starts really runs: the starts measured on the owner's devices, and the others there are (owner, 2026-12-29). */
class LaunchFlowTest {
    /** Asks as the loader does until [until]; when the tunnel may open, in ms, or null. */
    private fun opens(until: Long = 20_000, state: State = State.RUNNING, video: (Long) -> LaunchVideo): Long? {
        val flow = LaunchFlow()
        for (now in 0..until step 8) if (flow.at(now, video(now)) >= state) return now
        return null
    }

    private fun shown(times: List<Long>, now: Long) = times.count { it <= now }

    /** Pictures at [fps] from [from] until [to]. */
    private fun run(from: Long, fps: Int, to: Long = 20_000) = generateSequence(0) { it + 1 }.map { from + it * 1000L / fps }.takeWhile { it < to }.toList()

    private fun pc(times: List<Long>, restart: LongRange = LongRange.EMPTY, awaitsHdr: (Long) -> Boolean = { false }) = opens { now ->
        shown(times, now).let { LaunchVideo(it > 0, it, starts = if (restart.isEmpty() || now <= restart.last) 1 else 2, restarting = now in restart, awaitsHdr = awaitsHdr(now)) }
    }

    private fun playStation(times: List<Long>) = opens { now -> shown(times, now).let { LaunchVideo(it > 0, it, LaunchSource.CONSOLE) } }

    /** An XBOX asked for 1080p that sends [first] lines and 1080 from [change] on. */
    private fun xbox(times: List<Long>, first: Int = 1080, change: Long = 0, state: State = State.RUNNING) = opens(state = state) { now ->
        val lines = if (now < change) first else 1080
        val count = shown(times, now)
        LaunchVideo(count > 0, count, LaunchSource.XBOX, lines * 16 / 9, lines, 1920, 1080, starts = if (now < change) 1 else 2)
    }

    private fun assertWithin(expected: LongRange, at: Long?) = assertTrue("$at is not in $expected", at != null && at in expected)

    @Test fun anXboxOpensOnThePicturesAfterItsRestart() {
        // 4/0/0/31: 2560 x 1440, nothing for three seconds, then 1920 x 1080
        assertWithin(3500L..3780L, xbox(run(0, 60, to = 65) + run(3500, 60), first = 1440, change = 3480))
        // 1/0/0/45 and 1/0/0/32: the one picture is lost, or shown and stands
        assertWithin(3250L..3530L, xbox(run(3250, 60)))
        assertWithin(3250L..3530L, xbox(listOf(0L) + run(3250, 60)))
        assertWithin(3470L..3750L, xbox(listOf(0L) + run(3470, 60)))
    }

    @Test fun anXboxThatRunsAtOnceWaitsAQuarterOfASecond() {
        assertWithin(250L..280L, xbox(run(0, 60)))
        assertWithin(250L..300L, xbox(run(0, 30)))
        // The size asked for came after 180 ms, without a gap
        assertWithin(430L..460L, xbox(run(0, 60), first = 1440, change = 180))
    }

    @Test fun anXboxThatKeepsItsOwnSizeIsWaitedForASecond() {
        assertWithin(1000L..1040L, xbox(run(0, 60), first = 1440, change = Long.MAX_VALUE))
    }

    @Test fun aBadNetworkOpensOnAFreshPictureAfterTheBound() {
        // A picture every 200 ms: never two without a gap
        assertWithin(4000L..4020L, xbox(run(0, 5)))
        assertWithin(1600L..1620L, playStation(run(0, 5)))
        // Nothing fresh at the bound: the next one opens it
        assertWithin(4700L..4710L, xbox(listOf(0L, 700, 1500, 4700, 5600)))
    }

    @Test fun theEffectTakesAnXboxOverOnlyOnceItRuns() {
        val times = run(0, 60, to = 65) + run(3500, 60)
        assertEquals(xbox(times, 1440, 3480), xbox(times, 1440, 3480, State.STEADY))
    }

    @Test fun aPcOpensWithItsThirdPictureOrATenthOfASecondLater() {
        assertWithin(16L..24L, pc(run(0, 120)))
        assertWithin(33L..40L, pc(run(0, 60)))
        assertWithin(66L..72L, pc(run(0, 30)))
        assertWithin(100L..104L, pc(listOf(0L)))
    }

    @Test fun aPlayStationOpensWithItsThirdPictureInARow() {
        assertWithin(33L..40L, playStation(run(0, 60)))
        assertWithin(66L..72L, playStation(run(0, 30)))
        // Paused in the middle
        assertWithin(700L..740L, playStation(listOf(0L, 16) + run(700, 60)))
    }

    @Test fun anHdrPcWaitsForTheRestartItsMetadataCauses() {
        // As on the Odin: set up, and started again 0.4 s later, the next picture 0.1 s after that
        val times = run(0, 60, to = 390) + run(500, 60)
        assertWithin(533L..550L, pc(times, restart = 390L..440L, awaitsHdr = { it < 390 }))
        // The host tells it before the first picture, or never
        assertWithin(33L..40L, pc(run(0, 60)))
        assertWithin(500L..508L, pc(run(0, 60), awaitsHdr = { true }))
    }

    /** The metadata came after the only picture: the restart waits for a next one, which a still desktop does not send. */
    @Test fun aStillHdrDesktopIsNotWaitedForUntilTheLastBound() {
        assertWithin(1500L..1508L, pc(listOf(0L), restart = 40L..20_000L, awaitsHdr = { it < 40 }))
        // It is asked for late: first it may happen
        assertWithin(1896L..1908L, opens { now -> LaunchVideo(true, 1, starts = if (now < 200) 1 else 2, restarting = now < 200 || now >= 1400) })
        // A console's pictures come: nothing is opened on the old decoder
        assertEquals(LaunchFlow.LAST_MS, opens { LaunchVideo(true, 1, LaunchSource.CONSOLE, starts = 1, restarting = true) })
    }

    @Test fun aDecoderThatIsAboutToStartAgainCountsNothing() {
        val at = opens { now -> LaunchVideo(true, shown(run(0, 60), now), starts = if (now < 300) 1 else 2, restarting = now < 300) }
        assertWithin(300L..350L, at)
    }

    @Test fun withoutAPictureNothingOpens() {
        assertNull(pc(emptyList()))
        assertNull(playStation(emptyList()))
        assertNull(xbox(emptyList()))
    }

    @Test fun aPictureThatNeverComesAgainDoesNotKeepTheTunnelForEver() {
        assertEquals(LaunchFlow.LAST_MS, xbox(listOf(0L)))
        assertEquals(LaunchFlow.LAST_MS, playStation(listOf(0L)))
    }

    @Test fun aCountReadInTheMiddleOfAChangeIsNoGap() {
        // The two halves of the decoder's count: read once with a second too many
        val at = opens { now -> shown(run(0, 60), now).let { LaunchVideo(it > 0, if (now == 96L) it + 60 else it, LaunchSource.XBOX) } }
        assertWithin(250L..280L, at)
    }
}
