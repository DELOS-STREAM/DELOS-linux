package com.limelight.shell.ps

import com.limelight.shell.platform.ShellKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The PIN step's entry: typing, erasing and clearing, the eighth digit pairing, a failure emptying the boxes, the keyboard and the pad. */
class PinEntryTest {
    private fun typed(digits: String) = digits.fold(PinEntry()) { e, d -> e.type(d) }

    @Test fun `the eighth digit completes it and a ninth is ignored`() {
        val seven = typed("1234567")
        assertFalse(seven.complete)
        val eight = seven.type('8')
        assertTrue(eight.complete)
        assertEquals("12345678", eight.type('9').pin)
    }

    @Test fun `nothing changes while the console is pairing`() {
        val pairing = typed("12345678").pairing()
        assertFalse(pairing.complete)
        assertEquals(pairing, pairing.type('1'))
        assertEquals(pairing, pairing.erase())
        assertEquals(pairing, pairing.clear())
        assertEquals("12345678", pairing.paired().pin)
        assertFalse(pairing.paired().busy)
    }

    @Test fun `a failure empties the boxes, says why, and the next digit or a clear removes the message`() {
        val failed = typed("12345678").pairing().failed("The console did not answer.")
        assertEquals("", failed.pin)
        assertFalse(failed.busy)
        assertEquals("The console did not answer.", failed.error)
        assertEquals("The console did not answer.", failed.erase().error)
        assertNull(failed.type('4').error)
        assertEquals("4", failed.type('4').pin)
        assertNull(failed.clear().error)
    }

    @Test fun `erase drops the last digit and does nothing on empty boxes`() {
        assertEquals("12", typed("123").erase().pin)
        assertEquals(PinEntry(), PinEntry().erase())
        assertEquals("", typed("123").clear().pin)
    }

    @Test fun `only digits type`() {
        assertEquals("", PinEntry().type('C').pin)
        assertEquals("", PinEntry().type('⌫').pin)
    }

    @Test fun `keyboard digits type and Backspace erases, other keys are not the step's`() {
        assertEquals("0", PinEntry().key(ShellKeys.KEYCODE_0)?.pin)
        assertEquals("9", PinEntry().key(ShellKeys.KEYCODE_9)?.pin)
        assertEquals("1", typed("12").key(ShellKeys.KEYCODE_DEL)?.pin)
        assertNull(PinEntry().key(ShellKeys.KEYCODE_9 + 1))
        assertNull(PinEntry().key(ShellKeys.KEYCODE_0 - 1))
    }

    @Test fun `the pad has every digit once with Clear and erase, in three or six columns`() {
        assertEquals(listOf("123", "456", "789", "C0⌫"), pinPadKeys(3))
        assertEquals(listOf("12345C", "67890⌫"), pinPadKeys(6))
        for (columns in listOf(3, 6)) {
            val keys = pinPadKeys(columns).joinToString("")
            assertEquals(('0'..'9').toSet() + 'C' + '⌫', keys.toSet())
            assertEquals(12, keys.length)
            assertTrue(pinPadKeys(columns).all { it.length == columns })
        }
    }
}
