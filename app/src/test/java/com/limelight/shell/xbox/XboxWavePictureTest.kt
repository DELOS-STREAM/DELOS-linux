package com.limelight.shell.xbox

import androidx.compose.ui.graphics.Color
import com.limelight.shell.ui.GameColors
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
            val picture = runBlocking(Dispatchers.Default) { XboxWavePicture(1920f, 1080f, moment.clock, XboxWave.greens(moment.dark)).render(384, 216) }
            val (mean, visible) = moment.difference { x, y -> picture[y / 5 * 384 + x / 5] }
            assertTrue("$moment: mean $mean, visible $visible", mean < .6 && visible <= .01)
        }
    }

    @Test fun aCoversHuesKeepTheWavesLight() {
        val red = GameColors(listOf(0f, 20f, 340f), listOf(1f, 1f, 1f))
        for (dark in listOf(true, false)) {
            val own = XboxWave.greens(dark)
            val hued = own.over(1f, red)
            assertEquals("the ground adds nothing", if (dark) Color.Black else Color.White, hued.base)
            fun light(c: FloatArray) = .2126 * Math.pow(c[0].toDouble(), 2.2) + .7152 * Math.pow(c[1].toDouble(), 2.2) + .0722 * Math.pow(c[2].toDouble(), 2.2)
            for (name in listOf("cMid", "cLeaf", "cLime")) {
                val colour = hued.uniforms.getValue(name)
                assertTrue("$name is red", colour[0] > colour[1] && colour[0] > colour[2])
                assertEquals("$name, dark $dark", light(own.uniforms.getValue(name)) * if (dark) .62 else 1.0, light(colour), if (dark) .03 else .1)
            }
            assertEquals("a grey cover keeps the greens", own.uniforms.getValue("cMid").toList(), own.over(1f, null).uniforms.getValue("cMid").toList())
        }
    }

    @Test fun theProgramGetsTheSameRibbonsAsThePicture() {
        val greens = XboxWave.greens(true)
        val frame = XboxWave.Frame()
        frame.at(3f, greens)
        // The arrays are written over with every frame: nothing of the one before stays
        val now = frame.at(40f, greens)
        for (i in 0 until XboxWave.RIBBONS) {
            val ribbon = XboxWave.Ribbon(i, 40f + XboxWave.START, greens)
            assertEquals(listOf(ribbon.s, ribbon.prev, ribbon.age, ribbon.ageF), now.getValue("rEdge").slice(4 * i until 4 * i + 4))
            assertEquals(listOf(ribbon.start, ribbon.end, ribbon.glint, ribbon.k), now.getValue("rRun").slice(4 * i until 4 * i + 4))
            assertEquals(ribbon.tint.toList() + ribbon.lineShare, now.getValue("rInk").slice(4 * i until 4 * i + 4))
            assertEquals(ribbon.on, now.getValue("rOn")[i])
        }
        assertEquals(XboxWave.lift(40f + XboxWave.START), now.getValue("uLift")[0])
    }
}
