package com.limelight.shell.ui

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** Smooth wheel scrolling on Android and the desktop ([WheelSpring], [WheelBoost]); a port of DelosKit `Tests/DelosUITests/WheelSpringTests.swift`. */
class WheelSpringTest {
    private fun run(spring: WheelSpring, limit: Double, frames: Int = 600): List<Double> {
        val positions = ArrayList<Double>()
        for (i in 0 until frames) {
            val settled = spring.step(1.0 / 120, limit)
            positions += spring.position
            if (settled) break
        }
        return positions
    }

    @Test
    fun `a notch glides one wheel line and settles exactly there`() {
        val spring = WheelSpring(100.0)
        spring.add(1.0, 1000.0)
        val path = run(spring, 1000.0)
        assertTrue("first frame ${path.first()}", path.first() > 100 && path.first() < 100 + Motion.WHEEL_LINE / 2)
        assertEquals(100 + Motion.WHEEL_LINE, spring.position, 0.0)
        assertTrue("settled in ${path.size} frames", path.size > 10)
    }

    @Test
    fun `fast notches add up and run faster`() {
        val one = WheelSpring(0.0)
        val three = WheelSpring(0.0)
        one.add(1.0, 1000.0)
        repeat(3) { three.add(1.0, 1000.0) }
        one.step(1.0 / 60, 1000.0)
        three.step(1.0 / 60, 1000.0)
        assertTrue(three.velocity > 2.9 * one.velocity)
        run(three, 1000.0)
        assertEquals(3 * Motion.WHEEL_LINE, three.position, 0.0)
    }

    @Test
    fun `it stops at the content's ends`() {
        val spring = WheelSpring(10.0)
        spring.add(-5.0, 1000.0)
        assertEquals(0.0, spring.target, 0.0)
        assertTrue(run(spring, 1000.0).all { it >= 0 })
        val end = WheelSpring(990.0)
        end.add(5.0, 1000.0)
        assertEquals(1000.0, end.target, 0.0)
        assertTrue(run(end, 1000.0).all { it <= 1000 })
    }

    @Test
    fun `a fast spin accelerates and a pause or a turn starts again`() {
        val boost = WheelBoost()
        assertEquals(1.0, boost.notch(1.0, 0.0), 0.0)
        // Notches 30 ms apart (33 lines a second) grow evenly, no jump
        val brisk = (1..20).map { boost.notch(1.0, it * .03) }
        assertTrue("first ${brisk[0]}", brisk[0] < 1.5)
        assertTrue("even growth $brisk", brisk.zipWithNext().all { (a, b) -> b >= a && b - a < .6 })
        assertTrue("brisk ${brisk.last()}", brisk.last() > 2.5 && brisk.last() < Motion.WHEEL_BOOST_MAX)
        // A fast spin (15 ms apart) reaches the most
        val fast = (1..20).map { boost.notch(1.0, .6 + it * .015) }
        assertEquals(Motion.WHEEL_BOOST_MAX, fast.last(), 0.0)
        // A turn of direction is a fine step again
        assertEquals(1.0, boost.notch(-1.0, .93), 0.0)
        boost.notch(-1.0, .96)
        // A pause starts again at one
        assertEquals(1.0, boost.notch(-1.0, 2.0), 0.0)
    }

    @Test
    fun `a slow roll stays plain and a driver's split notches do not run away`() {
        val slow = WheelBoost()
        // A notch every 120 ms (8 lines a second): plain notches
        assertTrue((0..6).map { slow.notch(1.0, it * .12) }.all { it == 1.0 })
        // A smooth-scrolling driver: the same 8 lines a second in tenths of a notch 12 ms apart is no faster
        val split = WheelBoost()
        assertTrue((0..60).map { split.notch(.1, it * .012) }.all { it == 1.0 })
    }
}
