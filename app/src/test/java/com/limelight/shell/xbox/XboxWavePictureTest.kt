package com.limelight.shell.xbox

import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The approved prototype's picture of the wave at some moments, as its page drew it (`xbox-wave-prototype.txt`). */
internal class PrototypeWave(val clock: Float, val dark: Boolean, private val colours: List<Int>) {
    /** How far a picture is from the prototype's: the mean difference of a channel and the share of points that differ visibly, by its colour at a pixel. */
    fun difference(colour: (x: Int, y: Int) -> Int): Pair<Double, Double> {
        var sum = 0
        var visible = 0
        colours.forEachIndexed { i, expected ->
            val found = colour(32 + i % COLUMNS * 60, 32 + i / COLUMNS * 60)
            val channels = listOf(16, 8, 0).map { abs((expected shr it and 0xFF) - (found shr it and 0xFF)) }
            sum += channels.sum()
            if (channels.max() > 3) visible++
        }
        return sum / 3.0 / colours.size to visible.toDouble() / colours.size
    }

    override fun toString() = "$clock s, ${if (dark) "dark" else "light"}"

    companion object {
        private const val COLUMNS = 32

        fun all(): List<PrototypeWave> = checkNotNull(PrototypeWave::class.java.getResource("/xbox-wave-prototype.txt")).readText().lines()
            .filter { it.isNotEmpty() && !it.startsWith("#") }.map { line ->
                val parts = line.split(' ')
                PrototypeWave(parts[0].toFloat(), parts[1] == "dark", parts.drop(2).map { it.toInt(16) })
            }
    }
}

/** The picture a device without the shader shows is the prototype's. */
class XboxWavePictureTest {
    @Test fun itIsThePrototypesPicture() {
        val moments = PrototypeWave.all()
        assertEquals(6, moments.size)
        for (moment in moments) {
            val picture = runBlocking(Dispatchers.Default) { XboxWavePicture(1920f, 1080f, moment.clock, moment.dark).render(384, 216) }
            val (mean, visible) = moment.difference { x, y -> picture[y / 5 * 384 + x / 5] }
            assertTrue("$moment: mean $mean, visible $visible", mean < .6 && visible <= .01)
        }
    }
}
