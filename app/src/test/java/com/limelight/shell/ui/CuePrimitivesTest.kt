package com.limelight.shell.ui

import android.os.VibrationEffect.Composition
import org.junit.Assert.assertEquals
import org.junit.Test

/** The feels as the system's composed primitives on a proper haptic actuator. */
class CuePrimitivesTest {
    private fun shape(haptic: CueHaptic) = primitivesFor(haptic).map { Triple(it.primitive, it.scale, it.delayMs) }

    @Test
    fun everyFeelIsItsOwnComposition() {
        assertEquals(CueHaptic.entries.size, CueHaptic.entries.map { shape(it) }.toSet().size)
    }

    @Test
    fun aClickIsATapAndADeepBody() {
        assertEquals(listOf(Composition.PRIMITIVE_CLICK, Composition.PRIMITIVE_LOW_TICK), primitivesFor(CueHaptic.CLICK).map { it.primitive })
    }

    @Test
    fun aDoubleIsTwoClicksAsFarApartAsOnEveryOutput() {
        // The second click starts about DOUBLE_GAP_MS after the first (a click lasts about 20 ms)
        assertEquals(listOf(Triple(Composition.PRIMITIVE_CLICK, 1f, 0), Triple(Composition.PRIMITIVE_CLICK, 1f, CueHaptics.DOUBLE_GAP_MS - 20)),
            shape(CueHaptic.DOUBLE))
    }
}
