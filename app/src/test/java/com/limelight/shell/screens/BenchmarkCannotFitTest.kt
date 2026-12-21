package com.limelight.shell.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The benchmark's "can't benchmark" page gets smaller before it scrolls (L12): the mark takes what the texts leave, from 240 down to
 * 120, then steps out.
 */
class BenchmarkCannotFitTest {
    @Test
    fun roomForTheWholeMarkKeepsIt() {
        assertEquals(240f, cannotLogoSize(room = 900f, texts = 400f))
    }

    @Test
    fun lessRoomShrinksTheMarkToWhatIsLeft() {
        assertEquals(180f, cannotLogoSize(room = 580f, texts = 400f))
        assertEquals(CANNOT_LOGO_MIN, cannotLogoSize(room = 520f, texts = 400f))
    }

    @Test
    fun roomUnderTheSmallestMarkDropsIt() {
        assertNull(cannotLogoSize(room = 519f, texts = 400f))
        assertNull(cannotLogoSize(room = 300f, texts = 400f))
    }
}
