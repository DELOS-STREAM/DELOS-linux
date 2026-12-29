package com.limelight.shell.ui

import com.limelight.binding.video.LaunchArrival
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class HyperspaceConfigTest {
    @Test
    fun theWayIntoTheStreamKeepsItsOrder() {
        val c = HyperspaceConfig
        assertTrue(c.REDUCED_OPENING_MS in 1..c.OPENING_MS)
        assertTrue("the words are gone before the picture opens under them", c.INFO_FADE_END < c.OPENS_AT)
    }

    /** The approved arrival plays where it is seen: when the hole shows half the picture its colours are near their widest and its spring still swings. */
    @Test
    fun thePicturesSpringPlaysInTheOpenHole() {
        val pose = FloatArray(LaunchArrival.POSE_FLOATS)
        fun at(opening: Float) = pose.also { LaunchArrival.writePose(opening, it) }
        val steps = (0..1000).map { it / 1000f }
        for (aspect in listOf(4f / 3f, 16f / 9f, 20f / 9f)) {
            val half = steps.first { shown(it, aspect) >= .5f }
            val widest = steps.maxOf { at(it)[LaunchArrival.CHROMATIC] }
            assertTrue("$aspect at $half: colours ${at(half)[LaunchArrival.CHROMATIC]} of $widest", at(half)[LaunchArrival.CHROMATIC] > .8f * widest)
            assertTrue("$aspect at $half: blur", at(half)[LaunchArrival.BLUR] > .2f * HyperspaceConfig.STREAM_BLUR)
            val swing = steps.filter { it >= half }.maxOf { abs(at(it)[LaunchArrival.WARP]) }
            assertTrue("$aspect at $half: spring $swing", swing > .1f * HyperspaceConfig.STREAM_WARP)
            val seen = steps.first { shown(it, aspect) > 0f }
            assertTrue("$aspect: drawn before it is seen at $seen", LaunchArrival.DRAWN_FROM < seen)
        }
    }

    /** The share of the picture that shows at [opening]. */
    private fun shown(opening: Float, aspect: Float): Float {
        var sum = 0f
        for (y in 0 until 36) for (x in 0 until 64) {
            val radius = hypot(((x + .5f) / 64 - .5f) * aspect, (y + .5f) / 36 - .5f)
            sum += 1f - HyperspaceTimeline.cover(opening, radius, aspect)
        }
        return sum / (64 * 36)
    }
}
