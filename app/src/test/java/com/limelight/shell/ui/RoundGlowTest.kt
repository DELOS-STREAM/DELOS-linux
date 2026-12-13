package com.limelight.shell.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundGlowTest {
    @Test fun `a circle wears the centered disc glow`() {
        assertTrue(glowIsDisc(999f, 120f, 120f))
        assertTrue(glowIsDisc(999f, 120.4f, 120f))
    }

    @Test fun `a pill button's glow follows its capsule, not a disc in its middle`() {
        // PillButton: corner 999 on a 420 x 76 button
        assertFalse(glowIsDisc(999f, 420f, 76f))
        assertFalse(glowIsDisc(999f, 60f, 200f))
    }

    @Test fun `a rounded box keeps its box-shadow even when square`() {
        assertFalse(glowIsDisc(24f, 120f, 120f))
    }
}
