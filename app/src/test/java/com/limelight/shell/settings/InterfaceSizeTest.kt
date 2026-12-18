package com.limelight.shell.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** Settings → Appearance → Interface size: its choices, the row's steps and what a stored profile reads. */
class InterfaceSizeTest {
    @Test
    fun theChoicesRunFrom80To120WithAutomaticInTheMiddle() {
        assertEquals(listOf(80, 85, 90, 95, 100, 105, 110, 115, 120), InterfaceSize.options)
        assertEquals(InterfaceSize.options.size / 2, InterfaceSize.options.indexOf(InterfaceSize.AUTOMATIC))
        assertEquals(1f, InterfaceSize.factor(InterfaceSize.AUTOMATIC), 0f)
        assertEquals(1.2f, InterfaceSize.factor(120), 1e-6f)
    }

    @Test
    fun aStepIsHeldAtTheEnds() {
        assertEquals(105, InterfaceSize.step(100, 1))
        assertEquals(95, InterfaceSize.step(100, -1))
        assertEquals(120, InterfaceSize.step(120, 1))
        assertEquals(80, InterfaceSize.step(80, -1))
    }

    @Test
    fun readingKeepsTheStoredSizeOnItsSteps() {
        assertEquals(InterfaceSize.AUTOMATIC, InterfaceSize.read(null))
        assertEquals(85, InterfaceSize.read(85))
        // Out of range or off its step: the nearest choice
        assertEquals(120, InterfaceSize.read(300))
        assertEquals(80, InterfaceSize.read(10))
        assertEquals(95, InterfaceSize.read(93))
    }
}
