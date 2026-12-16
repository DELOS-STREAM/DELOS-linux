package com.limelight.shell.screens

import com.limelight.shell.ui.InputKind
import org.junit.Assert.assertEquals
import org.junit.Test

class WelcomePromptTest {
    @Test
    fun `a TV asks only for its remote's press, never a tap`() {
        InputKind.entries.forEach { assertEquals(WelcomePrompt.PRESS, WelcomePrompt.of(tv = true, touchscreen = true, kind = it)) }
    }

    @Test
    fun `a touchscreen without a controller asks only for the tap`() {
        assertEquals(WelcomePrompt.TAP, WelcomePrompt.of(tv = false, touchscreen = true, kind = InputKind.TOUCH))
    }

    @Test
    fun `a touchscreen with a controller in use asks for both`() {
        assertEquals(WelcomePrompt.BOTH, WelcomePrompt.of(tv = false, touchscreen = true, kind = InputKind.CONTROLLER))
    }

    @Test
    fun `a device without a touchscreen asks only for the press`() {
        assertEquals(WelcomePrompt.PRESS, WelcomePrompt.of(tv = false, touchscreen = false, kind = InputKind.KEYBOARD))
    }
}
