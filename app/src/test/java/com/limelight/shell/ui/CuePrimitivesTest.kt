package com.limelight.shell.ui

import android.os.VibrationEffect.Composition
import org.junit.Assert.assertEquals
import org.junit.Test

/** The feels as the system's composed primitives on a proper haptic actuator. */
class CuePrimitivesTest {
    private fun shape(haptic: CueHaptic) = primitivesFor(haptic).map { Triple(it.primitive, it.scale, it.delayMs) }

    @Test
    fun eachFeelHasItsPrimitive() {
        assertEquals(listOf(Triple(Composition.PRIMITIVE_TICK, 1f, 0)), shape(CueHaptic.TICK))
        assertEquals(listOf(Triple(Composition.PRIMITIVE_CLICK, 1f, 0)), shape(CueHaptic.CLICK))
        assertEquals(listOf(Triple(Composition.PRIMITIVE_LOW_TICK, 1f, 0)), shape(CueHaptic.SOFT))
        assertEquals(listOf(Triple(Composition.PRIMITIVE_QUICK_RISE, 0.5f, 0)), shape(CueHaptic.SWIPE))
    }

    @Test
    fun aDoubleIsTwoClicksAsFarApartAsOnEveryOutput() {
        // The second click starts about DOUBLE_GAP_MS after the first (a click lasts about 20 ms)
        assertEquals(listOf(Triple(Composition.PRIMITIVE_CLICK, 1f, 0), Triple(Composition.PRIMITIVE_CLICK, 1f, CueHaptics.DOUBLE_GAP_MS - 20)),
            shape(CueHaptic.DOUBLE))
    }
}
