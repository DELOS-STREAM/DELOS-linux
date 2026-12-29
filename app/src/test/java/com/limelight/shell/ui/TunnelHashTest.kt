package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/** The particles of a tunnel fill it: one next to another in the buffer has nothing to do with it in any of its numbers. */
class TunnelHashTest {
    private val numbers = List(TunnelHash.PER_PARTICLE) { which -> FloatArray(TunnelScenes.DUST) { TunnelHash.particle(it, which) } }

    @Test fun neighboursAreSpreadOverTheWholeRange() {
        for ((which, values) in numbers.withIndex()) {
            assertTrue("$which", values.all { it >= 0f && it < 1f })
            // Any 64 in a row, not only all of them
            for (run in values.asList().chunked(64).filter { it.size == 64 }) {
                assertTrue("$which: ${run.min()}..${run.max()}", run.min() < .2f && run.max() > .8f)
                assertTrue("$which", run.toSet().size >= 60)
            }
            val steps = values.asList().zipWithNext { a, b -> abs(a - b) }.average()
            assertEquals("$which: a third apart on average, as chance has it", 1.0 / 3, steps, .01)
        }
    }

    /** Also the first quarter alone, which is all a slow device draws. */
    @Test fun everyPartOfTheRangeHasItsShare() {
        for (count in listOf(TunnelScenes.DUST, TunnelScenes.DUST / 4)) for ((which, values) in numbers.withIndex()) {
            val parts = IntArray(20).also { for (i in 0 until count) it[(values[i] * 20).toInt()]++ }
            for (part in parts) assertEquals("$which of $count", 1f, part * 20f / count, .35f)
        }
    }

    /** Otherwise the depth would tell the direction, and all would lie on one line. */
    @Test fun aParticlesNumbersDoNotDependOnEachOther() {
        for (a in numbers.indices) for (b in 0 until a) assertTrue("$a and $b", abs(correlation(numbers[a], numbers[b])) < .04)
    }

    private fun correlation(a: FloatArray, b: FloatArray): Double {
        val ma = a.average()
        val mb = b.average()
        val ab = a.indices.sumOf { (a[it] - ma) * (b[it] - mb) }
        return ab / sqrt(a.sumOf { (it - ma) * (it - ma) } * b.sumOf { (it - mb) * (it - mb) })
    }
}
