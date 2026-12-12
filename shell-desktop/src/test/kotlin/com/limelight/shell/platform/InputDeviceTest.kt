package com.limelight.shell.platform

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class InputDeviceTest {
    /** The shell registers its pad listener at every resume: a pad that connects is heard once (one cue), however often it resumed. */
    @Test fun aListenerRegisteredAgainHearsEachChangeOnce() {
        val heard = AtomicInteger()
        val listener: (Int) -> Unit = { heard.incrementAndGet() }
        InputDevice.addListener(listener)
        InputDevice.addListener(listener)
        try {
            InputDevice.add(InputDevice(PAD, "Pad", InputDevice.SOURCE_GAMEPAD))
            java.awt.EventQueue.invokeAndWait {}
            assertEquals(1, heard.get())
        } finally {
            InputDevice.removeListener(listener)
            InputDevice.remove(PAD)
        }
    }

    private companion object {
        const val PAD = 9_001
    }
}
