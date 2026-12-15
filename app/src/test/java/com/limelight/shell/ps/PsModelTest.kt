package com.limelight.shell.ps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** "Which console?" (#180): a console's PS5 flag picks its model's settings, and the card shows PS4 left, PS5 right. */
class PsModelTest {
    @Test fun `a console's flag picks the model whose settings it keeps`() {
        assertEquals(PsModel.PS5, PsModel.of(ps5 = true))
        assertEquals(PsModel.PS4, PsModel.of(ps5 = false))
        PsModel.entries.forEach { assertEquals(it, PsModel.of(it.ps5)) }
    }

    @Test fun `the card shows PS4 left and PS5 right, each with its own console glyph and text`() {
        assertEquals(listOf(PsModel.PS4, PsModel.PS5), PsModel.entries.toList())
        assertNotEquals(PsModel.PS4.glyph, PsModel.PS5.glyph)
        assertNotEquals(PsModel.PS4.meta, PsModel.PS5.meta)
        assertNotEquals(PsModel.PS4.fullName, PsModel.PS5.fullName)
    }
}
