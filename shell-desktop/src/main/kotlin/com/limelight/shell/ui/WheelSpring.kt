package com.limelight.shell.ui

import kotlin.math.abs

/**
 * The spring a mouse wheel's notches glide on (owner, 2026-12-14; a port of the Mac's `WheelSpring`, DelosKit
 * `Sources/DelosUI/WheelScroll.swift:10`): each notch adds [Motion.WHEEL_LINE] stage pixels to a [target] the content follows
 * on a spring of [Motion.WHEEL_STIFFNESS] and [Motion.WHEEL_DAMPING]. Positions are stage pixels from the content's start,
 * within `0..limit`. Pure state; [smoothWheelScrolling] runs it.
 */
class WheelSpring(at: Double) {
    /** Where the content is and how fast it moves. */
    var position = at
        private set
    var velocity = 0.0
        private set
    var target = at
        private set

    /** A notch of [lines] (positive: towards the content's end), within `0..limit` (`WheelScroll.swift:22`). */
    fun add(lines: Double, limit: Double) {
        target = (target + lines * Motion.WHEEL_LINE).coerceIn(0.0, maxOf(limit, 0.0))
    }

    /**
     * The spring [dt] seconds on (at most 34 ms, so a stalled frame does not throw it), in two semi-implicit Euler steps that keep
     * it stable at low frame rates; true when it has settled on its target (`WheelScroll.swift:28`).
     */
    fun step(dt: Double, limit: Double): Boolean {
        val h = minOf(dt, .034) / 2
        repeat(2) {
            velocity += (Motion.WHEEL_STIFFNESS * (target - position) - Motion.WHEEL_DAMPING * velocity) * h
            position += velocity * h
        }
        if (position < 0 || position > limit) {
            position = position.coerceIn(0.0, maxOf(limit, 0.0))
            velocity = 0.0
        }
        if (abs(target - position) < .4 && abs(velocity) < 4) {
            position = target
            velocity = 0.0
            return true
        }
        return false
    }

    /** Desktop only: the content's start turned out [by] pixels off (a lazy list learns it late); position and target move with it. */
    fun shift(by: Double) {
        position += by
        target += by
    }

    /** Desktop only: the content stopped at [at] short of the spring (an end it did not know of); it rests there. */
    fun stop(at: Double) {
        position = at
        target = at
        velocity = 0.0
    }
}

/**
 * The wheel's own acceleration (owner, 2026-12-14; the Mac's `WheelBoost`, `WheelScroll.swift:50`): notches that follow each other
 * within [Motion.WHEEL_BOOST_GAP] multiply the next one by [Motion.WHEEL_BOOST_STEP], up to [Motion.WHEEL_BOOST_MAX]; a pause of
 * [Motion.WHEEL_BOOST_RESET] or a turn of direction starts again at one, so a single notch stays a fine step.
 */
class WheelBoost {
    var factor = 1.0
        private set
    private var last = Double.NaN
    private var direction = 0.0

    /** The multiplier for a notch of [lines] at [time] seconds (`WheelScroll.swift:56`). */
    fun notch(lines: Double, time: Double): Double {
        val sign = if (lines < 0) -1.0 else 1.0
        if (!last.isNaN() && sign == direction) {
            val gap = time - last
            if (gap >= Motion.WHEEL_BOOST_RESET) factor = 1.0
            else if (gap < Motion.WHEEL_BOOST_GAP) factor = minOf(factor * Motion.WHEEL_BOOST_STEP, Motion.WHEEL_BOOST_MAX)
        } else {
            factor = 1.0
        }
        last = time
        direction = sign
        return factor
    }
}
