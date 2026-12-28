package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** How long a pressed element stays squeezed, and the colours a still pattern is turned into. */
@RunWith(RobolectricTestRunner::class)
class PressPulseTest {
    /** Reduced motion: the squeeze jumps, its times are the same. */
    private fun pulse(body: suspend CoroutineScope.(PressPulse) -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try { body(PressPulse(scope, reduced = true)) } finally { scope.cancel() }
    }

    private suspend fun lands(pulse: PressPulse): Boolean {
        repeat(200) { if (!pulse.pressed) return true; delay(10) }
        return false
    }

    @Test fun anActivationSqueezesAndLetsGoByItself() = pulse { pulse ->
        pulse.fire()
        assertTrue(pulse.pressed)
        assertEquals(1f, pulse.amount, 0f)
        assertTrue(lands(pulse))
        assertEquals(0f, pulse.amount, 0f)
    }

    @Test fun aHeldFingerKeepsItSqueezedUntilItGoes() = pulse { pulse ->
        pulse.down()
        // The click of the same finger does not let go of it
        pulse.fire()
        delay(Motion.PRESS_HOLD + 100)
        assertTrue(pulse.pressed)
        pulse.up(tapped = true)
        assertTrue("a tap is still seen", pulse.pressed)
        assertTrue(lands(pulse))
    }

    @Test fun aPressThatBecameAScrollLetsGoAtOnce() = pulse { pulse ->
        pulse.down()
        pulse.up(tapped = false)
        assertFalse(pulse.pressed)
        pulse.up(tapped = true)
        assertFalse("nothing was held", pulse.pressed)
        var ran = false
        pulse.afterSqueeze { ran = true }
        assertTrue("reduced motion does not wait for the squeeze", ran)
    }

    @Test fun aStillPatternsThreeLightsTakeAnyThreeColours() {
        val (one, two, three) = Triple(Color(.8f, .2f, .1f), Color(.1f, .6f, .3f), Color(.2f, .4f, 1f))
        val m = lightsMatrix(one, two, three).values
        fun turned(r: Float, g: Float, b: Float) = FloatArray(4) { row -> m[row * 5] * r + m[row * 5 + 1] * g + m[row * 5 + 2] * b + m[row * 5 + 3] + m[row * 5 + 4] / 255f }
        assertArrayEquals(floatArrayOf(one.red, one.green, one.blue, 1f), turned(1f, 0f, 0f), 1e-3f)
        assertArrayEquals(floatArrayOf(three.red, three.green, three.blue, 1f), turned(0f, 0f, 1f), 1e-3f)
        assertArrayEquals(floatArrayOf((one.red + two.red) / 2, (one.green + two.green) / 2, (one.blue + two.blue) / 2, 1f), turned(.5f, .5f, 0f), 1e-3f)
    }
}
