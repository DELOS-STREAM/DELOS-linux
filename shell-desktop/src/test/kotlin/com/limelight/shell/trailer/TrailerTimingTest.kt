package com.limelight.shell.trailer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrailerTimingTest {
    private val ms = 1_000_000L

    @Test
    fun `the clock stands while paused and runs on from where it stood`() {
        val clock = TrailerClock()
        assertEquals(0L, clock.positionUs(5 * ms))
        clock.start(10 * ms)
        assertEquals(500_000L, clock.positionUs(510 * ms))
        clock.stop(510 * ms)
        assertEquals(500_000L, clock.positionUs(2_000 * ms))
        clock.start(2_000 * ms)
        assertEquals(600_000L, clock.positionUs(2_100 * ms))
    }

    @Test
    fun `the clock takes over the sound's time only when it has drifted further than lip sync allows`() {
        val clock = TrailerClock()
        clock.start(0)
        clock.follow(1_030_000L, 1_000 * ms)
        assertEquals(1_000_000L, clock.positionUs(1_000 * ms))
        clock.follow(1_100_000L, 1_000 * ms)
        assertEquals(1_100_000L, clock.positionUs(1_000 * ms))
    }

    @Test
    fun `a paused clock does not follow the sound`() {
        val clock = TrailerClock()
        clock.follow(5_000_000L, 0)
        assertEquals(0L, clock.positionUs(0))
    }

    @Test
    fun `a seek moves the clock, running or not`() {
        val clock = TrailerClock()
        clock.reset(30_000_000L, 0)
        assertEquals(30_000_000L, clock.positionUs(100 * ms))
        clock.start(100 * ms)
        clock.reset(10_000_000L, 200 * ms)
        assertEquals(10_050_000L, clock.positionUs(250 * ms))
    }

    @Test
    fun `the trailer starts with two and a half seconds ahead and plays on after running dry with five`() {
        assertFalse(TrailerLoad.canPlay(bufferedUs = 2_400_000L, positionUs = 0L, loaded = false, rebuffering = false))
        assertTrue(TrailerLoad.canPlay(bufferedUs = 12_500_000L, positionUs = 10_000_000L, loaded = false, rebuffering = false))
        assertFalse(TrailerLoad.canPlay(bufferedUs = 14_000_000L, positionUs = 10_000_000L, loaded = false, rebuffering = true))
        assertTrue(TrailerLoad.canPlay(bufferedUs = 15_000_000L, positionUs = 10_000_000L, loaded = false, rebuffering = true))
        assertTrue(TrailerLoad.canPlay(bufferedUs = 10_100_000L, positionUs = 10_000_000L, loaded = true, rebuffering = true))
    }

    @Test
    fun `the demuxer reads ahead up to fifty seconds`() {
        assertTrue(TrailerLoad.shouldLoad(bufferedUs = 59_000_000L, positionUs = 10_000_000L))
        assertFalse(TrailerLoad.shouldLoad(bufferedUs = 60_000_000L, positionUs = 10_000_000L))
    }

    @Test
    fun `a block of sound reaching across the seek's target loses only what lies before it`() {
        assertEquals(0, TrailerLoad.framesBefore(ptsUs = 2_000_000L, fromUs = 1_000_000L, rate = 48_000))
        assertEquals(480, TrailerLoad.framesBefore(ptsUs = 990_000L, fromUs = 1_000_000L, rate = 48_000))
    }
}
